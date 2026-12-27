package com.nwpu.dome.engine;

import com.nwpu.dome.api.AssetKeys;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;

/**
 * 纯 Java 物理质感程序化音效合成器（44.1kHz / 16-bit / 单声道 RIFF WAVE）。
 *
 * <p><b>职责：</b>
 * 当 {@code assets/audio/*.wav} 外部高质感素材尚未到位时，自动合成无 8-bit 方波感的战斗音效：
 * 2 极点状态变量带通滤波器扫频刀风、低频 Sub-bass 命中下潜、非谐金属泛音破甲、机械滑槽抽卡、
 * 晶莹合牌和弦共振与 P5 斩鸣大招切入音。
 * </p>
 */
public final class ProceduralSfxSynthesizer {

    public static final int SAMPLE_RATE = 44100;
    private static final double TWO_PI = Math.PI * 2.0;

    private ProceduralSfxSynthesizer() {
    }

    /** 判断指定资源键名是否支持程序化兜底合成。 */
    public static boolean supportsKey(String assetKey) {
        if (assetKey == null || assetKey.isBlank()) {
            return false;
        }
        return switch (assetKey) {
            case AssetKeys.SFX_MELEE_SLASH,
                 AudioEngine.SFX_HIT_IMPACT,
                 AssetKeys.SFX_BREAK_STRIKE,
                 AssetKeys.SFX_CARD_DRAW,
                 AssetKeys.SFX_CARD_MERGE,
                 AssetKeys.SFX_SONIC_INTERRUPT,
                 AudioEngine.ULTIMATE_CUTIN_SFX_KEY,
                 AudioEngine.SFX_ENCHANT_LOW_WARN,
                 AudioEngine.SFX_IMPACT_BOOM,
                 AudioEngine.SFX_SWORD_SHEATHE -> true;
            default -> false;
        };
    }

    /** 合成归一化浮点采样数组（所有值严格位于 {@code [-1.0, 1.0]}，无 NaN）。 */
    public static double[] synthesizeSamples(String assetKey) {
        if (!supportsKey(assetKey)) {
            return new double[0];
        }
        double[] raw = switch (assetKey) {
            case AssetKeys.SFX_MELEE_SLASH -> synthMeleeSlash();
            case AudioEngine.SFX_HIT_IMPACT -> synthHitImpact();
            case AssetKeys.SFX_BREAK_STRIKE -> synthBreakStrike();
            case AssetKeys.SFX_CARD_DRAW -> synthCardDraw();
            case AssetKeys.SFX_CARD_MERGE -> synthCardMerge();
            case AssetKeys.SFX_SONIC_INTERRUPT -> synthSonicInterrupt();
            case AudioEngine.ULTIMATE_CUTIN_SFX_KEY -> synthUltimateCutIn();
            case AudioEngine.SFX_ENCHANT_LOW_WARN -> synthEnchantLowWarn();
            case AudioEngine.SFX_IMPACT_BOOM -> synthImpactBoom();
            case AudioEngine.SFX_SWORD_SHEATHE -> synthSwordSheathe();
            default -> new double[0];
        };
        applySoftLimiter(raw);
        return raw;
    }

    /** 合成标准 44 字节头 RIFF/WAVE 字节数组（44.1kHz, 16-bit PCM, 单声道）。 */
    public static byte[] synthesizeWavBytes(String assetKey) {
        double[] samples = synthesizeSamples(assetKey);
        if (samples.length == 0) {
            return new byte[0];
        }
        return encodePcm16MonoWav(samples);
    }

    private static double[] synthMeleeSlash() {
        int n = (int) Math.round(SAMPLE_RATE * 0.19);
        double[] out = new double[n];
        Random rng = new Random(0x51A5401L);
        SvfFilter filter = new SvfFilter();
        double bladePhase = 0.0;

        for (int i = 0; i < n; i++) {
            double t = (double) i / SAMPLE_RATE;
            double p = (double) i / n;
            double env = attackDecayEnv(t, 0.008, 0.068) * (1.0 - p * 0.35);

            // 滤波噪声扫频刀风（3600Hz -> 520Hz）
            double cutoff = expSweep(3600.0, 520.0, p);
            double noise = rng.nextDouble() * 2.0 - 1.0;
            double whoosh = filter.processBandpass(noise, cutoff, 2.2);

            // 18% 低中频金属刃鸣扫频（680Hz -> 290Hz）
            double bladeFreq = expSweep(680.0, 290.0, p);
            bladePhase += TWO_PI * bladeFreq / SAMPLE_RATE;
            double bladeRing = Math.sin(bladePhase) * Math.exp(-t * 22.0);

            out[i] = (whoosh * 1.15 + bladeRing * 0.18) * env * 1.25;
        }
        return out;
    }

