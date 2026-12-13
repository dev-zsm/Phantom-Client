package com.phantom.modules.impl.render;

import com.phantom.Phantom;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.modules.Module;
import com.phantom.settings.ColorSetting;
import com.phantom.settings.Setting;
import com.phantom.util.render.EntityModels;
import com.phantom.util.render.MaskTarget;
import com.phantom.util.render.PostShader;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.EnderChestBlockEntity;
import net.minecraft.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.client.texture.GlTexture;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.entity.projectile.thrown.ExperienceBottleEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.chunk.WorldChunk;

import java.awt.Color;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Shaders (Hachimi): the targets are drawn as colored silhouettes into an off-screen buffer, then one full-screen
 * shader turns them into an outline (Default or Custom: width, fast outline quality / steps, glow, inner glow), a
 * fill (Default / Gradient / Rainbow, dots, an image from config/phantom/shader.png) and blends it over the screen.
 */
public class Shaders extends Module {
    public static Shaders INSTANCE;
    private static final Identifier IMAGE_TEXTURE = Identifier.of("phantom", "shader_image");

    public enum OutlineMode { Off, Default, Custom }

    public enum FillMode { DEFAULT, GRADIENT, RAINBOW }

    private final Setting<Float> renderDistance = num("RenderDistance", "The shader render range", 50.0F, 0.0F, 200.0F);
    private final Setting<Boolean> texture = bool("Texture", "Renders the entity model texture", true);
    private final Setting<OutlineMode> outline = mode("Outline", "Adds an outline around the shader", OutlineMode.Default);
    private final Setting<Boolean> syncColor = bool("SyncColor", "Use fill color", true);
    private final Setting<Float> width = num("Width", "The outline width", 1.5F, 0.1F, 10.0F);
    private final Setting<Boolean> fastOutline = bool("FastOutline", "Faster outline calculations", false);
    private final Setting<Integer> quality = num("Quality", "The outline pixel quality", 10, 2, 32);
    private final Setting<Integer> steps = num("Steps", "The number of steps for finding edges", 4, 2, 32);
    private final Setting<Boolean> glow = bool("Glow", "Glow outline", false);
    private final Setting<Boolean> inner = bool("Inner", "Inner glow", false);
    private final Setting<Float> glowFactor = num("GlowFactor", "The glow radius", 1.0F, 0.1F, 3.0F);
    private final Setting<FillMode> fill = mode("Fill", "The shader mode", FillMode.DEFAULT);
    private final Setting<Float> speed = num("Speed", "The gradient speed factor", 1.5F, 0.01F, 10.0F);
    private final Setting<Boolean> dots = bool("Dots", "Hacker esp", false);
    private final Setting<Integer> dotRadius = num("DotRadius", "Width between the dots", 8, 5, 16);
    private final Setting<Color> fillColor = ((ColorSetting) color("FillColor", "The gradient color of the shader", new Color(255, 255, 255))).synced();
    private final Setting<Float> factor = num("Factor", "The gradient factor", 1.0F, 0.1F, 2.0F);
    private final Setting<Float> saturation = num("Saturation", "Rainbow saturation", 1.0F, 0.0F, 1.0F);
    private final Setting<Float> brightness = num("Brightness", "Rainbow brightness", 1.0F, 0.0F, 1.0F);
    private final Setting<Boolean> image = bool("Image", "Image shader (config/phantom/shader.png or .jpg)", false);
    private final Setting<Boolean> mix = bool("Mix", "Mixes the image with the shader colors", true);
    private final Setting<Float> mixFactor = num("MixFactor", "The mix image factor", 0.5F, 0.0F, 1.0F);
    private final Setting<Float> opacity = num("Opacity", "The transparency of the fill", 0.35F, 0.0F, 1.0F);
    private final Setting<Boolean> self = bool("Self", "Render shaders on the player", true);
    private final Setting<Color> selfColor = color("SelfColor", "The render color for self", new Color(200, 60, 60));
    private final Setting<Boolean> players = bool("Players", "Render shaders on other players", true);
    private final Setting<Boolean> friendsColor = bool("FriendsColor", "Friends in the friend color", true);
    private final Setting<Color> playersColor = color("PlayersColor", "The render color for players", new Color(200, 60, 60));
    private final Setting<Boolean> monsters = bool("Monsters", "Render shaders on monsters", true);
    private final Setting<Color> monstersColor = color("MonstersColor", "The render color for monsters", new Color(200, 60, 60));
    private final Setting<Boolean> animals = bool("Animals", "Render shaders on animals", true);
    private final Setting<Color> animalsColor = color("AnimalsColor", "The render color for animals", new Color(0, 200, 0));
    private final Setting<Boolean> items = bool("Items", "Render shaders on items", true);
    private final Setting<Color> itemsColor = color("ItemsColor", "The render color for items", new Color(200, 100, 0));
    private final Setting<Boolean> crystals = bool("Crystals", "Render shaders on crystals", true);
    private final Setting<Color> crystalsColor = color("CrystalsColor", "The render color for end crystals", new Color(200, 100, 200));
    private final Setting<Boolean> projectiles = bool("Projectiles", "Render shaders on projectiles", true);
    private final Setting<Color> projectilesColor = color("ProjectilesColor", "The render color for projectiles", new Color(200, 100, 200));
    private final Setting<Boolean> chests = bool("Chests", "Render chests through walls", false);
    private final Setting<Color> chestsColor = color("ChestsColor", "The render color for chests", new Color(200, 200, 101));
    private final Setting<Boolean> enderChests = bool("EnderChests", "Render ender chests through walls", false);
    private final Setting<Color> enderChestsColor = color("EnderChestsColor", "The render color for ender chests", new Color(155, 0, 200));
    private final Setting<Boolean> shulkers = bool("Shulkers", "Render shulkers through walls", false);
    private final Setting<Color> shulkersColor = color("ShulkersColor", "The render color for shulkers", new Color(200, 0, 106));

