package com.phantom.gui;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.KeyInput;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.awt.image.BufferedImage;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Consumer;

/** Pixel art editor: pencil, eraser, fill, color picker, undo. Used for HUD drawings and custom textures. */
public class PixelEditorScreen extends Screen {
    private static final String[] TOOLS = {"Pencil", "Eraser", "Fill", "Pick"};
    private static final int[] PALETTE = {
            0xFF000000, 0xFFFFFFFF, 0xFF808080, 0xFFC0C0C0, 0xFFFF0000, 0xFFFF8000, 0xFFFFFF00, 0xFF80FF00,
            0xFF00C000, 0xFF00FFFF, 0xFF0080FF, 0xFF0000FF, 0xFF8000FF, 0xFFFF00FF, 0xFF804000, 0xFFFFC0CB};

    private final String title;
    private final int w, h;
    private final int[] px;
    private final Consumer<BufferedImage> onSave;
    private final Runnable onReset;
    private final Runnable onBack;
    private final Deque<int[]> undo = new ArrayDeque<>();
    private final Ui ui = new Ui("pixel");
    private int tool;
    private int r = 255, g = 255, b = 255, a = 255;
    private boolean click, hold, painting;
    private int lastX = -1, lastY = -1;
    private float cx0, cy0;
    private int cell = 8;

    public PixelEditorScreen(String title, int w, int h, int[] pixels, Consumer<BufferedImage> onSave, Runnable onReset, Runnable onBack) {
        super(Text.literal(title));
        this.title = title;
        this.w = w;
        this.h = h;
        this.px = pixels != null && pixels.length == w * h ? pixels.clone() : new int[w * h];
        this.onSave = onSave;
        this.onReset = onReset;
        this.onBack = onBack;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0xE6101018);
        float s = Component.s();
        cell = Math.max(2, Math.min((int) ((height - 50) / h), (int) (width * 0.55f / w)));
        cx0 = 20;
        cy0 = 28;

