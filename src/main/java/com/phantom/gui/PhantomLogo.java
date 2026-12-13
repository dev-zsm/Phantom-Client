package com.phantom.gui;

import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;

/** Draws the small Phantom ghost logo (assets/phantom/textures/gui/phantom_logo.png). */
public final class PhantomLogo {
    public static final Identifier TEXTURE = Identifier.of("phantom", "textures/gui/phantom_logo.png");
    /** The logo is a square PNG of this size, scaled to the requested draw size. */
    public static final int TEXTURE_SIZE = 64;

    private PhantomLogo() {
    }

    /** Draws the logo with its top-left corner at (x, y), scaled to size x size. */
    public static void draw(DrawContext context, float x, float y, float size) {
        int px = Math.round(x);
        int py = Math.round(y);
        int s = Math.max(1, Math.round(size));
        // 12-arg overload: destination size (s, s) differs from the source region (64, 64), so it scales.
        context.drawTexture(RenderPipelines.GUI_TEXTURED, TEXTURE,
                px, py, 0.0f, 0.0f,
                s, s,
                TEXTURE_SIZE, TEXTURE_SIZE,
                TEXTURE_SIZE, TEXTURE_SIZE);
    }
}
