package com.phantom.modules;

import com.phantom.event.impl.render.Render2DEvent;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.impl.client.TargetsModule;
import com.phantom.modules.impl.client.ClickGuiModule;
import com.phantom.modules.impl.client.CapeModule;
import com.phantom.modules.impl.client.NotifierModule;
import com.phantom.modules.impl.client.DiscordRpcModule;
import com.phantom.modules.impl.client.HUDModule;
import com.phantom.modules.impl.client.IrcModule;
import com.phantom.modules.impl.client.PacketLimiterModule;
import com.phantom.modules.impl.combat.AntiPhaseModule;
import com.phantom.modules.impl.combat.LogoutTrapModule;
import com.phantom.modules.impl.combat.AutoAnchorModule;
import com.phantom.modules.impl.combat.AutoCrystalModule;
import com.phantom.modules.impl.combat.AutoLogModule;
import com.phantom.modules.impl.combat.AutoMaceModule;
import com.phantom.modules.impl.combat.AutoMineModule;
import com.phantom.modules.impl.combat.FeetPlaceBreakerModule;
import com.phantom.modules.impl.combat.AutoSwordModule;
import com.phantom.modules.impl.combat.AutoTrapModule;
import com.phantom.modules.impl.combat.KeyPotionModule;
import com.phantom.modules.impl.combat.MaceSpoofModule;
import com.phantom.modules.impl.combat.OffhandModule;
import com.phantom.modules.impl.combat.PearlBlockerModule;
import com.phantom.modules.impl.combat.PhaseModule;
import com.phantom.modules.impl.combat.PistonCrystalModule;
import com.phantom.modules.impl.combat.PusherModule;
import com.phantom.modules.impl.combat.SurroundModule;
import com.phantom.modules.impl.misc.ChestStealerModule;
import com.phantom.modules.impl.misc.ChestSwapModule;
import com.phantom.modules.impl.misc.NoRotateModule;
import com.phantom.modules.impl.movement.FakeFlyModule;
import com.phantom.modules.impl.movement.SprintModule;
import com.phantom.modules.impl.movement.VelocityModule;
import com.phantom.modules.impl.world.SpeedMineModule;
import com.phantom.modules.impl.render.AmbienceModule;
import com.phantom.modules.impl.render.Chams;
import com.phantom.modules.impl.render.Glint;
import com.phantom.modules.impl.render.CrystalEffect;
import com.phantom.modules.impl.render.KillEffects;
import com.phantom.modules.impl.render.MaceEffect;
import com.phantom.modules.impl.render.NameTagsModule;
import com.phantom.modules.impl.render.NoRenderModule;
import com.phantom.modules.impl.render.TracersModule;
import com.phantom.modules.impl.render.PopChams;
import com.phantom.modules.impl.render.Shaders;
import com.phantom.modules.impl.render.Skybox;
import com.phantom.modules.impl.world.SpeedMineLegacyModule;
import com.phantom.settings.CategorySetting;
import com.phantom.settings.Setting;
import com.phantom.util.FileUtil;
import com.phantom.util.traits.Util;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Holds every module, ticks the enabled ones and handles their keybinds. */
public class ModuleManager {
    private final List<Module> modules = new ArrayList<>();
    private final Map<Module, Boolean> bindStates = new HashMap<>();
    private final Path bindFile = FabricLoader.getInstance().getConfigDir().resolve("phantom").resolve("binds.txt");
    private final Map<Class<?>, Object> interfaceCache = new HashMap<>();
    private final Map<Class<?>, Module> classCache = new HashMap<>();
    /** Set first thing in the constructor, so modules built later can already look up the ones built before. */
    public static ModuleManager INSTANCE;

    public ModuleManager() {
        INSTANCE = this;
        // ------------------------------------------------------------------
        // Register your modules here, for example:
        //     register(new SprintModule());
        // The ClickGUI builds itself from this list: nothing else to do.
        // ------------------------------------------------------------------

        // client
        register(new ClickGuiModule());
        CapeModule cape = new CapeModule();
        register(cape);
        cape.enable(); // on by default, like Mio / Future capes (the saved config still wins)
        register(new NotifierModule());
        DiscordRpcModule discordRpc = new DiscordRpcModule();
        register(discordRpc);
        discordRpc.enable();
        register(new IrcModule());
        PacketLimiterModule packetLimiter = new PacketLimiterModule();
        register(packetLimiter);
        packetLimiter.enable();
        HUDModule hud = new HUDModule();
        register(hud);
        hud.enable();
        // combat (ported from Pagon)
        register(new AutoCrystalModule());
        register(new AutoAnchorModule());
        register(new AutoMaceModule());
        register(new MaceSpoofModule());
        register(new AutoSwordModule());
        register(new AutoTrapModule());
        register(new SurroundModule());
        register(new PistonCrystalModule());
        register(new PusherModule());
        register(new AutoMineModule());
        register(new FeetPlaceBreakerModule());
        register(new OffhandModule());
        register(new KeyPotionModule());
        register(new PearlBlockerModule());
        register(new PhaseModule());
        register(new AntiPhaseModule());
        register(new LogoutTrapModule());
        register(new com.phantom.modules.impl.player.AntiCrystalModule());
        // Christmas Gift (crabs3 & victor): needs ViaFabricPlus set to 1.20.5
        register(new com.phantom.addon.christmasgift.modules.TridentFly());
        register(new com.phantom.addon.christmasgift.modules.Disabler());
        register(new com.phantom.addon.christmasgift.modules.MaceKill());
        register(new AutoLogModule());
        // needed by the combat modules
        register(new FakeFlyModule());
        register(new VelocityModule());
        register(new SprintModule());
        register(new SpeedMineModule());
        register(new SpeedMineLegacyModule());
        register(new TargetsModule());
        // misc (ported from Hachimi)
        register(new ChestStealerModule());
        register(new ChestSwapModule());
        register(new NoRotateModule());
        // visuals (Hachimi): see modules/impl/render
        register(new AmbienceModule()); // kept from v3.4
        register(new Chams());
        register(new Glint());
        register(new KillEffects());
        register(new PopChams());
        register(new Shaders());
        register(new Skybox());
        register(new MaceEffect());
        register(new CrystalEffect());
        register(new NameTagsModule());
        register(new NoRenderModule());
        register(new TracersModule());

        loadBinds(); // after every module is registered

        Util.EVENT_BUS.register(this);
        for (Module module : modules) module.onLoad();
    }

