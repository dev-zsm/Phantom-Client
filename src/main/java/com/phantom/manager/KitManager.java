package com.phantom.manager;

import com.phantom.util.FileUtil;
import com.phantom.util.traits.Util;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Inventory kits (item per inventory slot) saved with .kit, in config/phantom/kits/name.txt.
 * ChestStealer's KitMode refills the loaded kit's slots from chests.
 */
public class KitManager implements Util {
    private final Path folder = FabricLoader.getInstance().getConfigDir().resolve("phantom").resolve("kits");
    private final Map<Integer, Item> kit = new LinkedHashMap<>();
    private String kitName;

    /** Saves the current inventory (main + hotbar) as a kit and loads it. */
    public boolean save(String name) {
        if (mc.player == null) return false;
        StringBuilder out = new StringBuilder();
        kit.clear();
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = mc.player.getInventory().getStack(slot);
            if (stack.isEmpty()) continue;
            kit.put(slot, stack.getItem());
            out.append(slot).append('=').append(Registries.ITEM.getId(stack.getItem())).append('\n');
        }
        kitName = name;
        try {
            FileUtil.writeAtomic(file(name), out.toString());
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    public boolean load(String name) {
        Path file = file(name);
        if (!Files.exists(file)) return false;
        Map<Integer, Item> loaded = new LinkedHashMap<>();
        try {
            for (String line : Files.readAllLines(file)) {
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                try {
                    int slot = Integer.parseInt(line.substring(0, eq).trim());
                    Identifier id = Identifier.tryParse(line.substring(eq + 1).trim());
                    Item item = id == null ? Items.AIR : Registries.ITEM.get(id);
                    if (slot >= 0 && slot < 36 && item != Items.AIR) loaded.put(slot, item);
                } catch (NumberFormatException ignored) {
                    // skip a broken line
                }
            }
        } catch (IOException e) {
            return false;
        }
        kit.clear();
        kit.putAll(loaded);
        kitName = name;
        return true;
    }

    public void unload() {
        kit.clear();
        kitName = null;
    }

    public boolean hasKitLoaded() {
        return !kit.isEmpty();
    }

    public String getKitName() {
        return kitName;
    }

    /** Inventory slot (0-8 hotbar, 9-35 main) to the item that belongs there. */
    public Map<Integer, Item> getKitItems() {
        return Collections.unmodifiableMap(kit);
    }

    private Path file(String name) {
        return folder.resolve(name.replaceAll("[^A-Za-z0-9_-]", "_") + ".txt");
    }
}
