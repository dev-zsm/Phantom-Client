package com.phantom.modules.impl.render;

import com.phantom.event.impl.entity.player.TickEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.Module;
import com.phantom.settings.ColorSetting;
import com.phantom.settings.Setting;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.resource.Resource;
import net.minecraft.util.Identifier;

import java.awt.Color;
import java.io.InputStream;
import java.util.Objects;
import java.util.Optional;

/**
 * Glint (Hachimi): custom enchantment glint. The glint color and strength (items and armor / entities separately)
 * are baked into the glint textures, Override swaps the purple vanilla texture for a neutral one so the color is
 * exactly the picked one, Speed sets the glint scroll speed.
 */
public class Glint extends Module {
    private static Glint INSTANCE;

    private final Setting<Color> color = ((ColorSetting) color("Color", "The color of the enchantment glint", new Color(0, 0, 0, 255))).synced();
    private final Setting<Float> strength = num("Strength", "The strength/intensity of the enchantment glint", 0.75F, 0.0F, 5.0F);
    private final Setting<Float> entityStrength = num("EntityStrength", "The strength/intensity of the enchantment glint", 0.75F, 0.0F, 5.0F);
    private final Setting<Double> speed = num("Speed", "The animation speed of the enchantment glint", 0.75, 0.0, 5.0);
    private final Setting<Boolean> override = bool("Override", "Override the vanilla texture", true);

    private Object applied;

    public Glint() {
        super("Glint", "Custom glint", Category.RENDER);
        INSTANCE = this;
    }

    public static boolean active() {
        return INSTANCE != null && INSTANCE.isEnabled();
    }

    /** Glint scroll speed while on (replaces the vanilla "Glint Speed" option), read by MixinGlintSpeed. */
    public static double speed() {
        return INSTANCE.speed.getValue();
    }

    @Override
    public void onEnable() {
        applied = null;
        apply();
    }

    @Override
    public void onDisable() {
        // dropping ours makes the texture manager load the vanilla glint again the next time it is used
        mc.getTextureManager().destroyTexture(ItemRenderer.ITEM_ENCHANTMENT_GLINT);
        mc.getTextureManager().destroyTexture(ItemRenderer.ENTITY_ENCHANTMENT_GLINT);
        applied = null;
    }

    @Subscribe
    private void onTick(TickEvent event) {
        apply();
    }

    /** Rebuilds the two glint textures when a setting changed (or a resource reload put the vanilla ones back). */
    private void apply() {
        Color c = color.getValue();
        Object key = java.util.List.of(c.getRGB(), strength.getValue(), entityStrength.getValue(), override.getValue());
        boolean reloaded = !(mc.getTextureManager().getTexture(ItemRenderer.ITEM_ENCHANTMENT_GLINT) instanceof NativeImageBackedTexture);
        if (Objects.equals(key, applied) && !reloaded) return;
        applied = key;
        replace(ItemRenderer.ITEM_ENCHANTMENT_GLINT, c, strength.getValue());
        replace(ItemRenderer.ENTITY_ENCHANTMENT_GLINT, c, entityStrength.getValue());
    }

    private void replace(Identifier id, Color c, float intensity) {
        NativeImage image = build(id, c, intensity, override.getValue());
        if (image != null) mc.getTextureManager().registerTexture(id, new NativeImageBackedTexture(() -> "phantom_glint", image));
    }

    /** The vanilla glint image, neutral (Override) or kept, times the color and the strength. */
    private static NativeImage build(Identifier id, Color color, float intensity, boolean neutral) {
        Optional<Resource> resource = mc.getResourceManager().getResource(id);
        if (resource.isEmpty()) return null;
        try (InputStream in = resource.get().getInputStream()) {
            NativeImage image = NativeImage.read(in);
            float cr = color.getRed() / 255.0F, cg = color.getGreen() / 255.0F, cb = color.getBlue() / 255.0F;
            float k = intensity * (color.getAlpha() / 255.0F);
            for (int x = 0; x < image.getWidth(); x++) {
                for (int y = 0; y < image.getHeight(); y++) {
                    int argb = image.getColorArgb(x, y);
                    int a = argb >>> 24;
                    float r = ((argb >> 16) & 0xFF) / 255.0F, g = ((argb >> 8) & 0xFF) / 255.0F, b = (argb & 0xFF) / 255.0F;
                    if (neutral) {
                        float light = Math.max(r, Math.max(g, b));
                        r = g = b = light;
                    }
                    int nr = clamp(r * cr * k), ng = clamp(g * cg * k), nb = clamp(b * cb * k);
                    image.setColorArgb(x, y, a << 24 | nr << 16 | ng << 8 | nb);
                }
            }
            return image;
        } catch (Exception e) {
            return null;
        }
    }

    private static int clamp(float v) {
        return Math.max(0, Math.min(255, Math.round(v * 255.0F)));
    }
}
