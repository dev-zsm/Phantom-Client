package com.phantom.util;

import com.phantom.Phantom;
import com.phantom.commands.CommandManager;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.resource.Resource;
import net.minecraft.resource.ResourcePackManager;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Custom item / block textures. Redrawn textures are written into a generated resource pack
 * (resourcepacks/PhantomTextures), which is enabled and reloaded automatically.
 */
public final class CustomTextures {
    public static final String PACK_NAME = "PhantomTextures";
    /** Resource pack format of Minecraft 1.21.11. */
    private static final int PACK_FORMAT = 75;

    public record Target(Identifier id, int w, int h, int[] pixels) {
    }

    private CustomTextures() {
    }

    private static MinecraftClient mc() {
        return MinecraftClient.getInstance();
    }

    public static Path packDir() {
        return FabricLoader.getInstance().getGameDir().resolve("resourcepacks").resolve(PACK_NAME);
    }

    private static Identifier[] candidates(Identifier registryId, boolean preferBlock) {
        Identifier item = Identifier.of(registryId.getNamespace(), "textures/item/" + registryId.getPath() + ".png");
        Identifier block = Identifier.of(registryId.getNamespace(), "textures/block/" + registryId.getPath() + ".png");
        return preferBlock ? new Identifier[] {block, item} : new Identifier[] {item, block};
    }

    private static Path file(Identifier texture) {
        return packDir().resolve("assets").resolve(texture.getNamespace()).resolve(texture.getPath());
    }

    /** The current texture of an item / block (vanilla or already customized), or a blank 16x16 canvas. */
    public static Target resolve(Identifier registryId, boolean preferBlock) {
        Identifier[] candidates = candidates(registryId, preferBlock);
        for (Identifier id : candidates) {
            Optional<Resource> resource = mc().getResourceManager().getResource(id);
            if (resource.isEmpty()) continue;
            try (InputStream in = resource.get().getInputStream()) {
                BufferedImage image = ImageIO.read(in);
                if (image == null) continue;
                int w = image.getWidth(), h = image.getHeight();
                return new Target(id, w, h, image.getRGB(0, 0, w, h, null, 0, w));
            } catch (IOException ignored) {
                // try the next candidate
            }
        }
        return new Target(candidates[0], 16, 16, new int[256]);
    }

    public static boolean has(Identifier registryId) {
        for (Identifier id : candidates(registryId, false)) if (Files.exists(file(id))) return true;
        return false;
    }

    public static void save(Identifier texture, BufferedImage image) {
        try {
            ensurePack();
            Path target = file(texture);
            Files.createDirectories(target.getParent());
            ImageIO.write(image, "png", target.toFile());
            apply();
        } catch (IOException e) {
            Phantom.LOGGER.error("Could not save the custom texture {}", texture, e);
        }
    }

    public static void remove(Identifier registryId) {
        for (Identifier id : candidates(registryId, false)) {
            try {
                Files.deleteIfExists(file(id));
            } catch (IOException ignored) {
                // nothing more to do
            }
        }
        apply();
    }

    public static void removeAll() {
        Path assets = packDir().resolve("assets");
        if (Files.exists(assets)) {
            try (Stream<Path> walk = Files.walk(assets)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (IOException ignored) {
                // partial cleanup is fine
            }
        }
        apply();
    }

    private static void ensurePack() throws IOException {
        Path meta = packDir().resolve("pack.mcmeta");
        if (Files.exists(meta)) return;
        Files.createDirectories(packDir());
        Files.writeString(meta, "{\"pack\":{\"pack_format\":" + PACK_FORMAT + ",\"description\":\"Phantom custom textures\"}}");
    }

    /** Makes sure the pack is enabled, then reloads the resources so the change shows up. */
    public static void apply() {
        MinecraftClient mc = mc();
        ResourcePackManager manager = mc.getResourcePackManager();
        manager.scanPacks();
        String id = "file/" + PACK_NAME;
        if (manager.getEnabledIds().contains(id)) {
            mc.reloadResources();
        } else if (manager.enable(id)) {
            mc.options.refreshResourcePacks(manager); // saves options.txt and reloads
        } else {
            CommandManager.print(Text.literal("Enable the \"" + PACK_NAME + "\" pack in Options > Resource Packs."));
        }
    }
}
