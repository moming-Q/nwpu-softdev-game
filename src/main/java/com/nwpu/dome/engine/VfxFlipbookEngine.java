package com.nwpu.dome.engine;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.BlendMode;
import javafx.scene.image.Image;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 纯 {@link BlendMode#SRC_OVER} 真实透明 RGBA 横排序列帧 VFX 播放器（对象池化，彻底规避 Windows D3D/Prism
 * {@code Canvas} 下 {@code ADD/SCREEN} 离屏黑方块瑕疵）。
 *
 * <p>自动热插拔 {@code src/main/resources/assets/vfx/} 下的 9 类横排序列帧贴图，
 * 按 {@code frameCount = max(1, round(width / height))} 自动切帧（若未来接入纯黑底无透明通道序列帧，
 * 由 {@link AssetManager#convertOpaqueBlackBgToTransparent(Image)} 在加载期一次性转为透明 RGBA）；
 * 缺图时 {@link #spawn} 安全返回 {@code false}，供调用方回退至 {@link AssetManager} 预烘焙软光笔触纹理。</p>
 */
public final class VfxFlipbookEngine {

    public static final String VFX_HEAT_PILLAR = "vfx/vfx_heat_pillar.png";
    public static final String VFX_SPORE_BURST = "vfx/vfx_spore_burst.png";
    public static final String VFX_SONIC_BLAST = "vfx/vfx_sonic_blast.png";
    public static final String VFX_GALE_SLASH = "vfx/vfx_gale_slash.png";
    public static final String VFX_ARC_WAVE = "vfx/vfx_arc_wave.png";
    public static final String VFX_HIT_IMPACT = "vfx/vfx_hit_impact.png";
    public static final String VFX_BREAK_IMPACT = "vfx/vfx_break_impact.png";
    public static final String VFX_PROJ_FIRE = "vfx/vfx_proj_fire.png";
    public static final String VFX_PROJ_ACID = "vfx/vfx_proj_acid.png";
    public static final String VFX_ENEMY_SHIELD_LOOP = "vfx/vfx_enemy_shield_loop.png";
    public static final String VFX_CHARGE_TELEGRAPH = "vfx/vfx_charge_telegraph.png";
    public static final String VFX_PARRY_FLASH = "vfx/vfx_parry_flash.png";
    public static final String VFX_BEACON_SHIELD_LOOP = "vfx/vfx_beacon_shield_loop.png";
    public static final String VFX_WIND_VORTEX = "vfx/vfx_wind_vortex.png";
    public static final String VFX_BLADE_ENCHANT_LOOP = "vfx/vfx_blade_enchant_loop.png";
    public static final String VFX_ULT_PURIFY = "vfx/vfx_ult_purify.png";
    public static final String VFX_ULT_BEACON = "vfx/vfx_ult_beacon.png";
    public static final String VFX_ULT_MOSS = "vfx/vfx_ult_moss.png";
    public static final String VFX_ULT_PURIFY_SHEET = "vfx/vfx_ult_purify_sheet.png";
    public static final String VFX_ULT_BEACON_SHEET = "vfx/vfx_ult_beacon_sheet.png";
    public static final String VFX_ULT_MOSS_SHEET = "vfx/vfx_ult_moss_sheet.png";
    public static final String VFX_SLASH_COMBO1 = "vfx/vfx_slash_combo1.png";
    public static final String VFX_SLASH_COMBO2 = "vfx/vfx_slash_combo2.png";
    public static final String VFX_SLASH_COMBO3 = "vfx/vfx_slash_combo3.png";
    public static final String VFX_ENEMY_DEATH_DISSOLVE = "vfx/vfx_enemy_death_dissolve.png";
    public static final String VFX_CARD_LAND_PULSE_SHEET = "vfx/vfx_card_land_pulse_sheet.png";
    public static final String VFX_BOSS_CHARGE_LOOP = "vfx/vfx_boss_charge_loop.png";
    public static final String VFX_BOSS_ULT_BEAM = "vfx/vfx_boss_ult_beam.png";
    public static final String VFX_BOSS_SAND_WAVE = "vfx/vfx_boss_sand_wave.png";
    public static final String VFX_BEACON_CRYSTAL_SHATTER = "vfx/vfx_beacon_crystal_shatter.png";

    private static final double MAX_DT_STEP = 0.10;

    private final AssetManager assetManager;
    private final ObjectPool<FlipbookInstance> pool = new ObjectPool<>(
            FlipbookInstance::new, FlipbookInstance::reset, 24, 128
    );
    private final List<FlipbookInstance> active = new ArrayList<>(32);

    public VfxFlipbookEngine(AssetManager assetManager) {
        this.assetManager = assetManager;
    }

    /**
     * 若资源包内存在对应横排黑底序列帧，则借出对象池实例播放并返回 {@code true}；否则返回 {@code false}。
     */
    public boolean spawn(String assetKey,
                         double x,
                         double y,
                         double size,
                         double fps,
                         double rotationDeg,
                         BlendMode blendMode) {
        return spawn(assetKey, x, y, size, fps, rotationDeg, 1.0, 0.0, 0.0);
    }

    /**
     * 支持克制最大透明度与线性飘移速度的序列帧播放（如小怪阵亡灰烟 alpha=0.74、向右飘散）。
     */
    public boolean spawn(String assetKey,
                         double x,
                         double y,
                         double size,
                         double fps,
                         double rotationDeg,
                         double maxAlpha,
                         double driftVx,
                         double driftVy) {
        if (assetManager == null || assetKey == null || assetKey.isBlank()) {
            return false;
        }
        Optional<Image[]> framesOpt = assetManager.getAutoFlipbookFrames(assetKey);
        if (framesOpt.isEmpty() || framesOpt.get().length == 0) {
            return false;
        }
        Image[] frames = framesOpt.get();
        FlipbookInstance inst = pool.acquire();
        inst.frames = frames;
        inst.x = x;
        inst.y = y;
        inst.size = Math.max(16.0, size);
        inst.fps = Math.max(1.0, fps);
        inst.rotationDeg = rotationDeg;
        // 强制纯 SRC_OVER 渲染（规避 JavaFX Windows D3D Canvas 非 SRC_OVER 混合黑/白方块底层缺陷）
        inst.blendMode = BlendMode.SRC_OVER;
        inst.maxAlpha = Math.max(0.0, Math.min(1.0, maxAlpha));
        inst.driftVx = driftVx;
        inst.driftVy = driftVy;
        inst.age = 0.0;
        inst.singleFrameBurst = (frames.length == 1);
        inst.duration = inst.singleFrameBurst
                ? Math.max(0.32, Math.min(0.55, 7.0 / inst.fps))
                : (frames.length / inst.fps);
        active.add(inst);
        return true;
    }

    public boolean hasAsset(String assetKey) {
        return assetManager != null
                && assetKey != null
                && assetManager.getAutoFlipbookFrames(assetKey).isPresent();
    }

    public void update(double dt) {
        if (dt <= 0.0 || active.isEmpty()) {
            return;
        }
        double step = Math.min(dt, MAX_DT_STEP);
        for (int i = active.size() - 1; i >= 0; i--) {
            FlipbookInstance inst = active.get(i);
            inst.age += step;
            inst.x += inst.driftVx * step;
            inst.y += inst.driftVy * step;
            if (inst.age >= inst.duration) {
                swapRemove(i);
            }
        }
    }

    public void render(GraphicsContext g) {
        if (g == null || active.isEmpty()) {
            return;
        }
        for (int i = 0; i < active.size(); i++) {
            FlipbookInstance inst = active.get(i);
            if (inst.frames == null || inst.frames.length == 0) {
                continue;
            }
            int idx = Math.min(inst.frames.length - 1, Math.max(0, (int) (inst.age * inst.fps)));
            double progress = inst.duration > 1e-6 ? Math.min(1.0, Math.max(0.0, inst.age / inst.duration)) : 1.0;
            double fade;
            double scale = 1.0;
            double rotDeg = inst.rotationDeg;
            if (inst.singleFrameBurst) {
                double easeOut = 1.0 - Math.pow(1.0 - progress, 3.0);
                scale = 0.56 + 0.62 * easeOut;
                fade = progress < 0.14 ? (0.45 + 0.55 * (progress / 0.14)) : Math.max(0.0, 1.0 - (progress - 0.14) / 0.86);
                rotDeg += progress * 16.0;
            } else {
                fade = (inst.age > inst.duration * 0.78)
                        ? Math.max(0.0, (inst.duration - inst.age) / (inst.duration * 0.22))
                        : 1.0;
            }

            g.save();
            g.translate(inst.x, inst.y);
            if (Math.abs(rotDeg) > 0.01) {
                g.rotate(rotDeg);
            }
            if (Math.abs(scale - 1.0) > 0.001) {
                g.scale(scale, scale);
            }
            g.setGlobalAlpha(fade * inst.maxAlpha);
            g.setGlobalBlendMode(BlendMode.SRC_OVER);
            double half = inst.size * 0.5;
            g.drawImage(inst.frames[idx], -half, -half, inst.size, inst.size);
            g.restore();
        }
    }

    public void clear() {
        for (int i = active.size() - 1; i >= 0; i--) {
            pool.release(active.remove(i));
        }
    }

    public int getActiveCount() {
        return active.size();
    }

    public long getPoolReusedCount() {
        return pool.getReusedCount();
    }

    private void swapRemove(int index) {
        int last = active.size() - 1;
        FlipbookInstance removed = active.get(index);
        if (index != last) {
            active.set(index, active.get(last));
        }
        active.remove(last);
        pool.release(removed);
    }

    private static final class FlipbookInstance {
        Image[] frames;
        double x;
        double y;
        double size = 96.0;
        double fps = 18.0;
        double rotationDeg;
        BlendMode blendMode = BlendMode.SRC_OVER;
        double maxAlpha = 1.0;
        double driftVx;
        double driftVy;
        double age;
        double duration = 0.5;
        boolean singleFrameBurst;

        void reset() {
            frames = null;
            x = 0.0;
            y = 0.0;
            size = 96.0;
            fps = 18.0;
            rotationDeg = 0.0;
            blendMode = BlendMode.SRC_OVER;
            maxAlpha = 1.0;
            driftVx = 0.0;
            driftVy = 0.0;
            age = 0.0;
            duration = 0.5;
            singleFrameBurst = false;
        }
    }
}
