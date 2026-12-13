package com.phantom.hud;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import java.io.InputStream;
import java.nio.file.Files;

/** An image (imported or drawn) shown on the HUD. The PNG lives in config/phantom/hud/<name>.png. */
public class HudImage {
    public final String name;
    public float x = 20.0f;
    public float y = 60.0f;
    public float scale = 1.0f;
    public int w = 16;
    public int h = 16;
    private Identifier texId;
    private NativeImageBackedTexture tex;
    private boolean failed;

    public HudImage(String name) {
        this.name = name;
    }

    public boolean ensure() {
        if (tex != null) return true;
        if (failed) return false;
        try (InputStream in = Files.newInputStream(HudLayout.DIR.resolve(name + ".png"))) {
            NativeImage image = NativeImage.read(in);
            w = image.getWidth();
            h = image.getHeight();
            texId = Identifier.of("phantom", "hud/" + name);
            tex = new NativeImageBackedTexture(() -> "phantom_hud_" + name, image);
            MinecraftClient.getInstance().getTextureManager().registerTexture(texId, tex);
            return true;
        } catch (Exception e) {
            failed = true;
            return false;
        }
    }

    public float drawW() {
        return w * scale;
    }

    public float drawH() {
        return h * scale;
    }

    public void draw(DrawContext context) {
        if (!ensure()) return;
        context.drawTexture(RenderPipelines.GUI_TEXTURED, texId, Math.round(x), Math.round(y), 0.0f, 0.0f,
                Math.max(1, Math.round(drawW())), Math.max(1, Math.round(drawH())), w, h, w, h);
    }

    /** Forget the loaded texture (after the PNG changed or the image was deleted). */
    public void release() {
        if (tex != null) {
            MinecraftClient.getInstance().getTextureManager().destroyTexture(texId);
            tex = null;
        }
        failed = false;
    }
}
