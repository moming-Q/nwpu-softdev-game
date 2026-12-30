package com.nwpu.dome.system;

import javafx.scene.Cursor;
import javafx.scene.ImageCursor;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 自定义青色战术准星鼠标指针工厂。
 *
 * <p>优先加载 {@code /assets/ui/cursor.png} 或本地 {@code assets/ui/cursor.png}；
 * 若资源不存在，则通过 {@link WritableImage} 与 {@link PixelWriter} 实时绘制
 * 高对比度 32×32 青色菱形战术准星（带 #0a141a 深色外描边），
 * 在无头测试环境或工具包异常时安全降级为系统十字/默认光标。</p>
 */
public final class TacticalCursorFactory {

    public static final int RETICLE_SIZE = 32;
    public static final int HOTSPOT_X = 15;
    public static final int HOTSPOT_Y = 15;

    private static final Logger LOGGER = Logger.getLogger(TacticalCursorFactory.class.getName());
    private static final String CLASSPATH_CURSOR = "/assets/ui/cursor.png";
    private static final String LOCAL_CURSOR = "assets/ui/cursor.png";

    private static final Color CYAN_CORE = Color.web("#5eead4");
    private static final Color CYAN_EDGE = Color.web("#99f6e4");
    private static final Color DARK_OUTLINE = Color.web("#0a141a");

    private static volatile Cursor cachedCursor;

    private TacticalCursorFactory() {
    }

    /**
     * 获取缓存的自定义战术准星 Cursor。无头环境或异常时安全降级，绝不抛出未捕获异常。
     */
    public static Cursor createTacticalCursor() {
        Cursor existing = cachedCursor;
        if (existing != null) {
            return existing;
        }
        synchronized (TacticalCursorFactory.class) {
            if (cachedCursor != null) {
                return cachedCursor;
            }
            try {
                Image image = loadCustomCursorImage();
                if (image == null) {
                    image = createReticleImage();
                }
                Cursor built = new ImageCursor(image, HOTSPOT_X, HOTSPOT_Y);
                cachedCursor = built;
                return built;
            } catch (Throwable ex) {
                LOGGER.log(Level.FINE, "初始化自定义战术准星失败，安全降级为系统十字光标", ex);
                try {
                    cachedCursor = Cursor.CROSSHAIR;
                    return Cursor.CROSSHAIR;
                } catch (Throwable fallbackEx) {
                    LOGGER.log(Level.FINE, "获取系统十字光标失败，安全降级为默认光标", fallbackEx);
                    return Cursor.DEFAULT;
                }
            }
        }
    }

    /**
     * 将自定义战术准星绑定到指定 Scene。
     */
    public static void applyToScene(Scene scene) {
        if (scene == null) {
            return;
        }
        try {
            Cursor cursor = createTacticalCursor();
            if (cursor != null) {
                scene.setCursor(cursor);
            }
        } catch (Throwable ex) {
            LOGGER.log(Level.FINE, "向 Scene 绑定战术准星时跳过异常", ex);
        }
    }

    /**
     * 使用 WritableImage + PixelWriter 纯像素绘制 32×32 高对比度青色菱形战术准星。
     * 不依赖 JavaFX Toolkit 窗口初始化，可直接在单元测试中验证尺寸与像素分布。
     */
    public static Image createReticleImage() {
        WritableImage img = new WritableImage(RETICLE_SIZE, RETICLE_SIZE);
        PixelWriter pw = img.getPixelWriter();
        boolean[][] cyanMask = new boolean[RETICLE_SIZE][RETICLE_SIZE];
        boolean[][] coreMask = new boolean[RETICLE_SIZE][RETICLE_SIZE];

        int cx = HOTSPOT_X;
        int cy = HOTSPOT_Y;

        // 1. 中心亮青实心核（十字小菱形）
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (Math.abs(dx) + Math.abs(dy) <= 1) {
                    mark(coreMask, cx + dx, cy + dy);
                    mark(cyanMask, cx + dx, cy + dy);
                }
            }
        }

        // 2. 四向对称缺口菱形外框（曼哈顿距离 9，正上下左右留出缺口）
        int radius = 9;
        for (int y = 0; y < RETICLE_SIZE; y++) {
            for (int x = 0; x < RETICLE_SIZE; x++) {
                int dx = Math.abs(x - cx);
                int dy = Math.abs(y - cy);
                if (dx + dy == radius && dx >= 2 && dy >= 2) {
                    mark(cyanMask, x, y);
                }
            }
        }

        // 3. 正交四向微准星短刻度（避开中心核，与菱形缺口对齐）
        for (int d = 5; d <= 12; d++) {
            if (d == 8 || d == 9) {
                continue;
            }
            mark(cyanMask, cx + d, cy);
            mark(cyanMask, cx - d, cy);
            mark(cyanMask, cx, cy + d);
            mark(cyanMask, cx, cy - d);
        }

        // 4. 四角短战术括号刻度
        for (int sx : new int[]{-1, 1}) {
            for (int sy : new int[]{-1, 1}) {
                int bx = cx + sx * 12;
                int by = cy + sy * 12;
                mark(cyanMask, bx, by);
                mark(cyanMask, bx - sx, by);
                mark(cyanMask, bx - sx * 2, by);
                mark(cyanMask, bx, by - sy);
                mark(cyanMask, bx, by - sy * 2);
            }
        }

        // 5. 先绘制 1px 深色 #0a141a 外描边，保证暗底/亮底均锐利清晰
        for (int y = 0; y < RETICLE_SIZE; y++) {
            for (int x = 0; x < RETICLE_SIZE; x++) {
                if (!cyanMask[y][x] && hasNeighbor(cyanMask, x, y)) {
                    pw.setColor(x, y, DARK_OUTLINE);
                }
            }
        }

        // 6. 再填充高亮青色像素
        for (int y = 0; y < RETICLE_SIZE; y++) {
            for (int x = 0; x < RETICLE_SIZE; x++) {
                if (coreMask[y][x]) {
                    pw.setColor(x, y, CYAN_EDGE);
                } else if (cyanMask[y][x]) {
                    pw.setColor(x, y, CYAN_CORE);
                }
            }
        }

        return img;
    }

    private static void mark(boolean[][] mask, int x, int y) {
        if (x >= 0 && x < RETICLE_SIZE && y >= 0 && y < RETICLE_SIZE) {
            mask[y][x] = true;
        }
    }

    private static boolean hasNeighbor(boolean[][] mask, int x, int y) {
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dx == 0 && dy == 0) {
                    continue;
                }
                int nx = x + dx;
                int ny = y + dy;
                if (nx >= 0 && nx < RETICLE_SIZE && ny >= 0 && ny < RETICLE_SIZE && mask[ny][nx]) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Image loadCustomCursorImage() {
        try (InputStream stream = TacticalCursorFactory.class.getResourceAsStream(CLASSPATH_CURSOR)) {
            if (stream != null) {
                Image img = new Image(stream);
                if (!img.isError() && img.getWidth() > 0) {
                    return img;
                }
            }
        } catch (Exception ex) {
            LOGGER.log(Level.FINE, "加载类路径自定义准星图失败: " + CLASSPATH_CURSOR, ex);
        }
        try {
            Path path = Path.of(LOCAL_CURSOR);
            if (Files.isRegularFile(path)) {
                Image img = new Image(path.toUri().toString());
                if (!img.isError() && img.getWidth() > 0) {
                    return img;
                }
            }
        } catch (Exception ex) {
            LOGGER.log(Level.FINE, "加载本地自定义准星图失败: " + LOCAL_CURSOR, ex);
        }
        return null;
    }
}