    private static double[] synthHitImpact() {
        int n = (int) Math.round(SAMPLE_RATE * 0.17);
        double[] out = new double[n];
        Random rng = new Random(0x1171A1L);
        SvfFilter crispFilter = new SvfFilter();
        double subPhase = 0.0;
        double bodyPhase = 0.0;

        for (int i = 0; i < n; i++) {
            double t = (double) i / SAMPLE_RATE;
            double p = (double) i / n;

            // 低频 Sub-bass 命中下潜（145Hz -> 42Hz）
            double subFreq = expSweep(145.0, 42.0, Math.min(1.0, p * 1.4));
            subPhase += TWO_PI * subFreq / SAMPLE_RATE;
            double sub = Math.sin(subPhase) * attackDecayEnv(t, 0.002, 0.055);

            // 沉闷实体闷击（240Hz -> 110Hz）
            double bodyFreq = expSweep(240.0, 110.0, p);
            bodyPhase += TWO_PI * bodyFreq / SAMPLE_RATE;
            double body = Math.sin(bodyPhase) * attackDecayEnv(t, 0.003, 0.032) * 0.55;

            // 22ms 高通瞬态脆响（1800Hz 带通噪声）
            double noise = rng.nextDouble() * 2.0 - 1.0;
            double crisp = (t <= 0.035)
                    ? crispFilter.processBandpass(noise, 1800.0, 1.5) * Math.exp(-t * 120.0) * 0.85
                    : 0.0;

            out[i] = (sub * 0.95 + body + crisp) * 1.2;
        }
        return out;
    }

    private static double[] synthBreakStrike() {
        int n = (int) Math.round(SAMPLE_RATE * 0.42);
        double[] out = new double[n];
        Random rng = new Random(0xB2EA4001L);
        SvfFilter sparkFilter = new SvfFilter();
        double subPhase = 0.0;
        double[] metallicFreqs = {1046.0, 1568.0, 2217.0, 3136.0, 4186.0};
        double[] metallicDelays = {0.0, 0.003, 0.006, 0.009, 0.012};
        double[] metallicDecays = {7.5, 9.5, 11.5, 14.0, 17.0};
        double[] metallicAmps = {0.28, 0.24, 0.19, 0.15, 0.11};

        for (int i = 0; i < n; i++) {
            double t = (double) i / SAMPLE_RATE;
            double p = (double) i / n;

            // 深沉 Sub-bass 冲击（165Hz -> 36Hz）
            double subFreq = expSweep(165.0, 36.0, Math.min(1.0, p * 1.5));
            subPhase += TWO_PI * subFreq / SAMPLE_RATE;
            double sub = Math.sin(subPhase) * attackDecayEnv(t, 0.002, 0.11) * 0.95;

            // 清脆非谐金属破甲泛音群
            double metal = 0.0;
            for (int k = 0; k < metallicFreqs.length; k++) {
                double localT = t - metallicDelays[k];
                if (localT > 0.0) {
                    metal += Math.sin(TWO_PI * metallicFreqs[k] * localT)
                            * Math.min(1.0, localT / 0.002)
                            * Math.exp(-localT * metallicDecays[k])
                            * metallicAmps[k];
                }
            }

            // 60ms 火星高频噪声
            double noise = rng.nextDouble() * 2.0 - 1.0;
            double sparks = (t <= 0.085)
                    ? sparkFilter.processBandpass(noise, expSweep(4200.0, 1600.0, t / 0.085), 1.8)
                    * Math.exp(-t * 44.0) * 0.85
                    : 0.0;

            out[i] = (sub + metal + sparks) * 1.15;
        }
        return out;
    }

