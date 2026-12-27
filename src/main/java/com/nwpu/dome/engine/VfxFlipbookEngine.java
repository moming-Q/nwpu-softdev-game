package com.nwpu.dome.engine;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.BlendMode;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 硬件混合（{@link BlendMode#ADD} / {@link BlendMode#SCREEN}）黑底横排序列帧 VFX 播放器（对象池化）。
 *
 * <p>自动热插拔 {@code src/main/resources/assets/vfx/} 下的 9 类横排序列帧贴图，
 * 按 {@code frameCount = max(1, round(width / height))} 自动切帧；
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
        inst.blendMode = (blendMode != null) ? blendMode : BlendMode.ADD;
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

    /**
     * 规避 JavaFX 21 Prism D3D {@code NGCanvas} 已知管线状态缺陷：
     * 当此前在 {@code globalAlpha < 1.0} 下执行过矢量 {@code fill* / stroke*} 后，直接切入
     * {@link BlendMode#ADD} / {@link BlendMode#SCREEN} 绘制贴图会在贴图外接矩形留下半透明白框。
     * 在硬件混合绘制前以 {@link Color#TRANSPARENT} 执行一次 1×1 {@code SRC_OVER} 空写即可彻底清空残留状态。
     */
    public static void flushCanvasBlendState(GraphicsContext g) {
        if (g == null) {
            return;
        }
        g.save();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        g.setGlobalAlpha(1.0);
        g.setFill(Color.TRANSPARENT);
        g.fillRect(0.0, 0.0, 1.0, 1.0);
        g.restore();
    }

    public void render(GraphicsContext g) {
        if (g == null || active.isEmpty()) {
            return;
        }
        flushCanvasBlendState(g);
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
            g.setGlobalBlendMode(inst.blendMode);
            double half = inst.size * 0.5;
            g.drawImage(inst.frames[idx], -half, -half, inst.size, inst.size);
            g.setGlobalBlendMode(BlendMode.SRC_OVER);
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
        BlendMode blendMode = BlendMode.ADD;
        double age;
        double duration = 0.5;

        void reset() {
            frames = null;
            x = 0.0;
            y = 0.0;
            size = 96.0;
            fps = 18.0;
            rotationDeg = 0.0;
            blendMode = BlendMode.ADD;
            age = 0.0;
            duration = 0.5;
        }
    }
}
