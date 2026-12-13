package com.phantom.dev;

import com.phantom.Phantom;
import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.Module;
import com.phantom.util.traits.Util;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.resource.featuretoggle.FeatureFlags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;
import net.minecraft.world.rule.GameRules;

import java.util.ArrayList;
import java.util.List;

/**
 * Dev-only: {@code gradlew runClient -PphaseTest="Base;Velocity;..."} makes a survival test world (cheats on),
 * stands in a 1x1 obsidian hole and pearl-phases with the Phase module
 * once per scenario. Each scenario (separated by ';', modules joined by '+', "Base" = nothing extra) is watched for
 * 8 seconds: standing still, then walking into the wall. Every server setback (position packet that is not the pearl
 * teleport) is counted and logged.
 */
public final class DevPhaseTest {
    private static final int WINDOW = 200;
    private static final DevPhaseTest LISTENER = new DevPhaseTest();

    private static int ticks;
    private static int stage;
    private static List<String> scenarios;
    private static int scenario = -1;
    private static int windowTick;
    private static int positionPackets;
    private static int setbacksStill;
    private static int setbacksWalk;
    private static int phasedTicks;
    private static int sentPosStill;
    private static int sentPosWalk;
    private static int sentLookStill;
    private static final List<String> results = new ArrayList<>();

    private DevPhaseTest() {
    }

    public static void register() {
        if (!FabricLoader.getInstance().isDevelopmentEnvironment()) return;
        String spec = System.getProperty("phantom.phaseTest", "");
        if (spec.isBlank()) return;
        scenarios = List.of(spec.split(";"));
        ClientTickEvents.END_CLIENT_TICK.register(DevPhaseTest::tick);
    }

    /** Lowest priority: only sees the packets that really leave (not cancelled by the PhaseGuard). */
    @Subscribe(priority = -1000)
    private void onSend(PacketEvent.Send event) {
        if (!(event.getPacket() instanceof net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket packet) || stage != 3) return;
        if (packet.changesPosition()) {
            if (windowTick >= 40 && windowTick < 120) sentPosStill++;
            else if (windowTick >= 120 && windowTick < 150) sentPosWalk++;
        } else if (packet.changesLook() && windowTick >= 40 && windowTick < 120) {
            sentLookStill++;
        }
    }

    @Subscribe
    private void onPacket(PacketEvent.Receive event) {
        if (event.getPacket() instanceof PlayerPositionLookS2CPacket packet) {
            positionPackets++;
            int n = positionPackets;
            int at = windowTick;
            MinecraftClient.getInstance().execute(() -> Phantom.LOGGER.info("[PhaseTest] position packet #{} at window tick {}: {}", n, at, packet.change().position()));
            // the first one after the throw is the pearl teleport itself
            if (n > 1) {
                if (at >= 120 && at < 150) setbacksWalk++;
                else setbacksStill++;
            }
        }
    }