    private static double[] synthCardDraw() {
        int n = (int) Math.round(SAMPLE_RATE * 0.15);
        double[] out = new double[n];
        Random rng = new Random(0xCA2D01L);
        SvfFilter slideFilter = new SvfFilter();

        for (int i = 0; i < n; i++) {
            double t = (double) i / SAMPLE_RATE;
            double p = (double) i / n;

            // 上行带通机械滑槽声（1100Hz -> 2800Hz）
            double cutoff = expSweep(1100.0, 2800.0, p);
            double noise = rng.nextDouble() * 2.0 - 1.0;
            double slide = slideFilter.processBandpass(noise, cutoff, 2.8) * attackDecayEnv(t, 0.006, 0.052) * 0.72;

            // 清脆金属卡扣声（1760 + 2640 Hz）
            double snapT = t - 0.045;
            double snap = 0.0;
            if (snapT > 0.0) {
                double snapEnv = Math.min(1.0, snapT / 0.0015) * Math.exp(-snapT * 42.0);
                snap = (Math.sin(TWO_PI * 1760.0 * snapT) * 0.55
                        + Math.sin(TWO_PI * 2640.0 * snapT) * 0.35) * snapEnv * 0.65;
            }

            out[i] = (slide + snap) * 1.2;
        }
        return out;
    }

    private static double[] synthCardMerge() {
        int n = (int) Math.round(SAMPLE_RATE * 0.34);
        double[] out = new double[n];
        Random rng = new Random(0xAE26E01L);
        SvfFilter dustFilter = new SvfFilter();
        double glidePhase = 0.0;

        for (int i = 0; i < n; i++) {
            double t = (double) i / SAMPLE_RATE;
            double p = (double) i / n;

            // 上行金属滑音（880Hz -> 1318.5Hz）
            double glideFreq = expSweep(880.0, 1318.5, Math.min(1.0, p * 2.1));
            glidePhase += TWO_PI * glideFreq / SAMPLE_RATE;
            double glide = Math.sin(glidePhase) * attackDecayEnv(t, 0.005, 0.12) * 0.32;

            // 晶莹金属和弦共振（1318.5Hz + 1760Hz + 2637Hz）
            double bellT = t - 0.035;
            double bell = 0.0;
            if (bellT > 0.0) {
                double bellEnv = Math.min(1.0, bellT / 0.004) * Math.exp(-bellT * 9.0);
                bell = (Math.sin(TWO_PI * 1318.5 * bellT) * 0.42
                        + Math.sin(TWO_PI * 1760.0 * bellT) * 0.34
                        + Math.sin(TWO_PI * 2637.0 * bellT) * 0.16) * bellEnv;
            }

            double noise = rng.nextDouble() * 2.0 - 1.0;
            double shimmer = dustFilter.processBandpass(noise, expSweep(2200.0, 4800.0, p), 3.6)
                    * attackDecayEnv(t, 0.015, 0.14) * 0.25;

            out[i] = (glide + bell + shimmer) * 1.15;
        }
        return out;
    }

    private static double[] synthSonicInterrupt() {
        int n = (int) Math.round(SAMPLE_RATE * 0.40);
        double[] out = new double[n];
        double carrierPhase = 0.0;
        double modPhase = 0.0;
        double subPhase = 0.0;

        for (int i = 0; i < n; i++) {
            double t = (double) i / SAMPLE_RATE;
            double p = (double) i / n;

            // FM 调制高频声呐扫频（1480Hz -> 340Hz）
            double modFreq = expSweep(52.0, 18.0, p);
            modPhase += TWO_PI * modFreq / SAMPLE_RATE;
            double carrierFreq = expSweep(1480.0, 340.0, p) + Math.sin(modPhase) * 85.0 * (1.0 - p);
            carrierPhase += TWO_PI * carrierFreq / SAMPLE_RATE;
            double sonar = Math.sin(carrierPhase) * attackDecayEnv(t, 0.004, 0.14) * 0.58;

            // Sub-bass 气浪震荡（120Hz -> 38Hz）
            double subFreq = expSweep(120.0, 38.0, p);
            subPhase += TWO_PI * subFreq / SAMPLE_RATE;
            double sub = Math.sin(subPhase) * attackDecayEnv(t, 0.003, 0.15) * 0.72;

            out[i] = (sonar + sub) * 1.15;
        }
        return out;
    }