    private static final Color FRIEND_COLOR = new Color(85, 255, 255);

    private final MaskTarget mask = new MaskTarget("shaders");
    private final PostShader shader = new PostShader("shaders");
    private final long startTime = System.currentTimeMillis();
    private int imageTextureId;
    private boolean imageLoaded;

    public Shaders() {
        super("Shaders", "Renders shaders over entities", Category.RENDER);
        INSTANCE = this;
        syncColor.setVisibility(v -> outline.getValue() != OutlineMode.Off);
        width.setVisibility(v -> outline.getValue() == OutlineMode.Custom);
        fastOutline.setVisibility(v -> outline.getValue() == OutlineMode.Custom);
        quality.setVisibility(v -> fastOutline.getValue() && outline.getValue() == OutlineMode.Custom);
        steps.setVisibility(v -> fastOutline.getValue() && outline.getValue() == OutlineMode.Custom);
        glow.setVisibility(v -> outline.getValue() == OutlineMode.Custom);
        inner.setVisibility(v -> glow.getValue() && outline.getValue() == OutlineMode.Custom);
        glowFactor.setVisibility(v -> glow.getValue() && outline.getValue() == OutlineMode.Custom);
        dotRadius.setVisibility(v -> dots.getValue());
        fillColor.setVisibility(v -> fill.getValue() == FillMode.GRADIENT);
        factor.setVisibility(v -> fill.getValue() == FillMode.GRADIENT || fill.getValue() == FillMode.RAINBOW);
        saturation.setVisibility(v -> fill.getValue() == FillMode.RAINBOW);
        brightness.setVisibility(v -> fill.getValue() == FillMode.RAINBOW);
        mix.setVisibility(v -> image.getValue());
        mixFactor.setVisibility(v -> mix.getValue() && image.getValue());
        selfColor.setVisibility(v -> self.getValue());
        playersColor.setVisibility(v -> players.getValue());
        monstersColor.setVisibility(v -> monsters.getValue());
        animalsColor.setVisibility(v -> animals.getValue());
        itemsColor.setVisibility(v -> items.getValue());
        crystalsColor.setVisibility(v -> crystals.getValue());
        projectilesColor.setVisibility(v -> projectiles.getValue());
        chestsColor.setVisibility(v -> chests.getValue());
        enderChestsColor.setVisibility(v -> enderChests.getValue());
        shulkersColor.setVisibility(v -> shulkers.getValue());
        image.setChangeCallback(() -> imageLoaded = false);
    }

