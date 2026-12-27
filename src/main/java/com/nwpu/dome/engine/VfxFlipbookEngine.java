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
        inst.age = 0.0;
        inst.duration = frames.length / inst.fps;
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
            double fade = (inst.age > inst.duration * 0.78)
                    ? Math.max(0.0, (inst.duration - inst.age) / (inst.duration * 0.22))
                    : 1.0;

            g.save();
            g.translate(inst.x, inst.y);
            if (Math.abs(inst.rotationDeg) > 0.01) {
                g.rotate(inst.rotationDeg);
            }
            g.setGlobalAlpha(fade);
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
        double age;
        double duration = 0.5;

        void reset() {
            frames = null;
            x = 0.0;
            y = 0.0;
            size = 96.0;
            fps = 18.0;
            rotationDeg = 0.0;
            blendMode = BlendMode.SRC_OVER;
            age = 0.0;
            duration = 0.5;
        }
    }
}