    private static double[] synthUltimateCutIn() {
        int n = (int) Math.round(SAMPLE_RATE * 0.52);
        double[] out = new double[n];
        Random rng = new Random(0xC071001L);
        SvfFilter windFilter = new SvfFilter();
        double subPhase = 0.0;

        for (int i = 0; i < n; i++) {
            double t = (double) i / SAMPLE_RATE;
            double p = (double) i / n;

            // P5 斩鸣金属三和弦（1320 / 1980 / 2970 Hz）
            double chordEnv = attackDecayEnv(t, 0.004, 0.19);
            double chord = (Math.sin(TWO_PI * 1320.0 * t) * 0.34
                    + Math.sin(TWO_PI * 1980.0 * t) * 0.28
                    + Math.sin(TWO_PI * 2970.0 * t) * 0.20) * chordEnv;

            // 强风带通扫频
            double noise = rng.nextDouble() * 2.0 - 1.0;
            double wind = windFilter.processBandpass(noise, expSweep(3900.0, 620.0, p), 1.9)
                    * attackDecayEnv(t, 0.012, 0.18) * 0.72;

            // 深沉 Sub-bass 砸落（150Hz -> 34Hz）
            double subFreq = expSweep(150.0, 34.0, Math.min(1.0, p * 1.35));
            subPhase += TWO_PI * subFreq / SAMPLE_RATE;
            double sub = Math.sin(subPhase) * attackDecayEnv(t, 0.003, 0.20) * 0.85;

            out[i] = (chord + wind + sub) * 1.1;
        }
        return out;
    }

