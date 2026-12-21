package org.mcfso.videos.client.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * 直接画在 {@link GuiGraphicsExtractor} 上的 Material 3 小零件：
 * 圆角 surface、outlined/filled 控件、slider track、state layer、图标与排版。
 *
 * <p>Minecraft 只有矩形 fill 和贴图，所以圆角是按行切出来的；所有坐标是 GUI 逻辑像素，
 * 上层会统一套一个缩放 pose。</p>
 */
public final class UiDraw {
    private UiDraw() {
    }

    /* ------------------------------ surfaces ------------------------------ */

    /** 每一行相对矩形左边缘的缩进（圆角切成行） */
    public static int rowInset(int row, int height, int radius) {
        int r = Math.max(0, Math.min(radius, Math.min(height / 2, 1 << 20)));
        if (r <= 0) {
            return 0;
        }
        int d;
        if (row < r) {
            d = row;
        } else if (row >= height - r) {
            d = height - 1 - row;
        } else {
            return 0;
        }
        double dy = r - (d + 0.5);
        double half = Math.sqrt(Math.max(0.0, (double) r * r - dy * dy));
        return (int) Math.round(r - half);
    }

    /** M3 shape：圆角矩形（逐行 fill） */
    public static void roundRect(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int color) {
        if (w <= 0 || h <= 0) {
            return;
        }
        int r = Math.max(0, Math.min(radius, Math.min(w / 2, h / 2)));
        if (r <= 0) {
            g.fill(x, y, x + w, y + h, color);
            return;
        }
        for (int row = 0; row < h; row++) {
            int inset = rowInset(row, h, r);
            if (inset * 2 >= w) {
                continue;
            }
            g.fill(x + inset, y + row, x + w - inset, y + row + 1, color);
        }
    }

    /** 圆角描边（outlined button / chip / card） */
    public static void roundOutline(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius,
                                    int thickness, int color) {
        if (w <= 0 || h <= 0) {
            return;
        }
        int t = Math.max(1, Math.min(thickness, Math.min(w, h) / 2));
        int outer = Math.max(0, Math.min(radius, Math.min(w / 2, h / 2)));
        int innerW = w - 2 * t;
        int innerH = h - 2 * t;
        int inner = innerW > 0 && innerH > 0
                ? Math.max(0, Math.min(outer - t, Math.min(innerW / 2, innerH / 2))) : 0;
        for (int row = 0; row < h; row++) {
            int oi = rowInset(row, h, outer);
            boolean inInnerRows = row >= t && row < h - t;
            if (!inInnerRows) {
                if (2 * oi < w) {
                    g.fill(x + oi, y + row, x + w - oi, y + row + 1, color);
                }
                continue;
            }
            int ii = t + rowInset(row - t, innerH, inner);
            if (ii * 2 < w) {
                if (ii > oi) {
                    g.fill(x + oi, y + row, x + ii, y + row + 1, color);
                    g.fill(x + w - ii, y + row, x + w - oi, y + row + 1, color);
                } else {
                    g.fill(x + oi, y + row, x + w - oi, y + row + 1, color);
                }
            }
        }
    }

    public static void circle(GuiGraphicsExtractor g, int cx, int cy, int radius, int color) {
        roundRect(g, cx - radius, cy - radius, radius * 2, radius * 2, radius, color);
    }

    /** 用四层低透明度圆角矩形叠出柔和的 elevation shadow（M3 tonal elevation 的简化） */
    public static void shadow(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius) {
        roundRect(g, x - 7, y - 5, w + 14, h + 14, radius + 7, 0x18000000);
        roundRect(g, x - 4, y - 2, w + 8, h + 8, radius + 4, 0x26000000);
        roundRect(g, x - 2, y + 1, w + 4, h + 4, radius + 2, 0x3A000000);
    }

    /** 画完视频/图片后，把它四个角削圆：在角上覆回底色（M3 的圆角裁切） */
    public static void maskCorners(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int background) {
        int r = Math.max(0, Math.min(radius, Math.min(w / 2, h / 2)));
        if (r <= 0) {
            return;
        }
        for (int row = 0; row < r; row++) {
            int inset = rowInset(row, h, r);
            if (inset <= 0) {
                continue;
            }
            g.fill(x, y + row, x + inset, y + row + 1, background);
            g.fill(x + w - inset, y + row, x + w, y + row + 1, background);
            g.fill(x, y + h - 1 - row, x + inset, y + h - row, background);
            g.fill(x + w - inset, y + h - 1 - row, x + w, y + h - row, background);
        }
    }

