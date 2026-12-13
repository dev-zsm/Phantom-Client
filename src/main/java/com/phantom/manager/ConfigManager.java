package com.phantom.manager;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phantom.Phantom;
import com.phantom.gui.GuiScreen;
import com.phantom.gui.GuiTheme;
import com.phantom.hud.HudLayout;
import com.phantom.modules.Module;
import com.phantom.settings.Bind;
import com.phantom.settings.BindSetting;
import com.phantom.settings.BooleanSetting;
import com.phantom.settings.CategorySetting;
import com.phantom.settings.ColorSetting;
import com.phantom.settings.EnumSetting;
import com.phantom.settings.RegistrySetSetting;
import com.phantom.settings.KeySetting;
import com.phantom.settings.ModeSetting;
import com.phantom.settings.ModuleBindSetting;
import com.phantom.settings.NumberSetting;
import com.phantom.settings.Setting;
import com.phantom.settings.StringSetting;
import com.phantom.util.FileUtil;
import net.fabricmc.loader.api.FabricLoader;

import java.awt.Color;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Saves which modules are on and every setting value to config/phantom/config.json, and loads them at startup.
 * Module keybinds stay in binds.txt (see ModuleManager).
 */
public class ConfigManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file = FabricLoader.getInstance().getConfigDir().resolve("phantom").resolve("config.json");
    private String lastSaved = "";
    /** Nothing is written before the saved config was read, or a save would replace it with defaults. */
    private boolean loaded;

    /** Client-wide state that does not belong to a module. "$" can't start a module name, so it never collides. */
    private static final String CLIENT_KEY = "$client";
    /**
     * Version of the Render modules. Settings saved by older visuals (some had the same module names) are not applied
     * to the current ones: they start from their own defaults once, then are saved with this marker.
     */
    private static final String VISUALS_VERSION = "hachimi-1";

    /** Applies the saved settings first, then turns the saved modules on or off (so onEnable sees the settings). */
    public synchronized void load() {
        loaded = true;
        if (!Files.exists(file)) return;
        JsonObject root;
        String raw;
        try {
            raw = Files.readString(file);
            root = JsonParser.parseString(raw).getAsJsonObject();
        } catch (Exception e) {
            Phantom.LOGGER.error("Could not read {}, keeping default settings", file, e);
            backupBrokenFile();
            return;
        }

        apply(root);
        // compared with the file as it is on disk, so settings added since it was written get saved too
        lastSaved = raw;
    }

    /** Applies a parsed config (the main file or a saved profile). */
    private void apply(JsonObject root) {
        boolean sameVisuals = root.get(CLIENT_KEY) instanceof JsonObject marker && marker.has("visuals")
                && VISUALS_VERSION.equals(marker.get("visuals").getAsString());
        for (Module module : Phantom.MODULE_MANAGER.getModules()) {
            if (!(root.get(module.getName()) instanceof JsonObject saved)) continue;
            if (!sameVisuals && module.getCategory() == Module.Category.RENDER) continue;
            if (saved.get("settings") instanceof JsonObject settings) {
                for (Setting<?> setting : module.getSettings()) {
                    JsonElement value = settings.get(key(setting));
                    if (value == null) continue;
                    try {
                        read(setting, value);
                    } catch (Exception e) {
                        Phantom.LOGGER.warn("Skipping bad saved value for {} > {}", module.getName(), setting.getName());
                    }
                }
            }
        }

        for (Module module : Phantom.MODULE_MANAGER.getModules()) {
            if (!(root.get(module.getName()) instanceof JsonObject saved) || !saved.has("enabled")) continue;
            if (!sameVisuals && module.getCategory() == Module.Category.RENDER) continue;
            boolean enabled = saved.get("enabled").getAsBoolean();
            try {
                if (enabled && !module.isEnabled()) module.enable();
                else if (!enabled && module.isEnabled() && module.isBindable()) module.disable();
            } catch (Exception e) {
                Phantom.LOGGER.error("Could not restore {}", module.getName(), e);
            }
        }

        // the kit ChestStealer refills (.kit load), so it survives a restart
        if (root.get(CLIENT_KEY) instanceof JsonObject client && client.get("gui") instanceof JsonObject guiLayout) {
            GuiScreen.loadLayout(guiLayout);
        }
        if (root.get(CLIENT_KEY) instanceof JsonObject client) {
            if (client.get("theme") instanceof JsonObject theme) GuiTheme.fromJson(theme);
            if (client.get("hud") instanceof JsonObject hud) HudLayout.fromJson(hud);
        }
        if (root.get(CLIENT_KEY) instanceof JsonObject client && Phantom.KIT_MANAGER != null) {
            JsonElement kit = client.get("kit");
            if (kit != null && kit.isJsonPrimitive() && !Phantom.KIT_MANAGER.load(kit.getAsString())) {
                Phantom.LOGGER.warn("Saved kit {} no longer exists", kit.getAsString());
            }
        }
    }

    // ------------------------------------------------------------------ named configs (the "Config" tab)
    private Path profileDir() {
        return file.resolveSibling("configs");
    }

    private static String clean(String name) {
        if (name == null) return null;
        String cleaned = name.replaceAll("[^A-Za-z0-9_\\- ]", "").trim();
        return cleaned.isEmpty() ? null : cleaned;
    }

    public synchronized List<String> listProfiles() {
        List<String> names = new ArrayList<>();
        try (var stream = Files.exists(profileDir()) ? Files.list(profileDir()) : java.util.stream.Stream.<Path>empty()) {
            stream.map(p -> p.getFileName().toString())
                    .filter(n -> n.endsWith(".json"))
                    .map(n -> n.substring(0, n.length() - 5))
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .forEach(names::add);
        } catch (IOException ignored) {
            // empty list
        }
        return names;
    }

    public synchronized boolean saveProfile(String name) {
        String clean = clean(name);
        if (clean == null || Phantom.MODULE_MANAGER == null) return false;
        try {
            FileUtil.writeAtomic(profileDir().resolve(clean + ".json"), GSON.toJson(serialize()));
            return true;
        } catch (Exception e) {
            Phantom.LOGGER.error("Could not save the config {}", clean, e);
            return false;
        }
    }

    public synchronized boolean loadProfile(String name) {
        String clean = clean(name);
        if (clean == null) return false;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(profileDir().resolve(clean + ".json"))).getAsJsonObject();
            apply(root);
            save();
            return true;
        } catch (Exception e) {
            Phantom.LOGGER.error("Could not load the config {}", clean, e);
            return false;
        }
    }

    public synchronized boolean deleteProfile(String name) {
        String clean = clean(name);
        if (clean == null) return false;
        try {
            return Files.deleteIfExists(profileDir().resolve(clean + ".json"));
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Writes the config if anything changed since the last save.
     * Synchronized: the shutdown hook can call it from another thread while the game thread also saves.
     */
    public synchronized void save() {
        if (!loaded || Phantom.MODULE_MANAGER == null) return;
        String json;
        try {
            json = GSON.toJson(serialize());
        } catch (Exception e) {
            // a module being edited at that exact moment: the next save will catch it
            Phantom.LOGGER.warn("Could not serialize the config, skipping this save", e);
            return;
        }
        if (json.equals(lastSaved)) return;
        try {
            FileUtil.writeAtomic(file, json);
            lastSaved = json;
        } catch (IOException e) {
            Phantom.LOGGER.error("Could not save {}", file, e);
        }
    }

    private JsonObject serialize() {
        JsonObject root = new JsonObject();
        for (Module module : Phantom.MODULE_MANAGER.getModules()) {
            JsonObject saved = new JsonObject();
            saved.addProperty("enabled", module.isEnabled());
            JsonObject settings = new JsonObject();
            for (Setting<?> setting : module.getSettings()) {
                JsonElement value = write(setting);
                if (value != null) settings.add(key(setting), value);
            }
            saved.add("settings", settings);
            root.add(module.getName(), saved);
        }

        JsonObject client = new JsonObject();
        if (Phantom.KIT_MANAGER != null && Phantom.KIT_MANAGER.getKitName() != null) {
            client.addProperty("kit", Phantom.KIT_MANAGER.getKitName());
        }
        // ClickGUI column positions / folds
        JsonObject guiLayout = GuiScreen.saveLayout();
        if (guiLayout != null) client.add("gui", guiLayout);
        client.add("theme", GuiTheme.toJson());
        client.addProperty("visuals", VISUALS_VERSION);
        client.add("hud", HudLayout.toJson());
        root.add(CLIENT_KEY, client);
        return root;
    }

    /** Settings on a page are keyed "Page/Name" so two pages can reuse a name. */
    private static String key(Setting<?> setting) {
        return setting.getPage() == null ? setting.getConfigName() : setting.getPage() + "/" + setting.getConfigName();
    }

    private static JsonElement write(Setting<?> setting) {
        // the Bind row mirrors binds.txt and page headers are only GUI state
        if (setting instanceof ModuleBindSetting || setting instanceof CategorySetting || setting.isExcludedFromConfig()) return null;
        if (setting instanceof RegistrySetSetting<?> s) {
            com.google.gson.JsonArray ids = new com.google.gson.JsonArray();
            for (Object entry : s.getValue()) {
                String id = ((RegistrySetSetting<Object>) s).idOf(entry);
                if (id != null) ids.add(id);
            }
            return ids;
        }
        if (setting instanceof BooleanSetting s) return GSON.toJsonTree(s.getValue());
        if (setting instanceof NumberSetting<?> s) return GSON.toJsonTree(s.getValue());
        if (setting instanceof EnumSetting<?> s) return GSON.toJsonTree(s.getValue().name());
        if (setting instanceof ModeSetting s) return GSON.toJsonTree(s.getValue());
        if (setting instanceof StringSetting s) return GSON.toJsonTree(s.getValue());
        if (setting instanceof KeySetting s) return GSON.toJsonTree(s.getValue().getKey());
        if (setting instanceof BindSetting s) return GSON.toJsonTree(s.getValue());
        if (setting instanceof ColorSetting s) {
            JsonObject color = new JsonObject();
            color.addProperty("argb", s.getBaseColor().getRGB());
            color.addProperty("rainbow", s.isRainbow());
            color.addProperty("sync", s.isSynced());
            return color;
        }
        return null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void read(Setting<?> setting, JsonElement value) {
        if (setting instanceof ModuleBindSetting || setting instanceof CategorySetting || setting.isExcludedFromConfig()) return;
        if (setting instanceof RegistrySetSetting s && value.isJsonArray()) {
            java.util.Set<Object> entries = (java.util.Set<Object>) s.getValue();
            entries.clear();
            for (JsonElement id : value.getAsJsonArray()) {
                Object entry = s.parseEntry(id.getAsString());
                if (entry != null) entries.add(entry);
            }
            s.runChangeCallback();
        } else if (setting instanceof BooleanSetting s) {
            s.setValue(value.getAsBoolean());
        } else if (setting instanceof NumberSetting s) {
            s.setValue(value.getAsDouble()); // clamps and converts to the setting's own number type
        } else if (setting instanceof EnumSetting s) {
            String name = value.getAsString();
            for (Object constant : ((Enum<?>) s.getValue()).getDeclaringClass().getEnumConstants()) {
                if (((Enum<?>) constant).name().equalsIgnoreCase(name)) {
                    s.setValue((Enum) constant);
                    break;
                }
            }
        } else if (setting instanceof ModeSetting s) {
            s.setValue(value.getAsString());
        } else if (setting instanceof StringSetting s) {
            s.setValue(value.getAsString());
        } else if (setting instanceof KeySetting s) {
            s.setValue(new Bind(value.getAsInt()));
        } else if (setting instanceof BindSetting s) {
            s.setValue(value.getAsInt());
        } else if (setting instanceof ColorSetting s && value instanceof JsonObject color) {
            if (color.has("argb")) s.setColor(new Color(color.get("argb").getAsInt(), true));
            if (color.has("rainbow")) s.setRainbow(color.get("rainbow").getAsBoolean());
            if (color.has("sync")) s.setSynced(color.get("sync").getAsBoolean());
        }
    }

    private void backupBrokenFile() {
        try {
            Files.copy(file, file.resolveSibling("config.json.broken"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
            // nothing more we can do
        }
    }
}