        // canvas: light background, dark checker cells, then the pixels
        context.fill((int) cx0 - 1, (int) cy0 - 1, (int) cx0 + w * cell + 1, (int) cy0 + h * cell + 1, 0xFFFFFFFF);
        context.fill((int) cx0, (int) cy0, (int) cx0 + w * cell, (int) cy0 + h * cell, 0xFFCCCCCC);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int sx = (int) cx0 + x * cell, sy = (int) cy0 + y * cell;
                if (((x + y) & 1) == 1) context.fill(sx, sy, sx + cell, sy + cell, 0xFF999999);
                int c = px[y * w + x];
                if ((c >>> 24) > 0) context.fill(sx, sy, sx + cell, sy + cell, c);
            }
        }
        Component.drawText(context, title + "  (" + w + "x" + h + ")", cx0, 12, -1);

        // painting
        int gx = (int) Math.floor((mouseX - cx0) / cell), gy = (int) Math.floor((mouseY - cy0) / cell);
        boolean inside = gx >= 0 && gy >= 0 && gx < w && gy < h;
        if (click && inside) {
            pushUndo();
            painting = true;
            lastX = -1;
        }
        if (!hold) {
            painting = false;
            lastX = -1;
        }
        if (painting && inside) {
            if (tool == 0 || tool == 1) {
                if (lastX < 0) paint(gx, gy);
                else line(lastX, lastY, gx, gy);
                lastX = gx;
                lastY = gy;
            } else if (click) {
                if (tool == 2) fill(gx, gy);
                else if (tool == 3) pick(gx, gy);
            }
        }

        // side panel
        float pw = 170 * s;
        float panelX = cx0 + w * cell + 20;
        if (panelX + pw > width - 6) panelX = Math.max(6, width - pw - 6);
        ui.begin(context, mouseX, mouseY, click, hold, panelX, 28, pw);
        ui.heading("Tools");
        int t = ui.buttons(TOOLS);
        if (t >= 0) tool = t;
        ui.text("Tool: " + TOOLS[tool], 0xFFAAAAAA);
        ui.heading("Color");
        r = (int) ui.slider("R", r, 0, 255, 0);
        g = (int) ui.slider("G", g, 0, 255, 0);
        b = (int) ui.slider("B", b, 0, 255, 0);
        a = (int) ui.slider("A", a, 0, 255, 0);
        // preview + palette
        float py = ui.y();
        context.fill((int) panelX, (int) py, (int) (panelX + pw), (int) (py + 10 * s), a << 24 | r << 16 | g << 8 | b);
        py += 13 * s;
        float sw = pw / 8.0f;
        for (int i = 0; i < PALETTE.length; i++) {
            float sx = panelX + (i % 8) * sw, sy = py + (i / 8) * sw;
            context.fill((int) sx + 1, (int) sy + 1, (int) (sx + sw) - 1, (int) (sy + sw) - 1, PALETTE[i]);
            if (click && Component.isMouseOver(mouseX, mouseY, sx, sy, sw, sw)) setColor(PALETTE[i]);
        }
        ui.space(13 + sw * 2 / s + 2);
        int act = ui.buttons("Undo", "Clear");
        if (act == 0) undo();
        if (act == 1) {
            pushUndo();
            java.util.Arrays.fill(px, 0);
        }
        if (onReset != null && ui.button("Reset to vanilla")) {
            onReset.run();
            onBack.run();
        }
        int end = ui.buttons("Save", "Cancel");
        if (end == 0) save();
        if (end == 1) onBack.run();
        click = false;
    }

    private void setColor(int argb) {
        a = argb >>> 24;
        r = argb >> 16 & 0xFF;
        g = argb >> 8 & 0xFF;
        b = argb & 0xFF;
    }

    private int current() {
        return a << 24 | r << 16 | g << 8 | b;
    }

    private void paint(int x, int y) {
        px[y * w + x] = tool == 1 ? 0 : current();
    }

    private void line(int x0, int y0, int x1, int y1) {
        int dx = Math.abs(x1 - x0), dy = Math.abs(y1 - y0), sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1, err = dx - dy;
        while (true) {
            paint(x0, y0);
            if (x0 == x1 && y0 == y1) break;
            int e2 = 2 * err;
            if (e2 > -dy) {
                err -= dy;
                x0 += sx;
            }
            if (e2 < dx) {
                err += dx;
                y0 += sy;
            }
        }
    }

    private void fill(int x, int y) {
        int target = px[y * w + x], with = current();
        if (target == with) return;
        Deque<int[]> stack = new ArrayDeque<>();
        stack.push(new int[] {x, y});
        while (!stack.isEmpty()) {
            int[] p = stack.pop();
            if (p[0] < 0 || p[1] < 0 || p[0] >= w || p[1] >= h || px[p[1] * w + p[0]] != target) continue;
            px[p[1] * w + p[0]] = with;
            stack.push(new int[] {p[0] + 1, p[1]});
            stack.push(new int[] {p[0] - 1, p[1]});
            stack.push(new int[] {p[0], p[1] + 1});
            stack.push(new int[] {p[0], p[1] - 1});
        }
    }

    private void pick(int x, int y) {
        setColor(px[y * w + x]);
        tool = 0;
    }

    private void pushUndo() {
        undo.push(px.clone());
        while (undo.size() > 40) undo.removeLast();
    }

    private void undo() {
        if (undo.isEmpty()) return;
        System.arraycopy(undo.pop(), 0, px, 0, px.length);
    }

    private void save() {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, w, h, px, 0, w);
        onSave.accept(image);
        onBack.run();
    }

    // ------------------------------------------------------------------ input
    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (click.button() == 0) {
            this.click = true;
            this.hold = true;
        }
        return true;
    }

    @Override
    public boolean mouseReleased(Click click) {
        if (click.button() == 0) hold = false;
        return true;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (input.key() == GLFW.GLFW_KEY_Z && (input.modifiers() & GLFW.GLFW_MOD_CONTROL) != 0) {
            undo();
            return true;
        }
        return super.keyPressed(input);
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
    }

    @Override
    public void close() {
        onBack.run();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
