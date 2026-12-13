package com.phantom.gui;

import com.google.gson.JsonObject;
import com.phantom.modules.Module;
import com.phantom.modules.impl.client.ClickGuiModule;
import net.minecraft.client.gui.DrawContext;

import java.util.EnumMap;
import java.util.Map;

/** Everything the "GUI" tab edits: colors, corner radius, accent style and outline of the category frames. */
public final class GuiTheme {
    public enum AccentStyle { Left, Top, Bottom, None }

    public static int radius = 0;
    public static int headerPad = 0;
    public static boolean outline = false;
    public static int outlineColor = 0xFF8689B5;
    public static AccentStyle accentStyle = AccentStyle.Left;
    public static int headerColor = 0xEE0D0D17;
    public static int bodyColor = 0xDD0F0F18;
    public static int dimColor = 0xBB0D0D17;
    public static int textColor = 0xFFFFFFFF;
    /** 0 = follow the ClickGui "Color" setting. */
    public static int accentColor = 0;
    public static final Map<Module.Category, Integer> CATEGORY_COLORS = new EnumMap<>(Module.Category.class);

    private GuiTheme() {
    }

    public static void reset() {
        radius = 0;
        headerPad = 0;
        outline = false;
        outlineColor = 0xFF8689B5;
        accentStyle = AccentStyle.Left;
        headerColor = 0xEE0D0D17;
        bodyColor = 0xDD0F0F18;
        dimColor = 0xBB0D0D17;
        textColor = 0xFFFFFFFF;
        accentColor = 0;
        CATEGORY_COLORS.clear();
    }

    public static int baseRgb(Module.Category category) {
        Integer own = category == null ? null : CATEGORY_COLORS.get(category);
        if (own != null) return own & 0xFFFFFF;
        if (accentColor != 0) return accentColor & 0xFFFFFF;
        return ClickGuiModule.getInstance().getBaseColor().getRGB() & 0xFFFFFF;
    }

    /** Same as ClickGuiModule.getColor(alpha) but follows the theme / the category color. */
    public static int accent(Module.Category category, int alpha) {
        int a = (int) Math.max(0, Math.min(255, alpha * ClickGuiModule.getInstance().getScaleFactor()));
        return a << 24 | baseRgb(category);
    }

    public static int accent(Module.Category category, int alpha, float multiplier) {
        return accent(category, (int) (alpha * multiplier));
    }

    // ------------------------------------------------------------------ shapes
    /** Rectangle with rounded corners (top and / or bottom pair), drawn as horizontal strips. */
    public static void fillRound(DrawContext ctx, double x, double y, double w, double h, int r, int color, boolean top, boolean bottom) {
        int x1 = (int) Math.round(x), y1 = (int) Math.round(y);
        int x2 = (int) Math.round(x + w), y2 = (int) Math.round(y + h);
        if (x2 <= x1 || y2 <= y1 || (color >>> 24) == 0) return;
        int rr = Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2));
        if (rr <= 0 || (!top && !bottom)) {
            ctx.fill(x1, y1, x2, y2, color);
            return;
        }
        ctx.fill(x1, y1 + (top ? rr : 0), x2, y2 - (bottom ? rr : 0), color);
        for (int i = 0; i < rr; i++) {
            double dy = rr - i - 0.5;
            int inset = (int) Math.round(rr - Math.sqrt(rr * (double) rr - dy * dy));
            if (top) ctx.fill(x1 + inset, y1 + i, x2 - inset, y1 + i + 1, color);
            if (bottom) ctx.fill(x1 + inset, y2 - 1 - i, x2 - inset, y2 - i, color);
        }
    }

    public static void fillRound(DrawContext ctx, double x, double y, double w, double h, int color) {
        fillRound(ctx, x, y, w, h, radius, color, true, true);
    }

    /** 1px outline following the rounded corners. */
    public static void strokeRound(DrawContext ctx, double x, double y, double w, double h, int r, int color) {
        int x1 = (int) Math.round(x), y1 = (int) Math.round(y);
        int x2 = (int) Math.round(x + w), y2 = (int) Math.round(y + h);
        if (x2 <= x1 || y2 <= y1) return;
        int rr = Math.min(r, Math.min((x2 - x1) / 2, (y2 - y1) / 2));
        ctx.fill(x1 + rr, y1, x2 - rr, y1 + 1, color);
        ctx.fill(x1 + rr, y2 - 1, x2 - rr, y2, color);
        ctx.fill(x1, y1 + rr, x1 + 1, y2 - rr, color);
        ctx.fill(x2 - 1, y1 + rr, x2, y2 - rr, color);
        for (int i = 0; i < rr; i++) {
            double dy = rr - i - 0.5;
            int inset = (int) Math.round(rr - Math.sqrt(rr * (double) rr - dy * dy));
            ctx.fill(x1 + inset, y1 + i, x1 + inset + 1, y1 + i + 1, color);
            ctx.fill(x2 - inset - 1, y1 + i, x2 - inset, y1 + i + 1, color);
            ctx.fill(x1 + inset, y2 - 1 - i, x1 + inset + 1, y2 - i, color);
            ctx.fill(x2 - inset - 1, y2 - 1 - i, x2 - inset, y2 - i, color);
        }
    }

    // ------------------------------------------------------------------ persistence
    public static JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("radius", radius);
        o.addProperty("headerPad", headerPad);
        o.addProperty("outline", outline);
        o.addProperty("outlineColor", outlineColor);
        o.addProperty("accentStyle", accentStyle.name());
        o.addProperty("headerColor", headerColor);
        o.addProperty("bodyColor", bodyColor);
        o.addProperty("dimColor", dimColor);
        o.addProperty("textColor", textColor);
        o.addProperty("accentColor", accentColor);
        JsonObject cats = new JsonObject();
        for (Map.Entry<Module.Category, Integer> e : CATEGORY_COLORS.entrySet()) cats.addProperty(e.getKey().name(), e.getValue());
        o.add("categories", cats);
        return o;
    }

    public static void fromJson(JsonObject o) {
        radius = i(o, "radius", radius);
        headerPad = i(o, "headerPad", headerPad);
        if (o.has("outline")) outline = o.get("outline").getAsBoolean();
        outlineColor = i(o, "outlineColor", outlineColor);
        if (o.has("accentStyle")) {
            try {
                accentStyle = AccentStyle.valueOf(o.get("accentStyle").getAsString());
            } catch (IllegalArgumentException ignored) {
                // keep the current style
            }
        }
        headerColor = i(o, "headerColor", headerColor);
        bodyColor = i(o, "bodyColor", bodyColor);
        dimColor = i(o, "dimColor", dimColor);
        textColor = i(o, "textColor", textColor);
        accentColor = i(o, "accentColor", accentColor);
        CATEGORY_COLORS.clear();
        if (o.get("categories") instanceof JsonObject cats) {
            for (Module.Category category : Module.Category.values()) {
                if (cats.has(category.name())) CATEGORY_COLORS.put(category, cats.get(category.name()).getAsInt());
            }
        }
    }

    private static int i(JsonObject o, String key, int fallback) {
        return o.has(key) ? o.get(key).getAsInt() : fallback;
    }
}