    @Override
    public void onEnable() {
        imageLoaded = false;
    }

    // ------------------------------------------------------------------ targets
    public boolean isTarget(Entity entity) {
        if (entity instanceof PlayerEntity) {
            if (!players.getValue() && entity != mc.player) return false;
            if (entity == mc.player) return self.getValue() && !mc.options.getPerspective().isFirstPerson();
            return true;
        }
        return EntityKinds.isMonster(entity) && monsters.getValue()
                || EntityKinds.isAnimal(entity) && animals.getValue()
                || entity instanceof EndCrystalEntity && crystals.getValue()
                || entity instanceof ItemEntity && items.getValue()
                || (entity instanceof ExperienceBottleEntity || entity instanceof EnderPearlEntity) && projectiles.getValue();
    }

    private boolean inRange(Entity entity) {
        double max = renderDistance.getValue();
        return mc.player != null && mc.player.squaredDistanceTo(entity) <= max * max;
    }

    public Color colorFor(Entity entity) {
        if (entity instanceof PlayerEntity player) {
            if (player == mc.player) return selfColor.getValue();
            if (friendsColor.getValue() && Phantom.FRIEND_MANAGER.isFriend(player)) return FRIEND_COLOR;
            return playersColor.getValue();
        }
        if (EntityKinds.isMonster(entity)) return monstersColor.getValue();
        if (EntityKinds.isAnimal(entity)) return animalsColor.getValue();
        if (entity instanceof EndCrystalEntity) return crystalsColor.getValue();
        if (entity instanceof ItemEntity) return itemsColor.getValue();
        return projectilesColor.getValue();
    }

    private Color colorFor(BlockEntity blockEntity) {
        if (blockEntity instanceof ChestBlockEntity && chests.getValue()) return chestsColor.getValue();
        if (blockEntity instanceof EnderChestBlockEntity && enderChests.getValue()) return enderChestsColor.getValue();
        if (blockEntity instanceof ShulkerBoxBlockEntity && shulkers.getValue()) return shulkersColor.getValue();
        return null;
    }

    /** With Texture off the vanilla model of a target is not drawn, only the shader (MixinVisualsEntityRenderManager). */
    public static boolean hidesModel(Entity entity) {
        return INSTANCE != null && INSTANCE.isEnabled() && !INSTANCE.texture.getValue() && mc.player != null
                && INSTANCE.isTarget(entity) && INSTANCE.inRange(entity);
    }

    // ------------------------------------------------------------------ rendering
    @Override
    public void onRender3D(Render3DEvent event) {
        if (mc.world == null || mc.player == null || renderDistance.getValue() <= 0.0F) return;
        MatrixStack matrices = event.getMatrix();
        mask.begin();
        try {
            for (Entity entity : mc.world.getEntities()) {
                if (!isTarget(entity) || !inRange(entity)) continue;
                Color color = colorFor(entity);
                List<float[]> quads = EntityModels.capture(entity, event.getDelta());
                if (quads != null && !quads.isEmpty()) mask.quads(matrices, quads, color);
                else mask.box(matrices, EntityModels.lerpedBox(entity, event.getDelta()), color);
            }
            if (chests.getValue() || enderChests.getValue() || shulkers.getValue()) drawStorages(matrices);
        } finally {
            mask.end();
        }
        if (!mask.hasContent()) return;
        if (image.getValue() && !imageLoaded) loadImage();
        composite();
    }

