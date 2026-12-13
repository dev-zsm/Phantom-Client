package com.phantom.util.render;

import com.phantom.util.traits.Util;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.Vec3d;

/** World-anchored text drawn on the HUD: positions are projected with MatrixCapture (call from onRender2D). */
public final class WorldText implements Util {
    private WorldText() {
    }

    /** GUI-scaled screen position of a world point, or null when it is behind the camera or off screen. */
    public static float[] project(Vec3d pos) {
        return MatrixCapture.worldToScreen(pos.x, pos.y, pos.z);
    }

    public static double distance(Vec3d pos) {
        return mc.gameRenderer.getCamera().getCameraPos().distanceTo(pos);
    }

    /** Text centred on a world point, its bottom on the point. background: ARGB color, 0 for none. */
    public static void drawCentered(DrawContext context, String text, Vec3d pos, float scale, int color, int background) {
        float[] screen = project(pos);
        if (screen == null) return;
        drawCentered(context, text, screen[0], screen[1], scale, color, background);
    }

    /** Text centred horizontally on x, its bottom at y. */
    public static void drawCentered(DrawContext context, String text, float x, float y, float scale, int color, int background) {
        int width = mc.textRenderer.getWidth(text);
        int height = mc.textRenderer.fontHeight;
        context.getMatrices().pushMatrix();
        context.getMatrices().translate(x, y);
        context.getMatrices().scale(scale, scale);
        int left = -width / 2;
        if ((background >>> 24) != 0) context.fill(left - 2, -height - 2, left + width + 2, 1, background);
        context.drawTextWithShadow(mc.textRenderer, text, left, -height, color);
        context.getMatrices().popMatrix();
    }
}
