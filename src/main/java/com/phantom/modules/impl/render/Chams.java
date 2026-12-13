package com.phantom.modules.impl.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import com.phantom.util.render.EntityModels;
import com.phantom.util.render.MaskTarget;
import com.phantom.util.render.PostShader;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderSetup;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Chams (Hachimi): entity models drawn as colored sides and/or lines through walls. With Texture on the normal
 * model is kept (and drawn over walls with ThroughWalls), with it off only the chams are left. Shine adds a moving
 * sheen, Bloom a blurred glow around the chams.
 */
public class Chams extends Module {
    public static Chams INSTANCE;

    /** The textured model over walls: entity cutout, no cull; MixinGlCommandEncoder squeezes its depth range. */
    private static final RenderPipeline XRAY_PIPELINE = RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET)
            .withLocation("pipeline/phantom_chams_xray")
            .withShaderDefine("ALPHA_CUTOUT", 0.1F)
            .withSampler("Sampler1")
            .withCull(false)
            .build();
    private static final Function<Identifier, RenderLayer> XRAY_LAYERS = Util.memoize(texture -> RenderLayer.of(
            "phantom_chams_xray",
            RenderSetup.builder(XRAY_PIPELINE).texture("Sampler0", texture).useLightmap().useOverlay().build()));

    private final Setting<Float> renderDistance = num("RenderDistance", "The chams render range", 256.0F, 0.0F, 512.0F);
    private final Setting<ShapeMode> shape = mode("Shape", "How the shapes are rendered.", ShapeMode.Both);
    private final Setting<Color> side = color("Side", "The side color.", new Color(255, 255, 255, 25));
    private final Setting<Color> line = color("Line", "The line color.", new Color(255, 255, 255, 127));
    private final Setting<Boolean> shine = bool("Shine", "Enables model shine", false);
    private final Setting<Boolean> texture = bool("Texture", "Enables entity model textures", true);
    private final Setting<Boolean> throughWalls = bool("ThroughWalls", "Renders chams through walls", true);
    private final Setting<Boolean> players = bool("Players", "Render chams on other players", true);
    private final Setting<Boolean> self = bool("Self", "Render chams on the player", true);
    private final Setting<Boolean> monsters = bool("Monsters", "Render chams on monsters", true);
    private final Setting<Boolean> animals = bool("Animals", "Render chams on animals", true);
    private final Setting<Boolean> crystals = bool("Crystals", "Render chams on crystals", true);
    private final Setting<Boolean> bloom = bool("Bloom", "Adds a bloom glow effect to wireframe mode", false);
    private final Setting<ShapeMode> bloomShape = mode("BloomShape", "How the shapes are rendered.", ShapeMode.Both);
    private final Setting<Double> intensity = num("Intensity", "The brightness multiplier of the bloom glow.", 1.5, 0.1, 20.0);
    private final Setting<Integer> blurLevel = num("BlurLevel", "How many blur iterations to apply. Higher = wider glow.", 3, 1, 5);
    private final Setting<Double> blurOffset = num("BlurOffset", "The spread offset of the bloom blur.", 4.25, 1.0, 10.0);

    private final MaskTarget bloomMask = new MaskTarget("chams_bloom");
    private final PostShader bloomShader = new PostShader("bloom");

    public Chams() {
        super("Chams", "Renders entity models through walls", Category.RENDER);
        INSTANCE = this;
        throughWalls.setVisibility(v -> texture.getValue());
        bloomShape.setVisibility(v -> bloom.getValue());
        intensity.setVisibility(v -> bloom.getValue());
        blurLevel.setVisibility(v -> bloom.getValue());
        blurOffset.setVisibility(v -> bloom.getValue());
    }

    // ------------------------------------------------------------------ targets
    public boolean isTarget(Entity entity) {
        if (mc.player == null || mc.player.distanceTo(entity) > renderDistance.getValue()) return false;
        if (entity instanceof PlayerEntity) {
            if (entity != mc.player) return players.getValue();
            return self.getValue() && !mc.options.getPerspective().isFirstPerson();
        }
        if (entity instanceof EndCrystalEntity) return crystals.getValue();
        return EntityKinds.isMonster(entity) && monsters.getValue() || EntityKinds.isAnimal(entity) && animals.getValue();
    }

    /** Vanilla model hidden: only the chams are drawn (MixinVisualsEntityRenderManager). */
    public static boolean hidesModel(Entity entity) {
        return INSTANCE != null && INSTANCE.isEnabled() && !INSTANCE.texture.getValue() && INSTANCE.isTarget(entity);
    }

    /** Textured model drawn over walls (MixinVisualsLivingEntityRenderer). */
    public static boolean xrayModel(Entity entity) {
        return INSTANCE != null && INSTANCE.isEnabled() && INSTANCE.texture.getValue() && INSTANCE.throughWalls.getValue()
                && INSTANCE.isTarget(entity);
    }

    public static RenderLayer xrayLayer(Identifier entityTexture) {
        return XRAY_LAYERS.apply(entityTexture);
    }

    public static boolean isXrayPipeline(RenderPipeline pipeline) {
        return pipeline == XRAY_PIPELINE;
    }

    // ------------------------------------------------------------------ drawing
    @Override
    public void onRender3D(Render3DEvent event) {
        if (mc.world == null) return;
        List<List<float[]>> models = new ArrayList<>();
        for (Entity entity : mc.world.getEntities()) {
            if (!isTarget(entity)) continue;
            List<float[]> quads = EntityModels.capture(entity, event.getDelta());
            if (quads != null && !quads.isEmpty()) models.add(quads);
        }
        if (models.isEmpty()) return;
        MatrixStack matrices = event.getMatrix();
        ShapeMode mode = shape.getValue();
        if (mode != ShapeMode.None) {
            float time = (System.currentTimeMillis() % 100_000L) / 1000.0F;
            for (List<float[]> quads : models) {
                if (mode.sides()) EntityModels.drawFill(matrices, quads, side.getValue(), true);
                if (shine.getValue()) ModelShine.draw(matrices, quads, side.getValue(), time);
                if (mode.lines()) EntityModels.drawLines(quads, line.getValue(), 1.5F, true);
            }
        }
        if (bloom.getValue() && bloomShape.getValue() != ShapeMode.None) drawBloom(matrices, models);
    }

    /** The chams shapes into a mask, then a blurred copy of it added over the screen. */
    private void drawBloom(MatrixStack matrices, List<List<float[]>> models) {
        ShapeMode mode = bloomShape.getValue();
        Color glow = mode.lines() ? line.getValue() : side.getValue();
        bloomMask.begin();
        try {
            for (List<float[]> quads : models) bloomMask.quads(matrices, quads, glow);
        } finally {
            bloomMask.end();
        }
        if (!bloomMask.hasContent()) return;
        int maskTexture = bloomMask.textureId();
        float width = mc.getWindow().getFramebufferWidth();
        float height = mc.getWindow().getFramebufferHeight();
        bloomShader.draw(s -> {
            s.texture("uMask", 0, maskTexture);
            s.set("resolution", width, height);
            s.set("levels", blurLevel.getValue());
            s.set("offset", blurOffset.getValue().floatValue());
            s.set("intensity", intensity.getValue().floatValue());
        });
    }
}
