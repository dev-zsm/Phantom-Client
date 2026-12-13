package com.phantom.gui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;

/**
 * Tiny immediate-mode widget kit used by the Config / GUI / HUD tabs and the pixel editor.
 * Call begin(), then stack widgets top to bottom; every widget draws itself and returns its new value / click.
 */
public final class Ui {
    private static final Map<String, Boolean> OPEN = new HashMap<>();
    private static String active;

    private final String id;
    private DrawContext ctx;
    private float mx, my, x, y, w, rowH, s;
    private boolean click, hold;

    public Ui(String id) {
        this.id = id;
    }

    public void begin(DrawContext ctx, float mx, float my, boolean click, boolean hold, float x, float y, float w) {
        this.ctx = ctx;
        this.mx = mx;
        this.my = my;
        this.click = click;
        this.hold = hold;
        this.x = x;
        this.y = y;
        this.w = w;
        this.s = Component.s();
        this.rowH = (Component.textHeight() + 5.0f) * s;
        if (!hold) active = null;
    }

    public float y() {
        return y;
    }

    public float rowHeight() {
        return rowH;
    }

    public void space(float px) {
        y += px * s;
    }

    private boolean over(float bx, float by, float bw, float bh) {
        return Component.isMouseOver(mx, my, bx, by, bw, bh);
    }

    private void label(String text, float bx, float by, float bw, int color) {
        Component.drawText(ctx, text, bx + (bw - Component.textWidth(text) * s) / 2.0f, by + (rowH - Component.textHeight() * s) / 2.0f + s * 0.5f, color);
    }

    private float textY() {
        return y + (rowH - Component.textHeight() * s) / 2.0f + s * 0.5f;
    }

    public void heading(String text) {
        Component.fill(ctx, x, y + rowH - s, w, s, GuiTheme.accent(null, 160));
        Component.drawText(ctx, text, x + 2 * s, textY(), GuiTheme.textColor);
        y += rowH + 2 * s;
    }

    public void text(String text, int color) {
        Component.drawText(ctx, text, x + 2 * s, textY(), color);
        y += rowH;
    }

    public boolean button(String text) {
        return buttons(text) == 0;
    }

    /** A row of equal buttons; returns the index of the clicked one or -1. */
    public int buttons(String... labels) {
        float gap = 2 * s;
        float bw = (w - gap * (labels.length - 1)) / labels.length;
        int hit = -1;
        for (int i = 0; i < labels.length; i++) {
            float bx = x + i * (bw + gap);
            boolean hov = over(bx, y, bw, rowH);
            Component.fill(ctx, bx, y, bw, rowH, GuiTheme.accent(null, hov ? 150 : 85));
            label(labels[i], bx, y, bw, -1);
            if (hov && click) hit = i;
        }
        y += rowH + s;
        return hit;
    }

    public boolean toggle(String text, boolean value) {
        boolean hov = over(x, y, w, rowH);
        Component.fill(ctx, x, y, w, rowH, hov ? 0x40FFFFFF : 0x50000000);
        Component.drawText(ctx, text, x + 3 * s, textY(), -1);
        String state = value ? "ON" : "OFF";
        Component.drawText(ctx, state, x + w - 3 * s - Component.textWidth(state) * s, textY(), value ? 0xFF64DC8C : 0xFFF56969);
        if (hov && click) value = !value;
        y += rowH + s;
        return value;
    }

    public int cycle(String text, int index, String[] options) {
        boolean hov = over(x, y, w, rowH);
        Component.fill(ctx, x, y, w, rowH, hov ? 0x40FFFFFF : 0x50000000);
        Component.drawText(ctx, text, x + 3 * s, textY(), -1);
        String value = options[index];
        Component.drawText(ctx, value, x + w - 3 * s - Component.textWidth(value) * s, textY(), 0xFFCCCCEE);
        if (hov && click) index = (index + 1) % options.length;
        y += rowH + s;
        return index;
    }

    public double slider(String text, double value, double min, double max, int decimals) {
        return slider(text, text, value, min, max, decimals);
    }

    public double slider(String key, String text, double value, double min, double max, int decimals) {
        String k = id + ":" + key;
        boolean hov = over(x, y, w, rowH);
        if (hov && click) active = k;
        if (k.equals(active) && hold) {
            double frac = Math.max(0.0, Math.min(1.0, (mx - x) / w));
            value = min + frac * (max - min);
            double p = Math.pow(10, decimals);
            value = Math.round(value * p) / p;
        }
        double frac = Math.max(0.0, Math.min(1.0, (value - min) / (max - min)));
        Component.fill(ctx, x, y, w, rowH, 0x50000000);
        Component.fill(ctx, x, y, w * frac, rowH, GuiTheme.accent(null, hov ? 130 : 95));
        Component.drawText(ctx, text, x + 3 * s, textY(), -1);
        String shown = decimals == 0 ? String.valueOf((int) Math.round(value)) : String.valueOf(value);
        Component.drawText(ctx, shown, x + w - 3 * s - Component.textWidth(shown) * s, textY(), 0xFFCCCCEE);
        y += rowH + s;
        return value;
    }

