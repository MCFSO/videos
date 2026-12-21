package org.mcfso.videos.client.gui;

/**
 * Material Design 3 baseline dark color roles + shape/type tokens.
 *
 * <p>取自 Material 3 baseline dark scheme（紫色系，surface 为深灰）。UI 只用这里的语义色名，
 * 不在各处写死随机颜色。</p>
 */
public final class M3 {
    private M3() {
    }

    /// -------- Color roles (baseline dark) --------
    public static final int PRIMARY = 0xFFD0BCFF;
    public static final int ON_PRIMARY = 0xFF381E72;
    public static final int PRIMARY_CONTAINER = 0xFF4F378B;
    public static final int ON_PRIMARY_CONTAINER = 0xFFEADDFF;
    public static final int SECONDARY = 0xFFCCC2DC;
    public static final int ON_SECONDARY = 0xFF332D41;
    public static final int SECONDARY_CONTAINER = 0xFF4A4458;
    public static final int ON_SECONDARY_CONTAINER = 0xFFE8DEF8;
    public static final int TERTIARY = 0xFFEFB8C8;
    public static final int ON_TERTIARY = 0xFF492532;
    public static final int TERTIARY_CONTAINER = 0xFF633B48;
    public static final int ON_TERTIARY_CONTAINER = 0xFFFFD8E4;
    public static final int ERROR = 0xFFF2B8B5;
    public static final int ON_ERROR = 0xFF601410;
    public static final int ERROR_CONTAINER = 0xFF8C1D18;
    public static final int ON_ERROR_CONTAINER = 0xFFF9DEDC;

    public static final int SURFACE = 0xFF141218;
    public static final int SURFACE_DIM = 0xFF141218;
    public static final int SURFACE_BRIGHT = 0xFF3B383E;
    public static final int ON_SURFACE = 0xFFE6E0E9;
    public static final int SURFACE_VARIANT = 0xFF49454F;
    public static final int ON_SURFACE_VARIANT = 0xFFCAC4D0;
    public static final int OUTLINE = 0xFF938F99;
    public static final int OUTLINE_VARIANT = 0xFF49454F;
    public static final int SURFACE_CONTAINER_LOWEST = 0xFF0F0D13;
    public static final int SURFACE_CONTAINER_LOW = 0xFF1D1B20;
    public static final int SURFACE_CONTAINER = 0xFF211F26;
    public static final int SURFACE_CONTAINER_HIGH = 0xFF2B2930;
    public static final int SURFACE_CONTAINER_HIGHEST = 0xFF36343B;
    public static final int INVERSE_SURFACE = 0xFFE6E0E9;
    public static final int INVERSE_ON_SURFACE = 0xFF313033;
    public static final int INVERSE_PRIMARY = 0xFF6750A4;

    /// -------- Shape scale (dp → GUI logical px) --------
    public static final int SHAPE_EXTRA_SMALL = 4;
    public static final int SHAPE_SMALL = 8;
    public static final int SHAPE_MEDIUM = 12;
    public static final int SHAPE_LARGE = 16;
    public static final int SHAPE_EXTRA_LARGE = 28;

    /// -------- State layer opacities --------
    public static final float STATE_HOVER = 0.08f;
    public static final float STATE_FOCUS = 0.10f;
    public static final float STATE_PRESSED = 0.12f;
    public static final float STATE_DRAGGED = 0.16f;
    public static final float DISABLED_CONTENT = 0.38f;
    public static final float DISABLED_CONTAINER = 0.12f;

    /** 把颜色按透明度缩放（0~1） */
    public static int alpha(int color, float a) {
        float clamped = Math.max(0f, Math.min(1f, a));
        int alpha = (int) Math.round(((color >>> 24) & 0xFF) * clamped);
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    /** 把颜色 out 叠到 base 上（模拟 state layer） */
    public static int layer(int base, int overlay, float alpha) {
        return blend(base, alpha(overlay, alpha));
    }

    public static int blend(int base, int overlay) {
        int a = (overlay >>> 24) & 0xFF;
        int ia = 255 - a;
        int r = (((overlay >> 16) & 0xFF) * a + ((base >> 16) & 0xFF) * ia) / 255;
        int g = (((overlay >> 8) & 0xFF) * a + ((base >> 8) & 0xFF) * ia) / 255;
        int b = (((overlay) & 0xFF) * a + ((base) & 0xFF) * ia) / 255;
        int outA = Math.min(255, a + ((base >>> 24) & 0xFF) * ia / 255);
        return (outA << 24) | (r << 16) | (g << 8) | b;
    }
}
