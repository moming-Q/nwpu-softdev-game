package com.nwpu.dome.engine;

import com.nwpu.dome.api.AssetKeys;
import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;
import javafx.animation.AnimationTimer;
import javafx.scene.media.AudioClip;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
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
    /** BGM 切歌淡出时长（700ms，对数 dB 曲线衰减）。 */
    public static final double BGM_FADE_OUT_SECONDS = 0.70;
    /** BGM 切歌淡入时长（1000ms，对数 dB 曲线爬升）。 */
    public static final double BGM_FADE_IN_SECONDS = 1.00;
    /** 高光演出 BGM 平滑压低起效时长（150ms）。 */
    public static final double DUCK_ATTACK_SECONDS = 0.15;
    /** 高光演出结束 BGM 平滑回升时长（500ms）。 */
    public static final double DUCK_RELEASE_SECONDS = 0.50;
    /** 大招 Cut-in / 演出压低目标比例（约 40% 音量）。 */
    public static final double CUTIN_DUCK_SCALE = 0.40;
    /** UI 悬停微响防抖间隔（80ms）。 */
    private static final long UI_HOVER_THROTTLE_NS = 80_000_000L;

    /** 新增 3 首 Lyria 4 关卡与胜负结语配乐逻辑键（不改动冻结的 com.nwpu.dome.api.AssetKeys）。 */
    public static final String BGM_GLASS_HIGHWAY = "audio/bgm_glass_highway.wav";
    public static final String BGM_VICTORY_ENDING = "audio/bgm_victory_ending.wav";
    public static final String BGM_DEFEAT_ENDING = "audio/bgm_defeat_ending.wav";

    public static final String SFX_HIT_IMPACT = "audio/sfx_hit_impact.wav";
    public static final String ULTIMATE_CUTIN_SFX_KEY = "audio/sfx_ultimate_cutin.wav";
    public static final String SFX_ENCHANT_LOW_WARN = "audio/sfx_enchant_low.wav";
    public static final String SFX_IMPACT_BOOM = "audio/sfx_impact_boom.wav";
    public static final String SFX_SWORD_SHEATHE = "audio/sfx_sword_sheathe.wav";
    public static final String SFX_PARRY_CLANG = "audio/sfx_parry_clang.wav";
    public static final String SFX_FIRE_BURST = "audio/sfx_fire_burst.wav";
    public static final String SFX_SPORE_HISS = "audio/sfx_spore_hiss.wav";
    public static final String SFX_GALE_WHOOSH = "audio/sfx_gale_whoosh.wav";
    public static final String SFX_UI_HOVER = "audio/sfx_ui_hover.wav";
    public static final String SFX_UI_CLICK = "audio/sfx_ui_click.wav";
    public static final String SFX_AUGMENT_OPEN = "audio/sfx_augment_open.wav";
    public static final String SFX_AUGMENT_PICK = "audio/sfx_augment_pick.wav";
    public static final String SFX_BEACON_ALERT = "audio/sfx_beacon_alert.wav";
    public static final String SFX_HEAVY_SLASH = "audio/sfx_heavy_slash.wav";
    public static final String SFX_BOSS_ULT = "audio/sfx_boss_ult.wav";
    public static final String SFX_CRYSTAL_SHATTER = "audio/sfx_crystal_shatter.wav";

    /** 全部 6 首无损原创配乐键名清单。 */
    public static final List<String> KNOWN_BGM_KEYS = List.of(
            AssetKeys.BGM_UNDERGROUND_MENU,
            AssetKeys.BGM_ASH_PLAIN_BATTLE,
            BGM_GLASS_HIGHWAY,
            AssetKeys.BGM_BOSS_TIDE_THROAT,
            BGM_VICTORY_ENDING,
            BGM_DEFEAT_ENDING
    );

    /** 全部 22 条写实与 UI SFX 音效键名清单（供启动期预加载至内存池）。 */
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
            SFX_GALE_WHOOSH,
            SFX_UI_HOVER,
            SFX_UI_CLICK,
            SFX_AUGMENT_OPEN,
            SFX_AUGMENT_PICK,
            SFX_BEACON_ALERT,
            SFX_HEAVY_SLASH,
            SFX_BOSS_ULT,
            SFX_CRYSTAL_SHATTER
    );

    private final Map<String, AudioClip> sfxCache = Collections.synchronizedMap(new HashMap<>());
    private final Map<String, Long> lastSfxPlayNanos = Collections.synchronizedMap(new HashMap<>());
    private final Set<String> missingAudioKeys = Collections.synchronizedSet(new HashSet<>());
    private final Set<String> proceduralFallbackKeys = Collections.synchronizedSet(new HashSet<>());
    private final Map<String, Path> proceduralWavFiles = Collections.synchronizedMap(new HashMap<>());
    private final Random sfxJitterRandom = new Random(0xA0D102026L);

    private MediaPlayer activeBgmPlayer;
    private MediaPlayer fadingOutBgmPlayer;
    private double fadingOutStartGain = 0.0;
    private double fadingOutRemaining = 0.0;
    private double fadingOutDuration = BGM_FADE_OUT_SECONDS;
    private double bgmFadeInElapsed = 0.0;
    private boolean bgmFadingIn = false;
    private long bgmTransitionGeneration = 0L;
    private double smoothedDuckMultiplier = 1.0;
    private double lastSmoothedHardwareBgmVolume = 0.0;
    private AnimationTimer transitionTimer;
    private long transitionLastNanos = 0L;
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
     * 对数听感音量曲线（dB 近似映射）：避免线性插值前半段无感、末尾骤停。
     * {@code linear01 <= 0 -> 0.0}，{@code >= 1 -> 1.0}。
     */
    public static double computePerceptualGain(double linear01) {
        if (!Double.isFinite(linear01) || linear01 <= 0.0) {
            return 0.0;
        }
        if (linear01 >= 1.0) {
            return 1.0;
        }
        double dbMapped = Math.pow(10.0, (linear01 - 1.0) * 1.8);
        double floor = Math.pow(10.0, -1.8);
        return Math.max(0.0, Math.min(1.0, (dbMapped - floor) / (1.0 - floor)));
    }

    /**
     * 播放循环背景音乐（双轨交叉渐变 Crossfade：旧曲 700ms 淡出销毁，新曲 1000ms 从 0 淡入）。
     * 快速连续切屏时立即取消并销毁上一条仍在淡出的旧轨，严禁叠音或幽灵残留。
     */
    public void playBgm(String assetKey) {
        if (assetKey == null || assetKey.isBlank()) {
            return;
        }
        if (Objects.equals(currentBgmKey, assetKey)) {
            applyBgmVolume();
            return;
        }

        // 快速切歌竞态保护：立刻停止销毁任何上一条仍在淡出的旧轨
        disposeFadingOutPlayer();
        bgmTransitionGeneration++;

        // 将当前活跃曲目移交为淡出轨（700ms 对数衰减）
        if (activeBgmPlayer != null) {
            fadingOutBgmPlayer = activeBgmPlayer;
            fadingOutStartGain = lastSmoothedHardwareBgmVolume > 0.0 ? lastSmoothedHardwareBgmVolume : computeEffectiveBgmVolume();
            fadingOutRemaining = BGM_FADE_OUT_SECONDS;
            fadingOutDuration = BGM_FADE_OUT_SECONDS;
            activeBgmPlayer = null;
        } else if (currentBgmKey != null) {
            // 无头/无硬件状态下同样记录淡出状态以便验证
            fadingOutStartGain = lastSmoothedHardwareBgmVolume > 0.0 ? lastSmoothedHardwareBgmVolume : computeEffectiveBgmVolume();
            fadingOutRemaining = BGM_FADE_OUT_SECONDS;
            fadingOutDuration = BGM_FADE_OUT_SECONDS;
        } else {
            fadingOutRemaining = 0.0;
            fadingOutStartGain = 0.0;
        }

        currentBgmKey = assetKey;
        bgmFadeInElapsed = 0.0;
        bgmFadingIn = true;
        lastSmoothedHardwareBgmVolume = 0.0;

        if (missingAudioKeys.contains(assetKey)) {
            bgmFadingIn = false;
            return;
        }
        URL url = getClass().getResource(ASSET_PREFIX + assetKey);
        if (url == null) {
            missingAudioKeys.add(assetKey);
            bgmFadingIn = false;
            return;
        }
        if (!hardwarePlaybackEnabled) {
            return;
        }
        try {
            Media media = new Media(url.toExternalForm());
            MediaPlayer player = new MediaPlayer(media);
            player.setCycleCount(MediaPlayer.INDEFINITE);
            player.setVolume(0.0);
            activeBgmPlayer = player;
            player.play();
            ensureTransitionTimerRunning();
        } catch (Throwable t) {
            LOGGER.log(Level.FINE, "无法初始化 BGM MediaPlayer（无声卡或无头环境）: " + assetKey, t);
            missingAudioKeys.add(assetKey);
            activeBgmPlayer = null;
            bgmFadingIn = false;
        }
    }

    /**
     * 平滑淡出并停止当前背景音乐（700ms 对数衰减后安全释放）。
     */
    public void stopBgmWithFade() {
        disposeFadingOutPlayer();
        bgmTransitionGeneration++;
        if (activeBgmPlayer != null) {
            fadingOutBgmPlayer = activeBgmPlayer;
            fadingOutStartGain = lastSmoothedHardwareBgmVolume > 0.0 ? lastSmoothedHardwareBgmVolume : computeEffectiveBgmVolume();
            fadingOutRemaining = BGM_FADE_OUT_SECONDS;
            fadingOutDuration = BGM_FADE_OUT_SECONDS;
            activeBgmPlayer = null;
            ensureTransitionTimerRunning();
        } else if (currentBgmKey != null) {
            fadingOutStartGain = lastSmoothedHardwareBgmVolume > 0.0 ? lastSmoothedHardwareBgmVolume : computeEffectiveBgmVolume();
            fadingOutRemaining = BGM_FADE_OUT_SECONDS;
            fadingOutDuration = BGM_FADE_OUT_SECONDS;
        }
        currentBgmKey = null;
        bgmFadingIn = false;
        bgmFadeInElapsed = 0.0;
    }

    /**
     * 立即停止并释放所有活跃与正在淡出的背景音乐轨道。
     */
    public void stopBgm() {
        bgmTransitionGeneration++;
        disposeFadingOutPlayer();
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
        bgmFadingIn = false;
        bgmFadeInElapsed = 0.0;
        lastSmoothedHardwareBgmVolume = 0.0;
        currentBgmKey = null;
    }

    private void disposeFadingOutPlayer() {
        if (fadingOutBgmPlayer != null) {
            try {
                fadingOutBgmPlayer.stop();
                fadingOutBgmPlayer.dispose();
            } catch (Throwable t) {
                LOGGER.log(Level.FINE, "释放淡出 BGM 轨时跳过异常", t);
            } finally {
                fadingOutBgmPlayer = null;
            }
        }
        fadingOutRemaining = 0.0;
        fadingOutStartGain = 0.0;
    }

    /**
     * 推进 BGM 双轨淡出/淡入与平滑 Ducking 包络（可由内置 FX {@link AnimationTimer} 或无头单测驱动）。
     */
    public void updateBgmTransition(double realDt) {
        if (!Double.isFinite(realDt) || realDt <= 0.0) {
            return;
        }
        double dt = Math.min(realDt, 0.10);

        // 1. 淡出旧轨（700ms dB 对数衰减至 0 后彻底 stop/dispose）
        if (fadingOutRemaining > 0.0) {
            fadingOutRemaining = Math.max(0.0, fadingOutRemaining - dt);
            double norm = fadingOutDuration > 1e-6 ? (fadingOutRemaining / fadingOutDuration) : 0.0;
            double outGain = fadingOutStartGain * computePerceptualGain(norm);
            if (fadingOutBgmPlayer != null) {
                try {
                    fadingOutBgmPlayer.setVolume(clampVolume(outGain));
                } catch (Throwable t) {
                    LOGGER.log(Level.FINE, "淡出旧轨设置音量跳过异常", t);
                }
            }
            if (fadingOutRemaining <= 0.0) {
                disposeFadingOutPlayer();
            }
        }

        // 2. 淡入新轨（1000ms dB 对数曲线爬升至目标音量）
        if (bgmFadingIn) {
            bgmFadeInElapsed += dt;
            if (bgmFadeInElapsed >= BGM_FADE_IN_SECONDS) {
                bgmFadeInElapsed = BGM_FADE_IN_SECONDS;
                bgmFadingIn = false;
            }
        }

        // 3. 平滑 Ducking 包络（150ms 压低 / 500ms 回升）
        double targetDuckMult = resolveTargetDuckMultiplier();
        if (smoothedDuckMultiplier > targetDuckMult) {
            double step = dt / DUCK_ATTACK_SECONDS;
            smoothedDuckMultiplier = Math.max(targetDuckMult, smoothedDuckMultiplier - step);
        } else if (smoothedDuckMultiplier < targetDuckMult) {
            double step = dt / DUCK_RELEASE_SECONDS;
            smoothedDuckMultiplier = Math.min(targetDuckMult, smoothedDuckMultiplier + step);
        }

        applySmoothedHardwareVolume();
    }

    private double resolveTargetDuckMultiplier() {
        if (!bgmDucked) {
            return 1.0;
        }
        double base = computeBaseBgmVolume();
        if (base <= 1e-6) {
            return 0.0;
        }
        return clampVolume(bgmDuckTargetVolume / base);
    }

    private double computeBaseBgmVolume() {
        if (muted) {
            return 0.0;
        }
        double factor = bossIntensity ? BOSS_INTENSITY_FACTOR : NORMAL_INTENSITY_FACTOR;
        return clampVolume(masterVolume * bgmVolume * factor);
    }

    private void applySmoothedHardwareVolume() {
        double base = computeBaseBgmVolume();
        double fadeFactor = bgmFadingIn
                ? computePerceptualGain(bgmFadeInElapsed / BGM_FADE_IN_SECONDS)
                : 1.0;
        double hwVol = clampVolume(base * fadeFactor * smoothedDuckMultiplier);
        lastSmoothedHardwareBgmVolume = hwVol;
        if (activeBgmPlayer != null) {
            try {
                activeBgmPlayer.setVolume(hwVol);
            } catch (Throwable t) {
                LOGGER.log(Level.FINE, "设置平滑 BGM 音量时跳过底层状态异常", t);
            }
        }
    }

    private void ensureTransitionTimerRunning() {
        if (!hardwarePlaybackEnabled) {
            return;
        }
        try {
            if (transitionTimer == null) {
                transitionTimer = new AnimationTimer() {
                    @Override
                    public void handle(long now) {
                        if (transitionLastNanos == 0L) {
                            transitionLastNanos = now;
                            return;
                        }
                        double dt = Math.min(0.10, Math.max(0.0, (now - transitionLastNanos) / 1_000_000_000.0));
                        transitionLastNanos = now;
                        updateBgmTransition(dt);
                        if (!isBgmTransitioning()) {
                            transitionTimer.stop();
                            transitionLastNanos = 0L;
                        }
                    }
                };
            }
            transitionLastNanos = 0L;
            transitionTimer.start();
        } catch (Throwable t) {
            LOGGER.log(Level.FINE, "无头环境下跳过 BGM 渐变 AnimationTimer 启动", t);
        }
    }

    public boolean isBgmTransitioning() {
        double targetDuck = resolveTargetDuckMultiplier();
        return fadingOutRemaining > 0.0
                || bgmFadingIn
                || Math.abs(smoothedDuckMultiplier - targetDuck) > 0.002;
    }

    public double getBgmFadeInProgress() {
        if (!bgmFadingIn) {
            return currentBgmKey != null ? 1.0 : 0.0;
        }
        return Math.max(0.0, Math.min(1.0, bgmFadeInElapsed / BGM_FADE_IN_SECONDS));
    }

    public double getFadingOutRemainingSeconds() {
        return fadingOutRemaining;
    }

    public boolean hasActiveFadingOutTrack() {
        return fadingOutBgmPlayer != null || fadingOutRemaining > 0.0;
    }

    public long getBgmTransitionGeneration() {
        return bgmTransitionGeneration;
    }

    public double getSmoothedHardwareBgmVolume() {
        return lastSmoothedHardwareBgmVolume;
    }

    public double getSmoothedDuckMultiplier() {
        return smoothedDuckMultiplier;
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
     * 播放前哨信标塔尖水晶崩裂音效（{@link #SFX_CRYSTAL_SHATTER}）。
     */
    public void playCrystalShatterSfx() {
        playSfx(SFX_CRYSTAL_SHATTER);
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
     * 播放轻量 UI 悬停微响（80ms 节流，优先 {@link #SFX_UI_HOVER}，缺文件回落 {@link AssetKeys#SFX_CARD_DRAW}）。
     */
    public void playUiHoverSfx() {
        if (muted) {
            return;
        }
        long now = System.nanoTime();
        Long prev = lastSfxPlayNanos.get("__ui_hover__");
        if (prev != null && (now - prev) < UI_HOVER_THROTTLE_NS) {
            return;
        }
        lastSfxPlayNanos.put("__ui_hover__", now);
        String key = resolveAvailableUiSfxKey(SFX_UI_HOVER, AssetKeys.SFX_CARD_DRAW);
        double scale = SFX_UI_HOVER.equals(key) ? 0.50 : 0.28;
        playUiScaledSfx(key, scale, SFX_UI_HOVER.equals(key) ? 1.0 : 1.12);
    }

    /**
     * 播放轻量 UI 点击确认音（优先 {@link #SFX_UI_CLICK}，缺文件回落 {@link AssetKeys#SFX_CARD_DRAW}）。
     */
    public void playUiClickSfx() {
        if (muted) {
            return;
        }
        String key = resolveAvailableUiSfxKey(SFX_UI_CLICK, AssetKeys.SFX_CARD_DRAW);
        double scale = SFX_UI_CLICK.equals(key) ? 0.72 : 0.52;
        playUiScaledSfx(key, scale, SFX_UI_CLICK.equals(key) ? 1.0 : 0.94);
    }

    /** 播放战地增幅三选一弹窗开启音效（优先 {@link #SFX_AUGMENT_OPEN}）。 */
    public void playUiAugmentOpenSfx() {
        if (muted) {
            return;
        }
        String key = resolveAvailableUiSfxKey(SFX_AUGMENT_OPEN, AssetKeys.SFX_CARD_DRAW);
        playUiScaledSfx(key, 0.78, 1.0);
    }

    /** 播放战地增幅三选一选取确认音效（优先 {@link #SFX_AUGMENT_PICK}）。 */
    public void playUiAugmentPickSfx() {
        if (muted) {
            return;
        }
        String key = resolveAvailableUiSfxKey(SFX_AUGMENT_PICK, AssetKeys.SFX_CARD_MERGE);
        playUiScaledSfx(key, 0.85, 1.0);
    }

    /** 播放前哨信标受击警示音（优先 {@link #SFX_BEACON_ALERT}）。 */
    public void playBeaconAlertSfx() {
        if (muted) {
            return;
        }
        String key = resolveAvailableUiSfxKey(SFX_BEACON_ALERT, AssetKeys.SFX_SONIC_INTERRUPT);
        playUiScaledSfx(key, 0.82, 1.0);
    }

    /** 播放阿锈第 3 段蓄力重劈终结音效（优先 {@link #SFX_HEAVY_SLASH}）。 */
    public void playHeavySlashSfx() {
        if (muted) {
            return;
        }
        String key = resolveAvailableUiSfxKey(SFX_HEAVY_SLASH, AssetKeys.SFX_MELEE_SLASH);
        playUiScaledSfx(key, 1.0, SFX_HEAVY_SLASH.equals(key) ? 1.0 : 0.78);
    }

    /** 播放潮喉 Boss 蓄力光束重炮爆发拟音（优先 {@link #SFX_BOSS_ULT}，回落 {@link #SFX_IMPACT_BOOM}）。 */
    public void playBossUltSfx() {
        if (muted) {
            return;
        }
        String key = resolveAvailableUiSfxKey(SFX_BOSS_ULT, SFX_IMPACT_BOOM);
        playUiScaledSfx(key, 1.0, 1.0);
    }

    private String resolveAvailableUiSfxKey(String preferredKey, String fallbackKey) {
        if (sfxCache.containsKey(preferredKey) || getClass().getResource(ASSET_PREFIX + preferredKey) != null) {
            return preferredKey;
        }
        return fallbackKey;
    }

    private void playUiScaledSfx(String assetKey, double volumeScale, double rate) {
        if (!hardwarePlaybackEnabled) {
            sfxTriggerCount++;
            lastPlayedSfxKey = assetKey;
            return;
        }
        AudioClip clip = sfxCache.get(assetKey);
        if (clip == null) {
            URL url = getClass().getResource(ASSET_PREFIX + assetKey);
            if (url != null) {
                clip = tryCreateAudioClip(assetKey, url.toExternalForm());
                if (clip != null) {
                    sfxCache.put(assetKey, clip);
                }
            }
        }
        if (clip == null) {
            return;
        }
        try {
            double vol = clampVolume(masterVolume * sfxVolume * volumeScale);
            clip.play(vol, 0.0, rate, 0.0, 1);
        } catch (Throwable t) {
            LOGGER.log(Level.FINE, "跳过 UI 交互音效: " + assetKey, t);
        }
    }

    /**
     * 高光演出（如 Cut-in / Boss 慢动作）专用动态压低：在 150ms 内平滑压至 {@code relativeScale}，
     * 结束后 500ms 平滑回升至原音量。
     */
    public void duckBgmForShowcase(double relativeScale, double holdSeconds) {
        double base = computeBaseBgmVolume();
        double target = clampVolume(base * Math.max(0.0, Math.min(1.0, relativeScale)));
        if (bgmDucked && bgmDuckTargetVolume < target && bgmDuckRemainingSeconds > holdSeconds) {
            return;
        }
        duckBgm(target, holdSeconds);
    }

    /**
     * 临时压低或静默 BGM 音量（Audio Ducking），不覆盖用户原 {@link #bgmVolume} 设置；
     * 逻辑状态即时生效，硬件音量经 150ms 平滑衰减与 500ms 平滑回升过渡。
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
        ensureTransitionTimerRunning();
        applyBgmVolume();
    }

    /**
     * 使用真实帧耗时推进 BGM 静默/压低计时器及平滑淡入淡出包络，到期自动无损恢复原音量。
     */
    public void updateAudioDucking(double realDt) {
        if (!Double.isFinite(realDt) || realDt <= 0.0) {
            return;
        }
        if (bgmDucked) {
            bgmDuckRemainingSeconds -= realDt;
            if (bgmDuckRemainingSeconds <= 0.0) {
                restoreBgmVolume();
            }
        }
        updateBgmTransition(realDt);
    }

    /**
     * 强制解除 BGM 静默/压低状态并触发 500ms 平滑回升至用户原始音量（幂等、安全）。
     */
    public void restoreBgmVolume() {
        boolean wasDucked = this.bgmDucked;
        this.bgmDucked = false;
        this.bgmDuckTargetVolume = 1.0;
        this.bgmDuckRemainingSeconds = 0.0;
        if (wasDucked) {
            ensureTransitionTimerRunning();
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
        if (transitionTimer != null) {
            try {
                transitionTimer.stop();
            } catch (Throwable t) {
                LOGGER.log(Level.FINE, "停止 BGM 渐变定时器时跳过异常", t);
            }
            transitionTimer = null;
        }
        restoreBgmVolume();
        stopBgm();
        smoothedDuckMultiplier = 1.0;
        sfxCache.clear();
        lastSfxPlayNanos.clear();
        missingAudioKeys.clear();
        proceduralFallbackKeys.clear();
    }

    private void applyBgmVolume() {
        if (activeBgmPlayer == null) {
            return;
        }
        if (isBgmTransitioning()) {
            applySmoothedHardwareVolume();
            return;
        }
        try {
            double vol = computeEffectiveBgmVolume();
            lastSmoothedHardwareBgmVolume = vol;
            activeBgmPlayer.setVolume(vol);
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
