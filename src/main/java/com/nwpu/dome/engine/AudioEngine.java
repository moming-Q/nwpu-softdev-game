package com.nwpu.dome.engine;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import javafx.scene.media.AudioClip;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 《地穹之上》动态配乐与低延迟音效引擎（M1 视听渲染管线）。
 * <p>
 * <b>职责</b>：封装 JavaFX {@link MediaPlayer}（循环动态 BGM）与 {@link AudioClip}（并发低延迟 SFX），
 * 支持主音量/音乐/音效三级独立调节、静音开关、平时/Boss 高燃音量权重动态切换，
 * 并通过 {@link #bindToEventBus(EventBus)} 无侵入响应波次切入、破绽重击与武器附魔事件。
 * </p>
 * <p>
 * <b>设计原因</b>：
 * 1. BGM 文件较长采用流式 {@link MediaPlayer}，短促打击音效采用内存预载 {@link AudioClip}，兼顾低内存与低延迟；
 * 2. 内置“缺音频 + 无头测试”双保险：当资源尚未放入 {@code /assets/} 或在无声卡 CI 环境中构造 JavaFX 音频对象抛出任意
 *    {@link Throwable} 时，静默降级为仅维护状态字段，确保零异常崩溃与可单元测试性。
 * </p>
 * <p>
 * <b>答辩怎么讲</b>：音画联动完全基于事件总线解耦——M2 附魔与 M3 破绽重击完全不知道音频类的存在，
 * 只需发布标准 {@link GameEvent}，音频引擎即可自动切换 Boss 战歌并触发反馈音效。
 * </p>
 */
public final class AudioEngine {

    private static final Logger LOGGER = Logger.getLogger(AudioEngine.class.getName());
    private static final String ASSET_PREFIX = "/assets/";
    private static final double NORMAL_INTENSITY_FACTOR = 0.78;
    private static final double BOSS_INTENSITY_FACTOR = 1.00;
    public static final double JITTER_MIN = 0.92;
    public static final double JITTER_MAX = 1.05;
    public static final String SFX_HIT_IMPACT = "audio/sfx_hit_impact.wav";
    public static final String ULTIMATE_CUTIN_SFX_KEY = "audio/sfx_ultimate_cutin.wav";
    public static final String SFX_ENCHANT_LOW_WARN = "audio/sfx_enchant_low.wav";
    public static final String SFX_IMPACT_BOOM = "audio/sfx_impact_boom.wav";
    public static final String SFX_SWORD_SHEATHE = "audio/sfx_sword_sheathe.wav";

    private final Map<String, AudioClip> sfxCache = new HashMap<>();
    private final Set<String> missingAudioKeys = new HashSet<>();
    private final Set<String> proceduralFallbackKeys = new HashSet<>();
    private final Map<String, Path> proceduralWavFiles = new HashMap<>();
    private final Random sfxJitterRandom = new Random(0xA0D102026L);

    private MediaPlayer activeBgmPlayer;
    private String currentBgmKey;
    private String lastPlayedSfxKey;
    private int sfxTriggerCount = 0;

    private double masterVolume = 0.80;
    private double bgmVolume = 0.65;
    private double sfxVolume = 0.85;
    private boolean muted = false;
    private boolean bossIntensity = false;
    private boolean sfxVolumeJitterEnabled = true;
    private boolean hardwarePlaybackEnabled = System.getProperty("surefire.test.class.path") == null;
    private double lastEffectiveSfxVolume = 0.0;
    private boolean bgmDucked = false;
    private double bgmDuckTargetVolume = 1.0;
    private double bgmDuckRemainingSeconds = 0.0;

    /**
     * 播放循环背景音乐。若目标曲目与当前正在播放曲目一致，则平滑维持不重启。
     */
    public void playBgm(String assetKey) {
        if (assetKey == null || assetKey.isBlank()) {
            return;
        }
        if (Objects.equals(currentBgmKey, assetKey)) {
            applyBgmVolume();
            return;
        }
        stopBgm();
        currentBgmKey = assetKey;

        if (missingAudioKeys.contains(assetKey)) {
            return;
        }
        URL url = getClass().getResource(ASSET_PREFIX + assetKey);
        if (url == null) {
            missingAudioKeys.add(assetKey);
            return;
        }
        try {
            Media media = new Media(url.toExternalForm());
            MediaPlayer player = new MediaPlayer(media);
            player.setCycleCount(MediaPlayer.INDEFINITE);
            activeBgmPlayer = player;
            applyBgmVolume();
            player.play();
        } catch (Throwable t) {
            missingAudioKeys.add(assetKey);
            activeBgmPlayer = null;
        }
    }

    /**
     * 停止并释放当前正在播放的背景音乐。
     */
    public void stopBgm() {
        if (activeBgmPlayer != null) {
            try {
                activeBgmPlayer.stop();
                activeBgmPlayer.dispose();
            } catch (Throwable t) {
                LOGGER.log(Level.FINE, "无头或已释放环境下停止 BGM 时跳过异常", t);
            } finally {
                activeBgmPlayer = null;
            }
        }
        currentBgmKey = null;
    }

    /**
     * 触发一次低延迟音效。优先加载 {@code /assets/<assetKey>} 外部高质感 WAV 素材；
     * 若缺失外部文件则自动回退到物理质感程序化合成 WAV 并缓存复用。
     */
    public void playSfx(String assetKey) {
        if (assetKey == null || assetKey.isBlank()) {
            return;
        }
        sfxTriggerCount++;
        lastPlayedSfxKey = assetKey;
        double effective = computeEffectiveSfxVolume();
        lastEffectiveSfxVolume = effective;

        if (muted || missingAudioKeys.contains(assetKey)) {
            return;
        }
        AudioClip clip = sfxCache.get(assetKey);
        if (clip == null) {
            URL url = getClass().getResource(ASSET_PREFIX + assetKey);
            if (url != null) {
                proceduralFallbackKeys.remove(assetKey);
                clip = tryCreateAudioClip(assetKey, url.toExternalForm());
            } else if (ProceduralSfxSynthesizer.supportsKey(assetKey)) {
                proceduralFallbackKeys.add(assetKey);
                Path wavPath = getOrSynthesizeFallbackWav(assetKey);
                if (wavPath != null && hardwarePlaybackEnabled) {
                    clip = tryCreateAudioClip(assetKey, wavPath.toUri().toString());
                }
            } else {
                missingAudioKeys.add(assetKey);
                return;
            }
            if (clip != null) {
                sfxCache.put(assetKey, clip);
            }
        }
        if (clip == null || !hardwarePlaybackEnabled) {
            return;
        }
        try {
            clip.play(effective);
        } catch (Throwable t) {
            LOGGER.log(Level.FINE, "音频播放设备不可用，跳过音效: " + assetKey, t);
        }
    }

    /**
     * 获取或生成指定音效键的程序化兜底 WAV 文件（缓存于系统临时目录）。
     */
    public Path getOrSynthesizeFallbackWav(String assetKey) {
        if (!ProceduralSfxSynthesizer.supportsKey(assetKey)) {
            return null;
        }
        Path cached = proceduralWavFiles.get(assetKey);
        if (cached != null && Files.exists(cached)) {
            return cached;
        }
        try {
            byte[] wav = ProceduralSfxSynthesizer.synthesizeWavBytes(assetKey);
            if (wav.length == 0) {
                return null;
            }
            Path dir = Path.of(System.getProperty("java.io.tmpdir"), "above-the-dome-sfx");
            Files.createDirectories(dir);
            String fileName = assetKey.replace('/', '_').replace('\\', '_');
            Path out = dir.resolve(fileName);
            Files.write(out, wav);
            proceduralWavFiles.put(assetKey, out);
            return out;
        } catch (Exception ex) {
            LOGGER.log(Level.FINE, "生成程序化兜底音效失败: " + assetKey, ex);
            return null;
        }
    }

    public boolean isUsingProceduralFallback(String assetKey) {
        return assetKey != null && proceduralFallbackKeys.contains(assetKey);
    }

    private AudioClip tryCreateAudioClip(String assetKey, String uri) {
        try {
            return new AudioClip(uri);
        } catch (Throwable t) {
            LOGGER.log(Level.FINE, "无法初始化 AudioClip（无声卡或无头环境）: " + assetKey, t);
            missingAudioKeys.add(assetKey);
            return null;
        }
    }

    /**
     * 播放大招切入音效（优先外部文件，缺失时自动回退至大招物理合成音）。
     */
    public void playUltimateCutInSfx() {
        playSfx(ULTIMATE_CUTIN_SFX_KEY);
    }

    /**
     * 播放冲击帧色彩回归/Boss 处决低频重击轰鸣（缺失外部文件时自动程序化合成）。
     */
    public void playImpactBoomSfx() {
        playSfx(SFX_IMPACT_BOOM);
    }

    /**
     * 播放阿锈穿身拔刀/收刀清冽金属刃鸣（缺失外部文件时自动程序化合成）。
     */
    public void playSwordSheatheSfx() {
        playSfx(SFX_SWORD_SHEATHE);
    }

    /**
     * 临时压低或静默 BGM 音量（Audio Ducking），不覆盖用户原 {@link #bgmVolume} 设置；
     * 到达 {@code durationSec} 或调用 {@link #restoreBgmVolume()} 后立即无损恢复原音量。
     */
    public void duckBgm(double targetVolume, double durationSec) {
        double clampedTarget = clampVolume(targetVolume);
        if (!Double.isFinite(durationSec) || durationSec <= 0.0) {
            restoreBgmVolume();
            return;
        }
        this.bgmDucked = true;
        this.bgmDuckTargetVolume = clampedTarget;
        this.bgmDuckRemainingSeconds = durationSec;
        applyBgmVolume();
    }

    /**
     * 使用真实帧耗时推进 BGM 静默/压低计时器，到期自动无损恢复原音量。
     */
    public void updateAudioDucking(double realDt) {
        if (!bgmDucked || !Double.isFinite(realDt) || realDt <= 0.0) {
            return;
        }
        bgmDuckRemainingSeconds -= realDt;
        if (bgmDuckRemainingSeconds <= 0.0) {
            restoreBgmVolume();
        }
    }

    /**
     * 强制解除 BGM 静默/压低状态并恢复用户原始音量（幂等、安全，防止下一局静音）。
     */
    public void restoreBgmVolume() {
        boolean wasDucked = this.bgmDucked;
        this.bgmDucked = false;
        this.bgmDuckTargetVolume = 1.0;
        this.bgmDuckRemainingSeconds = 0.0;
        if (wasDucked) {
            applyBgmVolume();
        }
    }

    public boolean isBgmDucked() {
        return bgmDucked;
    }

    public double getBgmDuckRemainingSeconds() {
        return bgmDuckRemainingSeconds;
    }

    public double getEffectiveBgmVolume() {
        return computeEffectiveBgmVolume();
    }

    public void setBossIntensity(boolean intense) {
        this.bossIntensity = intense;
        applyBgmVolume();
    }

    public boolean isBossIntensity() {
        return bossIntensity;
    }

    public void setMuted(boolean muted) {
        this.muted = muted;
        applyBgmVolume();
    }

    public boolean isMuted() {
        return muted;
    }

    public void setMasterVolume(double volume) {
        this.masterVolume = clampVolume(volume);
        applyBgmVolume();
    }

    public double getMasterVolume() {
        return masterVolume;
    }

    public void setBgmVolume(double volume) {
        this.bgmVolume = clampVolume(volume);
        applyBgmVolume();
    }

    public double getBgmVolume() {
        return bgmVolume;
    }

    public void setSfxVolume(double volume) {
        this.sfxVolume = clampVolume(volume);
    }

    public double getSfxVolume() {
        return sfxVolume;
    }

    public void setSfxVolumeJitterEnabled(boolean enabled) {
        this.sfxVolumeJitterEnabled = enabled;
    }

    public boolean isSfxVolumeJitterEnabled() {
        return sfxVolumeJitterEnabled;
    }

    public void setHardwarePlaybackEnabled(boolean enabled) {
        this.hardwarePlaybackEnabled = enabled;
    }

    public boolean isHardwarePlaybackEnabled() {
        return hardwarePlaybackEnabled;
    }

    public double getLastEffectiveSfxVolume() {
        return lastEffectiveSfxVolume;
    }

    public String getCurrentBgmKey() {
        return currentBgmKey;
    }

    public int getSfxTriggerCount() {
        return sfxTriggerCount;
    }

    public String getLastPlayedSfxKey() {
        return lastPlayedSfxKey;
    }

    /**
     * 绑定事件总线，自动驱动 Boss 阶段切歌与关键战斗反馈音效。
     */
    public void bindToEventBus(EventBus bus) {
        Objects.requireNonNull(bus, "bus 不能为空");
        bus.subscribe(GameEvent.WaveOrBossChanged.class, event -> {
            if (event.bossPhaseChanged() || event.bossPhase() > 0) {
                setBossIntensity(true);
                playBgm(AssetKeys.BGM_BOSS_TIDE_THROAT);
            }
        });
        bus.subscribe(GameEvent.BreakStrikeTriggered.class,
                event -> playSfx(AssetKeys.SFX_BREAK_STRIKE));
        bus.subscribe(GameEvent.WeaponEnchanted.class,
                event -> playSfx(AssetKeys.SFX_CARD_MERGE));
        bus.subscribe(GameEvent.DamageRequest.class, event -> {
            if (event.fromMelee()) {
                playSfx(SFX_HIT_IMPACT);
            }
        });
        bus.subscribe(GameEvent.AreaEffectRequest.class, event -> {
            if (event.element() == Element.SONIC_STUN) {
                playSfx(AssetKeys.SFX_SONIC_INTERRUPT);
            } else if (event.baseAmount() > 0) {
                playSfx(SFX_HIT_IMPACT);
            }
        });
    }

    /**
     * 安全停止并释放全部 {@link MediaPlayer} 资源，清空 {@link AudioClip} 缓存。
     */
    public void dispose() {
        restoreBgmVolume();
        stopBgm();
        sfxCache.clear();
        missingAudioKeys.clear();
        proceduralFallbackKeys.clear();
    }

    private void applyBgmVolume() {
        if (activeBgmPlayer == null) {
            return;
        }
        try {
            activeBgmPlayer.setVolume(computeEffectiveBgmVolume());
        } catch (Throwable t) {
            LOGGER.log(Level.FINE, "设置 BGM 音量时忽略底层媒体线程状态异常", t);
        }
    }

    private double computeEffectiveBgmVolume() {
        if (muted) {
            return 0.0;
        }
        double factor = bossIntensity ? BOSS_INTENSITY_FACTOR : NORMAL_INTENSITY_FACTOR;
        double base = clampVolume(masterVolume * bgmVolume * factor);
        if (bgmDucked) {
            return Math.min(base, bgmDuckTargetVolume);
        }
        return base;
    }

    private double computeEffectiveSfxVolume() {
        if (muted) {
            return 0.0;
        }
        double base = masterVolume * sfxVolume;
        if (sfxVolumeJitterEnabled) {
            base *= JITTER_MIN + sfxJitterRandom.nextDouble() * (JITTER_MAX - JITTER_MIN);
        }
        return clampVolume(base);
    }

    private static double clampVolume(double value) {
        if (Double.isNaN(value)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }
}