    /* ------------------------------ typography ------------------------------ */

    /** M3 type role 的近似：按倍数缩放 Minecraft 字体，不加投影 */
    public static void text(GuiGraphicsExtractor g, Font font, String text, float x, float y, int color, float scale) {
        if (text == null || text.isEmpty()) {
            return;
        }
        if (Math.abs(scale - 1f) < 0.001f) {
            g.text(font, text, Math.round(x), Math.round(y), color, false);
            return;
        }
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        g.text(font, text, 0, 0, color, false);
        g.pose().popMatrix();
    }

    /** 带轻微投影的标题文字（Material 不用重投影，这里只留一点点可读性） */
    public static void textWithSoftShadow(GuiGraphicsExtractor g, Font font, String text, float x, float y,
                                         int color, float scale) {
        text(g, font, text, x, y + 1.2f, M3.alpha(0xFF000000, 0.4f), scale);
        text(g, font, text, x, y, color, scale);
    }

    public static int textWidth(Font font, String text, float scale) {
        return Math.round(font.width(text) * scale);
    }

    /** 按逻辑宽度截断，超出加省略号 */
    public static String fit(Font font, String text, float maxWidth, float scale) {
        if (text == null) {
            return "";
        }
        int max = (int) Math.floor(maxWidth / scale);
        if (font.width(text) <= max) {
            return text;
        }
        String dots = "…";
        int dotsWidth = font.width(dots);
        if (max <= dotsWidth) {
            return font.plainSubstrByWidth(text, Math.max(0, max));
        }
        return font.plainSubstrByWidth(text, max - dotsWidth) + dots;
    }

    /* ------------------------------ icons ------------------------------ */

