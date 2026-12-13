package com.phantom.gui;

import com.phantom.modules.impl.client.ClickGuiModule;
import com.phantom.util.models.EasingAnimation;
import com.phantom.util.traits.Util;
import net.minecraft.client.gui.DrawContext;

/**
 * Base of every ClickGUI element (Hachimi's Component / Button / Frame), drawn with DrawContext so it works on 1.21.11.
 * Like Hachimi, {@code width}/{@code height} are unscaled and the getters return them times the GUI scale.
 */
public abstract class Component implements Util {
    protected float x;
    protected float y;
    protected float width;
    protected float height;
    protected final EasingAnimation hoverAnimation = new EasingAnimation(false, 150.0f, EasingAnimation.Easing.LINEAR);

    public abstract void render(DrawContext context, float mouseX, float mouseY, float delta);

    public void mouseClicked(double mouseX, double mouseY, int button) {
    }

    public void mouseReleased(double mouseX, double mouseY, int button) {
    }

    public void keyPressed(int keyCode, int scanCode, int modifiers) {
    }

    public void charTyped(char character, int modifiers) {
    }

    protected static ClickGuiModule gui() {
        return ClickGuiModule.getInstance();
    }

    protected static float s() {
        return ClickGuiModule.SCALE;
    }

    public static int textWidth(String text) {
        return mc.textRenderer.getWidth(text);
    }

    public static int textHeight() {
        return mc.textRenderer.fontHeight;
    }

    /** Text at a float position, scaled with the GUI. */
    protected void drawStringScaled(DrawContext context, String text, float x, float y, int color) {
        drawText(context, text, x, y, color);
    }

    public static void drawText(DrawContext context, String text, float x, float y, int color) {
        if ((color >>> 24) < 4) return; // fully transparent text is skipped by the renderer anyway
        context.getMatrices().pushMatrix();
        context.getMatrices().translate(x, y);
        context.getMatrices().scale(s(), s());
        context.drawText(mc.textRenderer, text, 0, 0, color, true);
        context.getMatrices().popMatrix();
    }

    /** Fills this element's own box. */
    protected void rect(DrawContext context, int color) {
        fill(context, x, y, width * s(), height * s(), color);
    }

    /** Hachimi's fill: x, y, width, height. */
    public static void fill(DrawContext context, double x, double y, double w, double h, int color) {
        int x1 = (int) Math.round(x);
        int y1 = (int) Math.round(y);
        int x2 = (int) Math.round(x + w);
        int y2 = (int) Math.round(y + h);
        if (x2 <= x1 || y2 <= y1 || (color >>> 24) == 0) return;
        context.fill(x1, y1, x2, y2, color);
    }

    protected void enableScissor(DrawContext context, double x1, double y1, double x2, double y2) {
        context.enableScissor((int) Math.floor(x1), (int) Math.floor(y1), (int) Math.ceil(x2), (int) Math.ceil(y2));
    }

    protected void disableScissor(DrawContext context) {
        context.disableScissor();
    }

    /** Updates the hover fade and returns the 0..80 alpha Hachimi adds on hover. */
    protected int updateHover(float mouseX, float mouseY) {
        boolean state = isWithin(mouseX, mouseY);
        if (state != hoverAnimation.getState()) hoverAnimation.setState(state);
        return (int) (80.0 * Math.max(0.0, Math.min(1.0, hoverAnimation.getFactor())));
    }

    public float getX() { return x; }
    public float getY() { return y; }
    public float getHeight() { return height * s(); }
    public void setHeight(float height) { this.height = height; }
    public float getWidth() { return width * s(); }
    public void setWidth(float width) { this.width = width; }

    public void setPos(float x, float y) {
        this.x = x;
        this.y = y;
    }

    public boolean isWithin(double mx, double my) {
        return isMouseOver(mx, my, x, y, width * s(), height * s());
    }

    public static boolean isMouseOver(double mx, double my, double x1, double y1, double w, double h) {
        return mx >= x1 && mx <= x1 + w && my >= y1 && my <= y1 + h;
    }
}
