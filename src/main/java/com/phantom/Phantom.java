package com.phantom;

import com.phantom.account.AccountManager;
import com.phantom.commands.CommandManager;
import com.phantom.gui.AccountsScreen;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import com.phantom.friends.FriendManager;
import com.phantom.modules.impl.client.ClickGuiModule;
import com.phantom.manager.ColorManager;
import com.phantom.manager.ConfigManager;
import com.phantom.manager.KitManager;
import com.phantom.manager.PlacementManager;
import com.phantom.manager.PopManager;
import com.phantom.manager.WaypointManager;
import com.phantom.manager.RotationManager;
import com.phantom.manager.SwapManager;
import com.phantom.manager.TPSCounterService;
import com.phantom.modules.ModuleManager;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.glfw.GLFW;

/** Entry point of the client. */
public class Phantom implements ClientModInitializer {
    public static final String MOD_ID = "phantom";
    public static final String NAME = "Phantom";
    public static final Logger LOGGER = LogManager.getLogger(NAME);

    /** Key that opens / closes the ClickGUI. Default Right Shift, changeable in Options > Controls > Phantom. */
    public static final KeyBinding GUI_KEY = new KeyBinding("key.phantom.gui", InputUtil.Type.KEYSYM,
            GLFW.GLFW_KEY_RIGHT_SHIFT, KeyBinding.Category.create(Identifier.of(MOD_ID, "phantom")));

    public static FriendManager FRIEND_MANAGER;
    public static ColorManager COLOR_MANAGER;
    public static RotationManager ROTATION_MANAGER;
    public static SwapManager SWAP_MANAGER;
    public static PlacementManager PLACEMENT_MANAGER;
    public static TPSCounterService TPS_COUNTER;
    public static PopManager POP_MANAGER;
    public static WaypointManager WAYPOINT_MANAGER;
    public static KitManager KIT_MANAGER;
    public static ConfigManager CONFIG_MANAGER;
    public static ModuleManager MODULE_MANAGER;
    public static CommandManager COMMAND_MANAGER;
    public static AccountManager ACCOUNT_MANAGER;

    private int autosaveTicks;
    private boolean wasFocused = true;

    @Override
    public void onInitializeClient() {
        KeyBindingHelper.registerKeyBinding(GUI_KEY);
        FRIEND_MANAGER = new FriendManager();
        COLOR_MANAGER = new ColorManager();
        ROTATION_MANAGER = new RotationManager();
        SWAP_MANAGER = new SwapManager();
        PLACEMENT_MANAGER = new PlacementManager();
        TPS_COUNTER = new TPSCounterService();
        ROTATION_MANAGER.init();
        SWAP_MANAGER.init();
        TPS_COUNTER.init();
        POP_MANAGER = new PopManager();
        POP_MANAGER.init();
        WAYPOINT_MANAGER = new WaypointManager();
        KIT_MANAGER = new KitManager();
        MODULE_MANAGER = new ModuleManager();
        COMMAND_MANAGER = new CommandManager();
        CONFIG_MANAGER = new ConfigManager();
        // load once the game is fully started (textures / resources exist for modules like Glint and Xray)
        ClientLifecycleEvents.CLIENT_STARTED.register(mc -> CONFIG_MANAGER.load());

        // ---- everything that should save the client ----
        // normal quit (Quit Game, window X, Alt+F4)
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> saveAll());
        // leaving / kicked from a server, AutoLog
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> saveAll());
        // crash, System.exit, console Ctrl+C, Windows shutdown/logoff: CLIENT_STOPPING never runs there
        Runtime.getRuntime().addShutdownHook(new Thread(Phantom::saveAll, "Phantom-ShutdownSave"));

        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
        com.phantom.util.PhaseGuard.init();
        com.phantom.addon.christmasgift.ChristmasGiftAddon.init();
        com.phantom.dev.DevVisualsTest.register();
        com.phantom.dev.DevPhaseTest.register(); // dev-only checks (runClient -PmixinAudit / -PvisualTest)

        // Account manager: "Comptes" button on the title screen and the multiplayer screen
        ACCOUNT_MANAGER = new AccountManager();
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (screen instanceof TitleScreen || screen instanceof MultiplayerScreen) {
                Screens.getButtons(screen).add(ButtonWidget.builder(Text.literal("Comptes"),
                        button -> client.setScreen(new AccountsScreen(screen))).dimensions(scaledWidth - 78, 4, 74, 20).build());
            }
            // ClickGUI from the main menu (no world needed, Esc returns to the menu)
            if (screen instanceof TitleScreen) {
                Screens.getButtons(screen).add(ButtonWidget.builder(Text.literal("Phantom"),
                        button -> ClickGuiModule.getInstance().openGui(screen)).dimensions(6, 4, 80, 20).build());
            }
        });
    }

    /**
     * Saves every part of the client: modules + settings + loaded kit (config.json) and keybinds (binds.txt).
     * Friends, waypoints and kits are already written the moment they change.
     * Safe to call from any thread and as often as wanted: files are only rewritten when something changed.
     */
    public static void saveAll() {
        try {
            if (MODULE_MANAGER != null) MODULE_MANAGER.saveBinds();
        } catch (Throwable t) {
            LOGGER.error("Could not save the keybinds", t);
        }
        try {
            if (CONFIG_MANAGER != null) CONFIG_MANAGER.save();
        } catch (Throwable t) {
            LOGGER.error("Could not save the config", t);
        }
    }

    private void onTick(MinecraftClient mc) {
        // autosave every 5 seconds (only writes when something changed), so even a killed game loses little
        if (++autosaveTicks >= 100) {
            autosaveTicks = 0;
            saveAll();
        }

        // alt-tab out of the game: save right away, the game may be closed from the taskbar / task manager next
        boolean focused = mc.isWindowFocused();
        if (wasFocused && !focused) saveAll();
        wasFocused = focused;

        while (GUI_KEY.wasPressed()) {
            if (mc.currentScreen == null && mc.world != null) ClickGuiModule.getInstance().openGui();
        }

        MODULE_MANAGER.onTick(mc);
    }
}