    public static void line(GuiGraphicsExtractor g, float x1, float y1, float x2, float y2, float thickness, int color) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 0.01f) {
            return;
        }
        float angle = (float) Math.atan2(dy, dx);
        g.pose().pushMatrix();
        g.pose().translate((x1 + x2) / 2f, (y1 + y2) / 2f);
        g.pose().rotate(angle);
        int l = Math.max(1, Math.round(len));
        int t = Math.max(1, Math.round(thickness));
        roundRect(g, -l / 2, -t / 2, l, t, t / 2, color);
        g.pose().popMatrix();
    }

    public static void playIcon(GuiGraphicsExtractor g, int cx, int cy, int size, int color) {
        // 圆角一点的播放三角：逐行画
        int h = size;
        int maxW = Math.round(size * 0.82f);
        int top = cy - h / 2;
        for (int row = 0; row < h; row++) {
            float t = (row + 0.5f) / h;
            float dist = Math.abs(t - 0.5f) * 2f;          // 0 center, 1 at top/bottom
            float profile = 1f - (float) Math.pow(dist, 1.7); // 圆润的三角轮廓
            int w = Math.max(0, Math.round(maxW * profile));
            if (w > 0) {
                g.fill(cx - maxW / 2 + 1, top + row, cx - maxW / 2 + 1 + w, top + row + 1, color);
            }
        }
    }

    public static void pauseIcon(GuiGraphicsExtractor g, int cx, int cy, int size, int color) {
        int barW = Math.max(3, Math.round(size * 0.22f));
        int gap = Math.max(2, Math.round(size * 0.16f));
        int h = size;
        int left = cx - (barW * 2 + gap) / 2;
        roundRect(g, left, cy - h / 2, barW, h, Math.max(1, barW / 2), color);
        roundRect(g, left + barW + gap, cy - h / 2, barW, h, Math.max(1, barW / 2), color);
    }

    /** 竖线 + 两个三角（上一曲 / 下一曲的样式），用于 ±10s */
    public static void skipIcon(GuiGraphicsExtractor g, int cx, int cy, int size, boolean forward, int color) {
        int h = size;
        int triW = Math.round(size * 0.42f);
        int barW = Math.max(2, Math.round(size * 0.16f));
        int half = h / 2;
        if (forward) {
            // 两个向右的三角 + 右边竖线
            int x = cx - triW - 1;
            drawTriRight(g, x, cy, triW, h, color);
            drawTriRight(g, x + triW, cy, triW, h, color);
            roundRect(g, cx + triW - 1, cy - half, barW, h, barW / 2, color);
        } else {
            int x = cx + triW + 1;
            drawTriLeft(g, x, cy, triW, h, color);
            drawTriLeft(g, x - triW, cy, triW, h, color);
            roundRect(g, cx - triW - barW + 2, cy - half, barW, h, barW / 2, color);
        }
    }

    private static void drawTriRight(GuiGraphicsExtractor g, int x, int cy, int w, int h, int color) {
        int top = cy - h / 2;
        for (int row = 0; row < h; row++) {
            float t = Math.abs((row + 0.5f) / h - 0.5f) * 2f;
            int len = Math.max(0, Math.round(w * (1f - t)));
            if (len > 0) {
                g.fill(x, top + row, x + len, top + row + 1, color);
            }
        }
    }

    private static void drawTriLeft(GuiGraphicsExtractor g, int x, int cy, int w, int h, int color) {
        int top = cy - h / 2;
        for (int row = 0; row < h; row++) {
            float t = Math.abs((row + 0.5f) / h - 0.5f) * 2f;
            int len = Math.max(0, Math.round(w * (1f - t)));
            if (len > 0) {
                g.fill(x - len, top + row, x, top + row + 1, color);
            }
        }
    }

    public static void closeIcon(GuiGraphicsExtractor g, int cx, int cy, int size, int color) {
        int h = size / 2;
        float th = Math.max(1.6f, size * 0.16f);
        line(g, cx - h, cy - h, cx + h, cy + h, th, color);
        line(g, cx + h, cy - h, cx - h, cy + h, th, color);
    }

    public static void chevronIcon(GuiGraphicsExtractor g, int cx, int cy, int size, boolean left, int color) {
        int h = size / 2;
        float th = Math.max(1.6f, size * 0.17f);
        int dir = left ? -1 : 1;
        line(g, cx - dir * h / 2, cy - h, cx + dir * h / 2, cy, th, color);
        line(g, cx + dir * h / 2, cy, cx - dir * h / 2, cy + h, th, color);
    }

    public static void checkIcon(GuiGraphicsExtractor g, int cx, int cy, int size, int color) {
        float th = Math.max(1.6f, size * 0.16f);
        line(g, cx - size * 0.42f, cy, cx - size * 0.1f, cy + size * 0.3f, th, color);
        line(g, cx - size * 0.1f, cy + size * 0.3f, cx + size * 0.45f, cy - size * 0.3f, th, color);
    }

    /** 12 个渐隐圆点组成的 loading spinner */
    public static void spinner(GuiGraphicsExtractor g, int cx, int cy, int radius, float timeSeconds, int color) {
        int n = 12;
        for (int i = 0; i < n; i++) {
            double angle = timeSeconds * Math.PI * 2.0 * 0.9 + i * Math.PI * 2.0 / n;
            int px = cx + (int) Math.round(Math.cos(angle) * radius);
            int py = cy + (int) Math.round(Math.sin(angle) * radius);
            float brightness = 0.15f + 0.85f * (i / (float) (n - 1));
            circle(g, px, py, 2, M3.alpha(color, brightness));
        }
    }

    /** 喇叭图标（4 圈波纹省略，简化成梯形 + 两条弧线） */
    public static void volumeIcon(GuiGraphicsExtractor g, int cx, int cy, int size, int color) {
        // 小方 + 喇叭口
        int half = size / 2;
        g.fill(cx - half, cy - 2, cx - half + 3, cy + 2, color);
        for (int row = 0; row < size; row++) {
            float t = Math.abs((row + 0.5f) / size - 0.5f) * 2f;
            int len = Math.max(1, Math.round(size * 0.45f * (1f - t)));
            g.fill(cx - half + 3, cy - half + row, cx - half + 3 + len, cy - half + row + 1, color);
        }
        // 两条声波：用短弧线近似
        line(g, cx + 1, cy - size * 0.25f, cx + size * 0.28f, cy - size * 0.05f, 1.4f, color);
        line(g, cx + size * 0.28f, cy - size * 0.05f, cx + size * 0.28f, cy + size * 0.05f, 1.4f, color);
        line(g, cx + size * 0.28f, cy + size * 0.05f, cx + 1, cy + size * 0.25f, 1.4f, color);
    }
}
