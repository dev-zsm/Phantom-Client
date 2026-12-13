package com.phantom.gui;

import net.minecraft.client.gui.DrawContext;

/** Shared palette and pixel primitives for the compact ClickGUI. */
public final class GuiRenderer {
    public static final int ACCENT = color(0xFF, 0x86, 0x89, 0xB5);
    public static final int ACCENT_HOVER = color(0xFF, 0xA0, 0xA3, 0xCC);
    public static final int BG_HEADER = color(0xF5, 0x1A, 0x1B, 0x2E);
    public static final int BG_MODULE = color(0x90, 0x0A, 0x0B, 0x14);
    public static final int BG_MODULE_HOVER = color(0x50, 0xFF, 0xFF, 0xFF);
    public static final int BG_MODULE_ON = color(0xE0, 0x48, 0x4B, 0x75);
    public static final int BORDER = color(0xFF, 0x69, 0x6A, 0x8F);
    public static final int TEXT_HEADER = color(0xFF, 0xFF, 0xFF, 0xFF);
    public static final int TEXT_ACTIVE = color(0xFF, 0xFF, 0xFF, 0xFF);
    public static final int TEXT_NORMAL = color(0xFF, 0x88, 0x88, 0x88);

    private GuiRenderer() {}

    public static int color(int a, int r, int g, int b) {
        return (a & 0xFF) << 24 | (r & 0xFF) << 16 | (g & 0xFF) << 8 | (b & 0xFF);
    }

    public static int withAlpha(int argb, float alphaMultiplier) {
        int alpha = (argb >>> 24) & 0xFF;
        int adjusted = Math.round(alpha * Math.max(0.0f, Math.min(1.0f, alphaMultiplier)));
        return (argb & 0x00FFFFFF) | (adjusted << 24);
    }

    public static int lerpColor(int from, int to, float amount) {
        float t = Math.max(0.0f, Math.min(1.0f, amount));
        int af = from >>> 24 & 0xFF, rf = from >>> 16 & 0xFF, gf = from >>> 8 & 0xFF, bf = from & 0xFF;
        int at = to >>> 24 & 0xFF, rt = to >>> 16 & 0xFF, gt = to >>> 8 & 0xFF, bt = to & 0xFF;
        return color(Math.round(af + (at - af) * t), Math.round(rf + (rt - rf) * t),
                Math.round(gf + (gt - gf) * t), Math.round(bf + (bt - bf) * t));
    }

    public static void drawRect(DrawContext context, int x, int y, int width, int height, int color) {
        context.fill(x, y, x + width, y + height, color);
    }

    public static void drawHLine(DrawContext context, int x, int y, int width, int color) {
        context.fill(x, y, x + width, y + 1, color);
    }

    public static void drawVLine(DrawContext context, int x, int y, int height, int color) {
        context.fill(x, y, x + 1, y + height, color);
    }

    public static void drawBorder(DrawContext context, int x, int y, int width, int height, int color) {
        drawHLine(context, x, y, width, color);
        drawHLine(context, x, y + height - 1, width, color);
        drawVLine(context, x, y, height, color);
        drawVLine(context, x + width - 1, y, height, color);
    }
}