    // ------------------------------------------------------------ module binds

    /** What binds.txt holds right now, so saving again with nothing changed doesn't touch the disk. */
    private String lastSavedBinds;

    /** Saved in config/phantom/binds.txt, one "ModuleName=key" per line (key > 0, mouse button < 0). */
    public synchronized void saveBinds() {
        StringBuilder out = new StringBuilder();
        for (Module module : modules) {
            if (module.isBindable() && module.getBind() != 0) {
                out.append(module.getName()).append("=").append(module.getBind()).append("\n");
            }
        }

        String content = out.toString();
        if (content.equals(lastSavedBinds)) return;
        try {
            FileUtil.writeAtomic(bindFile, content);
            lastSavedBinds = content;
        } catch (IOException ignored) {
            // not fatal: the binds are simply not saved
        }
    }

    public void loadBinds() {
        if (!Files.exists(bindFile)) return;

        try {
            List<String> lines = Files.readAllLines(bindFile);
            lastSavedBinds = lines.isEmpty() ? "" : String.join("\n", lines) + "\n";
            for (String line : lines) {
                int eq = line.indexOf('=');
                if (eq <= 0) continue;

                String name = line.substring(0, eq).trim();
                int key;
                try {
                    key = Integer.parseInt(line.substring(eq + 1).trim());
                } catch (NumberFormatException e) {
                    continue;
                }

                for (Module module : modules) {
                    if (module.isBindable() && module.getName().equalsIgnoreCase(name)) module.setBindSilently(key);
                }
            }
        } catch (IOException ignored) {
            // unreadable file: keep the default (no binds)
        }
    }


    public void register(Module module) {
        buildPages(module);
        modules.add(module);
        interfaceCache.clear();
        classCache.clear();
    }

    /** Puts settings that called setPage(...) under one foldable header per page, in order of first use. */
    private static void buildPages(Module module) {
        Map<String, List<Setting<?>>> pages = new LinkedHashMap<>();
        List<Setting<?>> loose = new ArrayList<>();
        for (Setting<?> setting : module.getSettings()) {
            if (setting.getPage() == null) loose.add(setting);
            else pages.computeIfAbsent(setting.getPage(), page -> new ArrayList<>()).add(setting);
        }
        if (pages.isEmpty()) return;

        List<Setting<?>> ordered = new ArrayList<>(loose);
        for (Map.Entry<String, List<Setting<?>>> page : pages.entrySet()) {
            CategorySetting header = new CategorySetting(page.getKey(), "");
            ordered.add(header);
            for (Setting<?> setting : page.getValue()) {
                setting.setPageHeader(header);
                ordered.add(setting);
            }
        }
        module.getSettings().clear();
        module.getSettings().addAll(ordered);
    }

    public List<Module> getModules() {
        return modules;
    }

    public List<Module> getModules(Module.Category category) {
        List<Module> result = new ArrayList<>();
        for (Module module : modules) if (module.getCategory() == category) result.add(module);
        return result;
    }

    @SuppressWarnings("unchecked")
    public <T extends Module> T getModule(Class<T> type) {
        Module cached = classCache.get(type);
        if (cached != null) return (T) cached;
        for (Module module : modules) {
            if (type.isInstance(module)) {
                classCache.put(type, module);
                return (T) module;
            }
        }
        return null;
    }

    public <T extends Module> T getModuleByClass(Class<T> type) {
        return getModule(type);
    }

    /** First module implementing the interface (e.g. FakeFlyApi), or null. */
    @SuppressWarnings("unchecked")
    public <T> T getModuleByInterface(Class<T> type) {
        Object cached = interfaceCache.get(type);
        if (cached != null) return (T) cached;
        for (Module module : modules) {
            if (type.isInstance(module)) {
                interfaceCache.put(type, module);
                return (T) module;
            }
        }
        return null;
    }

    public void onTick(MinecraftClient mc) {
        if (mc.getWindow() == null) return;
        long window = mc.getWindow().getHandle();

        for (Module module : modules) {
            int bind = module.getBind();
            if (bind != 0) {
                boolean down = bind > 0
                        ? GLFW.glfwGetKey(window, bind) == GLFW.GLFW_PRESS
                        : GLFW.glfwGetMouseButton(window, -bind - 1) == GLFW.GLFW_PRESS;
                boolean was = bindStates.getOrDefault(module, false);
                if (down && !was && mc.currentScreen == null) module.toggle();
                bindStates.put(module, down);
            }

            if (module.isToggled() && mc.world != null && mc.player != null) module.onTick();
        }
    }

    @Subscribe
    public void onRender3D(Render3DEvent event) {
        if (Module.nullCheck()) return;
        for (Module module : modules) if (module.isEnabled()) module.onRender3D(event);
    }

    @Subscribe
    public void onRender2D(Render2DEvent event) {
        if (Module.nullCheck()) return;
        for (Module module : modules) if (module.isEnabled()) module.onRender2D(event);
    }
}
