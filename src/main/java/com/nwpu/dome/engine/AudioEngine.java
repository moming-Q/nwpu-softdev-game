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
import java.util.List;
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
    /** 真实播放速率微随机范围（±4%，避免挥刀/抽牌/弹反听感机械重复）。 */
    public static final double SFX_RATE_MIN = 0.96;
    public static final double SFX_RATE_MAX = 1.04;
    /** 同槽音效防爆音最小间隔（30ms）。 */
    public static final long SFX_THROTTLE_WINDOW_NS = 30_000_000L;

    /** 新增 2 首 Lyria 4 关卡与胜利结语配乐逻辑键（不改动冻结的 com.nwpu.dome.api.AssetKeys）。 */
    public static final String BGM_GLASS_HIGHWAY = "audio/bgm_glass_highway.wav";
    public static final String BGM_VICTORY_ENDING = "audio/bgm_victory_ending.wav";

    public static final String SFX_HIT_IMPACT = "audio/sfx_hit_impact.wav";
    public static final String ULTIMATE_CUTIN_SFX_KEY = "audio/sfx_ultimate_cutin.wav";
    public static final String SFX_ENCHANT_LOW_WARN = "audio/sfx_enchant_low.wav";
    public static final String SFX_IMPACT_BOOM = "audio/sfx_impact_boom.wav";
    public static final String SFX_SWORD_SHEATHE = "audio/sfx_sword_sheathe.wav";
    public static final String SFX_PARRY_CLANG = "audio/sfx_parry_clang.wav";
    public static final String SFX_FIRE_BURST = "audio/sfx_fire_burst.wav";
    public static final String SFX_SPORE_HISS = "audio/sfx_spore_hiss.wav";
    public static final String SFX_GALE_WHOOSH = "audio/sfx_gale_whoosh.wav";

    /** 全部 5 首 Lyria 4 无损原创配乐键名清单。 */
    public static final List<String> KNOWN_BGM_KEYS = List.of(
            AssetKeys.BGM_UNDERGROUND_MENU,
            AssetKeys.BGM_ASH_PLAIN_BATTLE,
            BGM_GLASS_HIGHWAY,
            AssetKeys.BGM_BOSS_TIDE_THROAT,
            BGM_VICTORY_ENDING
    );

    /** 全部 14 条写实 SFX 音效键名清单（供启动期预加载至内存池）。 */
    public static final List<String> KNOWN_SFX_KEYS = List.of(
            AssetKeys.SFX_CARD_DRAW,
            AssetKeys.SFX_CARD_MERGE,
            AssetKeys.SFX_MELEE_SLASH,
            AssetKeys.SFX_BREAK_STRIKE,
            AssetKeys.SFX_SONIC_INTERRUPT,
            SFX_HIT_IMPACT,
            ULTIMATE_CUTIN_SFX_KEY,
            SFX_ENCHANT_LOW_WARN,
            SFX_IMPACT_BOOM,
            SFX_SWORD_SHEATHE,
            SFX_PARRY_CLANG,
            SFX_FIRE_BURST,
            SFX_SPORE_HISS,
            SFX_GALE_WHOOSH
    );

    private final Map<String, AudioClip> sfxCache = new HashMap<>();
    private final Map<String, Long> lastSfxPlayNanos = new HashMap<>();
    private final Set<String> missingAudioKeys = new HashSet<>();
    private final Set<String> proceduralFallbackKeys = new HashSet<>();
    private final Map<String, Path> proceduralWavFiles = new HashMap<>();
    private final Random sfxJitterRandom = new Random(0xA0D102026L);

    private MediaPlayer activeBgmPlayer;
    private String currentBgmKey;
    private String lastPlayedSfxKey;
    private int sfxTriggerCount = 0;
    private int sfxThrottledCount = 0;
    private double lastEffectiveSfxRate = 1.0;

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
        if (!hardwarePlaybackEnabled) {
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
            LOGGER.log(Level.FINE, "无法初始化 BGM MediaPlayer（无声卡或无头环境）: " + assetKey, t);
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
     * 启动期预载全部 14 条写实 {@link AudioClip} 到内存池，消除实战首击音频解码卡顿。
     * 仅在 {@code hardwarePlaybackEnabled == true} 时构造底层 {@link AudioClip}，无头单测安全跳过。
     *
     * @return 当前缓存池中已就绪的 {@link AudioClip} 数量
     */
    public int preloadKnownSfx() {
        if (!hardwarePlaybackEnabled) {
            return 0;
        }
        for (String key : KNOWN_SFX_KEYS) {
            if (sfxCache.containsKey(key) || missingAudioKeys.contains(key)) {
                continue;
            }
            URL url = getClass().getResource(ASSET_PREFIX + key);
            if (url != null) {
                proceduralFallbackKeys.remove(key);
                AudioClip clip = tryCreateAudioClip(key, url.toExternalForm());
                if (clip != null) {
                    sfxCache.put(key, clip);
                }
            }
        }
        return sfxCache.size();
    }

    /**
     * 触发一次低延迟音效。优先加载 {@code /assets/<assetKey>} 外部高质感 WAV 素材；
     * 若缺失外部文件则自动回退到物理质感程序化合成 WAV 并缓存复用。
     * 真实播放内置 30ms 同槽防爆音限流与 ±4% 播放速率微随机（{@code 0.96..1.04}）。
     */
    public void playSfx(String assetKey) {
        if (assetKey == null || assetKey.isBlank()) {
            return;
        }
        sfxTriggerCount++;
        lastPlayedSfxKey = assetKey;
        double effective = computeEffectiveSfxVolume();
        lastEffectiveSfxVolume = effective;
        double rate = computeSfxPlaybackRate();
        lastEffectiveSfxRate = rate;

        if (muted || missingAudioKeys.contains(assetKey)) {
            return;
        }
        if (checkAndRecordThrottle(assetKey, System.nanoTime())) {
            sfxThrottledCount++;
            return;
        }
        if (!hardwarePlaybackEnabled) {
            URL url = getClass().getResource(ASSET_PREFIX + assetKey);
            if (url != null) {
                proceduralFallbackKeys.remove(assetKey);
            } else if (ProceduralSfxSynthesizer.supportsKey(assetKey)) {
                proceduralFallbackKeys.add(assetKey);
                getOrSynthesizeFallbackWav(assetKey);
            } else {
                missingAudioKeys.add(assetKey);
            }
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
                if (wavPath != null) {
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
        if (clip == null) {
            return;
        }
        try {
            clip.play(effective, 0.0, rate, 0.0, 1);
        } catch (Throwable t) {
            LOGGER.log(Level.FINE, "音频播放设备不可用，跳过音效: " + assetKey, t);
        }
    }

    private boolean checkAndRecordThrottle(String assetKey, long nowNs) {
        Long prevNs = lastSfxPlayNanos.get(assetKey);
        if (prevNs != null && (nowNs - prevNs) < SFX_THROTTLE_WINDOW_NS) {
            return true;
        }
        lastSfxPlayNanos.put(assetKey, nowNs);
        return false;
    }

    private double computeSfxPlaybackRate() {
        if (!sfxVolumeJitterEnabled) {
            return 1.0;
        }
        return SFX_RATE_MIN + sfxJitterRandom.nextDouble() * (SFX_RATE_MAX - SFX_RATE_MIN);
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
     * 播放阿锈铁壁弹反金属铿锵音效（{@link #SFX_PARRY_CLANG}）。
     */
    public void playParryClangSfx() {
        playSfx(SFX_PARRY_CLANG);
    }

    /**
     * 按四元素精准分发战术法术爆发音效：
     * 热熔 → 火山爆燃（并轻压 BGM 0.35s）、孢子 → 毒雾嘶嘶、声波 → 声波震爆、气浪 → 呼啸冲击。
     */
    public void playElementCastSfx(Element element) {
        if (element == null) {
            return;
        }
        switch (element) {
            case PURIFY_HEAT -> {
                playSfx(SFX_FIRE_BURST);
                duckBgmGently(0.55, 0.35);
            }
            case SPORE_SLOW -> playSfx(SFX_SPORE_HISS);
            case SONIC_STUN -> playSfx(AssetKeys.SFX_SONIC_INTERRUPT);
            case GALE_KNOCKBACK -> playSfx(SFX_GALE_WHOOSH);
        }
    }

    /** 轻度压低 BGM（不覆盖更深或更长的处决/大招静默，到期自动无损恢复）。 */
    private void duckBgmGently(double relativeScale, double durationSec) {
        double factor = bossIntensity ? BOSS_INTENSITY_FACTOR : NORMAL_INTENSITY_FACTOR;
        double base = clampVolume(masterVolume * bgmVolume * factor);
        double gentleTarget = clampVolume(base * relativeScale);
        if (bgmDucked && (bgmDuckTargetVolume < gentleTarget || bgmDuckRemainingSeconds > durationSec)) {
            return;
        }
        duckBgm(gentleTarget, durationSec);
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

    public int getSfxThrottledCount() {
        return sfxThrottledCount;
    }

    public double getLastEffectiveSfxRate() {
        return lastEffectiveSfxRate;
    }

    public int getPreloadedSfxCount() {
        return sfxCache.size();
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
            if (event.element() != null) {
                playElementCastSfx(event.element());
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
        lastSfxPlayNanos.clear();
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
