package com.nwpu.dome.engine;

import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 贴图资源缓存与预生成管理器。
 * 性能铁律：受击闪白帧在资源加载期一次性预生成并缓存，战斗渲染中严禁每帧调用 GraphicsContext.setEffect。
 * 若尚未放入正式 PNG 美术素材，返回 Optional.empty()，由渲染层回退到高对比度矢量占位剪影。
 */
public final class AssetManager {

    private static final String ASSET_PREFIX = "/assets/";

    private final Map<String, Image> imageCache = new HashMap<>();
    private final Map<String, Image> hitFlashCache = new HashMap<>();

    public Optional<Image> getImage(String assetKey) {
        if (imageCache.containsKey(assetKey)) {
            return Optional.ofNullable(imageCache.get(assetKey));
        }
        try (InputStream in = getClass().getResourceAsStream(ASSET_PREFIX + assetKey)) {
            if (in == null) {
                imageCache.put(assetKey, null);
                return Optional.empty();
            }
            Image img = new Image(in);
            imageCache.put(assetKey, img);
            return Optional.of(img);
        } catch (Exception e) {
            imageCache.put(assetKey, null);
            return Optional.empty();
        }
    }

    /**
     * 获取某贴图的预生成“受击纯白剪影帧”。
     */
    public Optional<Image> getHitFlashImage(String assetKey) {
        if (hitFlashCache.containsKey(assetKey)) {
            return Optional.ofNullable(hitFlashCache.get(assetKey));
        }
        Optional<Image> baseOpt = getImage(assetKey);
        if (baseOpt.isEmpty()) {
            return Optional.empty();
        }
        Image flash = buildWhiteSilhouette(baseOpt.get());
        hitFlashCache.put(assetKey, flash);
        return Optional.of(flash);
    }

    private static Image buildWhiteSilhouette(Image source) {
        int w = (int) source.getWidth();
        int h = (int) source.getHeight();
        WritableImage out = new WritableImage(w, h);
        PixelReader reader = source.getPixelReader();
        PixelWriter writer = out.getPixelWriter();
        if (reader == null) {
            return source;
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                Color c = reader.getColor(x, y);
                if (c.getOpacity() > 0.05) {
                    writer.setColor(x, y, Color.color(1.0, 1.0, 1.0, c.getOpacity()));
                } else {
                    writer.setColor(x, y, Color.TRANSPARENT);
                }
            }
        }
        return out;
    }

    public void clear() {
        imageCache.clear();
        hitFlashCache.clear();
    }
}