    private void drawStorages(MatrixStack matrices) {
        int chunkRadius = (int) Math.ceil(renderDistance.getValue() / 16.0) + 1;
        ChunkPos center = mc.player.getChunkPos();
        double max = renderDistance.getValue();
        for (int cx = center.x - chunkRadius; cx <= center.x + chunkRadius; cx++) {
            for (int cz = center.z - chunkRadius; cz <= center.z + chunkRadius; cz++) {
                WorldChunk chunk = mc.world.getChunkManager().getWorldChunk(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                    Color color = colorFor(blockEntity);
                    if (color == null) continue;
                    BlockPos pos = blockEntity.getPos();
                    if (mc.player.squaredDistanceTo(pos.toCenterPos()) > max * max) continue;
                    VoxelShape shape = blockEntity.getCachedState().getOutlineShape(mc.world, pos);
                    Box box = shape.isEmpty() ? new Box(pos) : shape.getBoundingBox().offset(pos);
                    mask.box(matrices, box, color);
                }
            }
        }
    }

    /** The full-screen pass: outline / fill / glow / dots / image from the silhouettes. */
    private void composite() {
        int maskTexture = mask.textureId();
        float fbWidth = mc.getWindow().getFramebufferWidth();
        float fbHeight = mc.getWindow().getFramebufferHeight();
        float guiScale = (float) mc.getWindow().getScaleFactor();
        OutlineMode mode = outline.getValue();
        boolean custom = mode == OutlineMode.Custom;
        float outlineWidth = (custom ? width.getValue() : 1.5F) * guiScale;
        float time = (System.currentTimeMillis() - startTime) / 1000.0F * speed.getValue();
        shader.draw(s -> {
            s.texture("uMask", 0, maskTexture);
            s.texture("uImage", 1, imageTextureId);
            s.set("resolution", fbWidth, fbHeight);
            s.set("outlineOn", mode != OutlineMode.Off);
            s.set("radius", outlineWidth);
            s.set("fastOutline", custom && fastOutline.getValue());
            s.set("samples", quality.getValue());
            s.set("steps", steps.getValue());
            s.set("glow", custom && glow.getValue());
            s.set("inner", custom && inner.getValue());
            s.set("glowRadius", glowFactor.getValue());
            s.set("time", time);
            s.set("mode", fill.getValue().ordinal());
            s.set("syncColor", syncColor.getValue());
            s.set("dots", dots.getValue());
            s.set("dotRadius", (float) (dotRadius.getValue() * guiScale));
            s.set("color2", fillColor.getValue());
            s.set("factor", factor.getValue());
            s.set("saturation", saturation.getValue());
            s.set("brightness", brightness.getValue());
            s.set("image", image.getValue() && imageTextureId != 0);
            s.set("mixColor", mix.getValue());
            s.set("mixFactor", mixFactor.getValue());
            s.set("opacity", opacity.getValue());
        });
    }

    /** config/phantom/shader.png (or .jpg), else no image. */
    private void loadImage() {
        imageLoaded = true;
        imageTextureId = 0;
        Path dir = FabricLoader.getInstance().getConfigDir().resolve("phantom");
        for (String ext : new String[]{"png", "jpg"}) {
            Path file = dir.resolve("shader." + ext);
            if (!Files.exists(file)) continue;
            try (InputStream in = Files.newInputStream(file)) {
                NativeImage img = NativeImage.read(in);
                NativeImageBackedTexture tex = new NativeImageBackedTexture(() -> "phantom_shader_image", img);
                mc.getTextureManager().registerTexture(IMAGE_TEXTURE, tex);
                imageTextureId = ((GlTexture) tex.getGlTexture()).getGlId();
                return;
            } catch (Exception e) {
                Phantom.LOGGER.warn("Could not load the shader image {}", file, e);
            }
        }
    }
}