    /** A color row: click to fold out R / G / B (/ A) sliders. Returns the new ARGB. */
    public int color(String key, String text, int argb, boolean withAlpha) {
        String k = id + ":c:" + key;
        boolean open = OPEN.getOrDefault(k, false);
        boolean hov = over(x, y, w, rowH);
        Component.fill(ctx, x, y, w, rowH, hov ? 0x40FFFFFF : 0x50000000);
        Component.drawText(ctx, text, x + 3 * s, textY(), -1);
        float sw = rowH - 4 * s;
        float sx = x + w - sw - 2 * s;
        Component.fill(ctx, sx - s, y + s, sw + 2 * s, rowH - 2 * s, 0xFFFFFFFF);
        Component.fill(ctx, sx, y + 2 * s, sw, rowH - 4 * s, 0xFF000000 | argb);
        if (hov && click) {
            open = !open;
            OPEN.put(k, open);
        }
        y += rowH + s;
        if (!open) return argb;
        int a = argb >>> 24, r = argb >> 16 & 0xFF, g = argb >> 8 & 0xFF, b = argb & 0xFF;
        float indent = 6 * s;
        x += indent;
        w -= indent;
        r = (int) slider(key + ".r", "Red", r, 0, 255, 0);
        g = (int) slider(key + ".g", "Green", g, 0, 255, 0);
        b = (int) slider(key + ".b", "Blue", b, 0, 255, 0);
        if (withAlpha) a = (int) slider(key + ".a", "Alpha", a, 0, 255, 0);
        x -= indent;
        w += indent;
        return a << 24 | r << 16 | g << 8 | b;
    }

    /** A label on the left and small buttons on the right; returns the clicked button index or -1. */
    public int rowActions(String text, String... actions) {
        Component.fill(ctx, x, y, w, rowH, 0x50000000);
        Component.drawText(ctx, text, x + 3 * s, textY(), -1);
        float bx = x + w;
        int hit = -1;
        for (int i = actions.length - 1; i >= 0; i--) {
            float bw = Component.textWidth(actions[i]) * s + 10 * s;
            bx -= bw + s;
            boolean hov = over(bx, y, bw, rowH);
            Component.fill(ctx, bx, y, bw, rowH, GuiTheme.accent(null, hov ? 150 : 85));
            label(actions[i], bx, y, bw, -1);
            if (hov && click) hit = i;
        }
        y += rowH + s;
        return hit;
    }

    public void field(TextField field, String placeholder) {
        boolean hov = over(x, y, w, rowH);
        if (click) field.focused = hov;
        Component.fill(ctx, x, y, w, rowH, field.focused ? 0x70000000 : 0x40000000);
        int line = GuiTheme.accent(null, 200);
        Component.fill(ctx, x, y + rowH - s, w, s, line);
        String shown = field.text.isEmpty() && !field.focused ? placeholder : field.text + field.cursor();
        // keep the end of long text visible
        while (shown.length() > 1 && Component.textWidth(shown) * s > w - 6 * s) shown = shown.substring(1);
        Component.drawText(ctx, shown, x + 3 * s, textY(), field.text.isEmpty() && !field.focused ? 0xFF888888 : -1);
        y += rowH + s;
    }

    /** Single line text input driven by GuiScreen / Screen key events. */
    public static final class TextField {
        public String text = "";
        public boolean focused;
        private boolean submitted;
        private final TypingCursor cursor = new TypingCursor();

        String cursor() {
            return cursor.get(focused);
        }

        public void key(int key, int mods) {
            if (!focused) return;
            if (key == GLFW.GLFW_KEY_BACKSPACE && !text.isEmpty()) {
                text = text.substring(0, text.length() - 1);
            } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                submitted = true;
            } else if (key == GLFW.GLFW_KEY_V && (mods & GLFW.GLFW_MOD_CONTROL) != 0) {
                String clip = MinecraftClient.getInstance().keyboard.getClipboard();
                if (clip != null) type(clip.replace("\n", "").replace("\r", ""));
            }
        }

        public void type(String value) {
            if (!focused) return;
            if (text.length() + value.length() <= 256) text += value;
        }

        public void typeChar(char c) {
            if (c >= 32 && c != 127) type(String.valueOf(c));
        }

        public boolean consumeSubmit() {
            boolean was = submitted;
            submitted = false;
            return was;
        }
    }
}