    private static void tick(MinecraftClient mc) {
        ticks++;
        if (stage == 0) {
            if (mc.currentScreen instanceof TitleScreen && ticks > 40) {
                stage = 1;
                // the integrated server runs the same vanilla move checks ("moved wrongly", new block collisions)
                // for a survival player as a dedicated one
                String name = "phantom-phase-test-" + System.currentTimeMillis();
                LevelInfo info = new LevelInfo(name, GameMode.SURVIVAL, false, Difficulty.PEACEFUL, true,
                        new GameRules(FeatureFlags.VANILLA_FEATURES), DataConfiguration.SAFE_MODE);
                Phantom.LOGGER.info("[PhaseTest] creating world {}", name);
                mc.createIntegratedServerLoader().createAndStart(name, info, GeneratorOptions.createTestWorld(), WorldPresets::createTestOptions, mc.currentScreen);
            }
            return;
        }
        if (stage == 1) {
            if (mc.player == null || mc.world == null || mc.currentScreen != null) return;
            stage = 2;
            ticks = 0;
            Util.EVENT_BUS.register(LISTENER);
            Phantom.LOGGER.info("[PhaseTest] in world");
            return;
        }
        if (stage == 2) {
            if (ticks == 20) {
                for (Module m : Phantom.MODULE_MANAGER.getModules()) if (m.getCategory() != Module.Category.CLIENT && m.isEnabled()) m.disable();
                cmd(mc, "gamemode survival");
                cmd(mc, "effect give @s resistance infinite 255 true");
                cmd(mc, "effect give @s saturation infinite 255 true");
                cmd(mc, "fill -1 -61 -1 1 -58 1 obsidian");
                cmd(mc, "setblock 0 -60 0 air");
                cmd(mc, "setblock 0 -59 0 air");
                cmd(mc, "setblock 0 -58 0 air");
                cmd(mc, "clear @s");
                cmd(mc, "give @s ender_pearl 64");
                cmd(mc, "give @s crying_obsidian 64");
                cmd(mc, "give @s obsidian 64");
                cmd(mc, "give @s diamond_sword");
                cmd(mc, "gamerule doDaylightCycle false");
            }
            if (ticks == 40) {
                stage = 3;
                nextScenario(mc);
            }
            return;
        }
        if (stage != 3) return;
        windowTick++;
        String name = scenarios.get(scenario);
        if (windowTick == 20) {
            positionPackets = 0;
            setbacksStill = 0;
            setbacksWalk = 0;
            phasedTicks = 0;
            sentPosStill = 0;
            sentPosWalk = 0;
            sentLookStill = 0;
            setAntiRubberband(!modules(name).contains("NoGuard"));
            if (modules(name).contains("Open")) {
                // Christmas Gift modules: open ground (Disabler wants free space to the east) and their items
                cmd(mc, "tp @s 20.5 -60 0.5 0 0");
                cmd(mc, "clear @s");
                cmd(mc, "item replace entity @s hotbar.0 with shield");
                cmd(mc, "item replace entity @s hotbar.1 with trident[enchantments={\"riptide\":3}]");
                cmd(mc, "item replace entity @s hotbar.2 with water_bucket");
                cmd(mc, "item replace entity @s hotbar.3 with cobblestone 64");
                cmd(mc, "item replace entity @s hotbar.4 with mace");
                cmd(mc, "item replace entity @s armor.chest with elytra");
            }
            for (String module : modules(name)) if (!module.equals("NoGuard") && !module.equals("Open")) setModule(module, true);
            if (!modules(name).contains("Open")) setModule("Phase", true);
        }
        if (windowTick > 40 && phased(mc)) phasedTicks++;
        if (windowTick == 120) mc.options.forwardKey.setPressed(true);
        if (windowTick == 150) mc.options.forwardKey.setPressed(false);
        if (windowTick % 20 == 0 && windowTick > 20) {
            for (String module : modules(name)) {
                Phantom.MODULE_MANAGER.getModules().stream().filter(m -> m.getName().equalsIgnoreCase(module) && m.isEnabled()).findFirst()
                        .ifPresent(m -> Phantom.LOGGER.info("[PhaseTest] {} t={} status={}", m.getName(), windowTick, m.getDisplayInfo()));
            }
        }
        if (windowTick % 40 == 0) {
            Phantom.LOGGER.info("[PhaseTest] {} t={} pos=({}, {}, {}) phased={}", name, windowTick,
                    String.format("%.3f", mc.player.getX()), String.format("%.3f", mc.player.getY()), String.format("%.3f", mc.player.getZ()), phased(mc));
        }
        if (windowTick >= WINDOW) {
            for (String module : modules(name)) if (!module.equals("NoGuard") && !module.equals("Open")) setModule(module, false);
            setModule("Phase", false);
            String line = String.format("%s: setbacks still=%d walk=%d, phased %d/%d ticks, sent while still: %d position / %d look-only, position while walking: %d",
                    name, setbacksStill, setbacksWalk, phasedTicks, WINDOW - 40, sentPosStill, sentLookStill, sentPosWalk);
            results.add(line);
            Phantom.LOGGER.info("[PhaseTest] RESULT {}", line);
            nextScenario(mc);
        }
    }

    private static void nextScenario(MinecraftClient mc) {
        scenario++;
        windowTick = 0;
        if (scenario >= scenarios.size()) {
            stage = 4;
            for (String line : results) Phantom.LOGGER.info("[PhaseTest] SUMMARY {}", line);
            Phantom.LOGGER.info("[PhaseTest] done");
            mc.scheduleStop();
            return;
        }
        Phantom.LOGGER.info("[PhaseTest] scenario {}", scenarios.get(scenario));
        // back to the middle of the hole, looking at the wall
        cmd(mc, "tp @s 0.5 -60 0.5 0 0");
        cmd(mc, "item replace entity @s hotbar.0 with diamond_sword");
        cmd(mc, "item replace entity @s hotbar.1 with crying_obsidian 64");
        cmd(mc, "item replace entity @s hotbar.2 with obsidian 64");
        cmd(mc, "item replace entity @s hotbar.3 with ender_pearl 16");
        cmd(mc, "fill -1 -61 -1 1 -58 1 obsidian replace air");
        cmd(mc, "setblock 0 -60 0 air");
        cmd(mc, "setblock 0 -59 0 air");
        cmd(mc, "setblock 0 -58 0 air");
        cmd(mc, "kill @e[type=ender_pearl]");
    }

    private static List<String> modules(String scenario) {
        if (scenario.equalsIgnoreCase("Base")) return List.of();
        return List.of(scenario.split("\\+"));
    }

    private static boolean phased(MinecraftClient mc) {
        return mc.world.getBlockCollisions(mc.player, mc.player.getBoundingBox().contract(0.01)).iterator().hasNext();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void setAntiRubberband(boolean on) {
        Module phase = Phantom.MODULE_MANAGER.getModules().stream().filter(m -> m.getName().equals("Phase")).findFirst().orElseThrow();
        for (com.phantom.settings.Setting setting : phase.getSettings()) {
            if (setting.getName().equals("AntiRubberband")) setting.setValue(on);
        }
    }

    private static void setModule(String name, boolean on) {
        Module module = Phantom.MODULE_MANAGER.getModules().stream().filter(m -> m.getName().equalsIgnoreCase(name)).findFirst().orElse(null);
        if (module == null) {
            Phantom.LOGGER.warn("[PhaseTest] no module {}", name);
            return;
        }
        if (on && !module.isEnabled()) module.enable();
        if (!on && module.isEnabled()) module.disable();
    }

    private static void cmd(MinecraftClient mc, String command) {
        mc.player.networkHandler.sendChatCommand(command);
    }
}