    private static double[] synthEnchantLowWarn() {
        int n = (int) Math.round(SAMPLE_RATE * 0.14);
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            double t = (double) i / SAMPLE_RATE;
            double first = t < 0.065
                    ? Math.sin(TWO_PI * 1175.0 * t) * attackDecayEnv(t, 0.004, 0.032) * 0.52
                    : 0.0;
            double t2 = t - 0.065;
            double second = t2 > 0.0
                    ? Math.sin(TWO_PI * 1568.0 * t2) * attackDecayEnv(t2, 0.004, 0.038) * 0.48
                    : 0.0;
            out[i] = first + second;
        }
        return out;
    }

    private static double[] synthImpactBoom() {
        int n = (int) Math.round(SAMPLE_RATE * 0.64);
        double[] out = new double[n];
        Random rng = new Random(0xB00A2026L);
        SvfFilter rumbleFilter = new SvfFilter();
        SvfFilter crackFilter = new SvfFilter();
        double subPhase = 0.0;
        double punchPhase = 0.0;

        for (int i = 0; i < n; i++) {
            double t = (double) i / SAMPLE_RATE;
            double p = (double) i / n;

            // 深沉电影级低频冲击下潜（130Hz -> 28Hz）
            double subFreq = expSweep(130.0, 28.0, Math.min(1.0, p * 1.25));
            subPhase += TWO_PI * subFreq / SAMPLE_RATE;
            double sub = Math.sin(subPhase) * attackDecayEnv(t, 0.003, 0.22) * 1.15;

            // 中低频胸腔压迫感重击（260Hz -> 62Hz）
            double punchFreq = expSweep(260.0, 62.0, Math.min(1.0, p * 1.8));
            punchPhase += TWO_PI * punchFreq / SAMPLE_RATE;
            double punch = Math.sin(punchPhase) * attackDecayEnv(t, 0.002, 0.09) * 0.65;

            // 宽频冲击气浪与瞬态撕裂噪声
            double noise = rng.nextDouble() * 2.0 - 1.0;
            double rumble = rumbleFilter.processBandpass(noise, expSweep(460.0, 120.0, p), 1.4)
                    * attackDecayEnv(t, 0.006, 0.24) * 0.85;
            double crack = (t <= 0.075)
                    ? crackFilter.processBandpass(noise, expSweep(3400.0, 900.0, t / 0.075), 1.8)
                    * Math.exp(-t * 52.0) * 0.72
                    : 0.0;

            out[i] = (sub + punch + rumble + crack) * 1.1;
        }
        return out;
    }

    private static double[] synthSwordSheathe() {
        int n = (int) Math.round(SAMPLE_RATE * 0.28);
        double[] out = new double[n];
        Random rng = new Random(0x54EA74EL);
        SvfFilter hissFilter = new SvfFilter();
        double ringPhase = 0.0;

        for (int i = 0; i < n; i++) {
            double t = (double) i / SAMPLE_RATE;
            double p = (double) i / n;

            // 清冽高频拔刀/归鞘金属刃鸣（2450Hz -> 4200Hz 微扬泛音）
            double ringFreq = expSweep(2450.0, 4200.0, Math.min(1.0, p * 1.4));
            ringPhase += TWO_PI * ringFreq / SAMPLE_RATE;
            double ring = (Math.sin(ringPhase) * 0.45
                    + Math.sin(ringPhase * 1.498) * 0.24) * attackDecayEnv(t, 0.004, 0.085);

            // 高频空气破风划过声
            double noise = rng.nextDouble() * 2.0 - 1.0;
            double hiss = hissFilter.processBandpass(noise, expSweep(5600.0, 1900.0, p), 3.0)
                    * attackDecayEnv(t, 0.006, 0.072) * 0.75;

            // 0.13s 归鞘清脆金属卡榫声
            double clickT = t - 0.13;
            double click = 0.0;
            if (clickT > 0.0) {
                double clickEnv = Math.min(1.0, clickT / 0.0012) * Math.exp(-clickT * 38.0);
                click = (Math.sin(TWO_PI * 3120.0 * clickT) * 0.55
                        + Math.sin(TWO_PI * 4680.0 * clickT) * 0.35) * clickEnv * 0.68;
            }

            out[i] = (ring + hiss + click) * 1.15;
        }
        return out;
    }

    private static double expSweep(double startHz, double endHz, double t01) {
        double clamped = t01 < 0.0 ? 0.0 : (t01 > 1.0 ? 1.0 : t01);
        return startHz * Math.pow(endHz / startHz, clamped);
    }

    private static double attackDecayEnv(double t, double attackSec, double decayTauSec) {
        if (t <= 0.0) {
            return 0.0;
        }
        double attack = t < attackSec ? (t / attackSec) : 1.0;
        return attack * Math.exp(-t / decayTauSec);
    }

    private static void applySoftLimiter(double[] samples) {
        for (int i = 0; i < samples.length; i++) {
            double v = samples[i];
            if (!Double.isFinite(v)) {
                samples[i] = 0.0;
            } else {
                samples[i] = Math.tanh(v);
            }
        }
    }

    private static byte[] encodePcm16MonoWav(double[] samples) {
        int dataBytes = samples.length * 2;
        int riffChunkSize = 36 + dataBytes;
        ByteBuffer buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN);

        // RIFF header
        buf.put((byte) 'R').put((byte) 'I').put((byte) 'F').put((byte) 'F');
        buf.putInt(riffChunkSize);
        buf.put((byte) 'W').put((byte) 'A').put((byte) 'V').put((byte) 'E');

        // fmt chunk
        buf.put((byte) 'f').put((byte) 'm').put((byte) 't').put((byte) ' ');
        buf.putInt(16);
        buf.putShort((short) 1); // PCM
        buf.putShort((short) 1); // Mono
        buf.putInt(SAMPLE_RATE);
        buf.putInt(SAMPLE_RATE * 2); // ByteRate
        buf.putShort((short) 2); // BlockAlign
        buf.putShort((short) 16); // BitsPerSample

        // data chunk
        buf.put((byte) 'd').put((byte) 'a').put((byte) 't').put((byte) 'a');
        buf.putInt(dataBytes);
        for (double s : samples) {
            double clamped = s < -1.0 ? -1.0 : (s > 1.0 ? 1.0 : s);
            short pcm = (short) Math.round(clamped * 32767.0);
            buf.putShort(pcm);
        }
        return buf.array();
    }

    /** 2 极点状态变量滤波器（Chamberlin SVF，支持带通扫频且稳定防爆音）。 */
    private static final class SvfFilter {
        private double low = 0.0;
        private double band = 0.0;

        double processBandpass(double input, double cutoffHz, double q) {
            double safeCutoff = Math.max(40.0, Math.min(SAMPLE_RATE * 0.22, cutoffHz));
            double f = 2.0 * Math.sin(Math.PI * safeCutoff / SAMPLE_RATE);
            double damp = 1.0 / Math.max(0.5, q);
            double high = input - low - damp * band;
            band += f * high;
            low += f * band;
            return band;
        }
    }
}
