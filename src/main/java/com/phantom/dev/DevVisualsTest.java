package com.phantom.dev;

import com.phantom.Phantom;
import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.resource.featuretoggle.FeatureFlags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;
import net.minecraft.world.rule.GameRules;

import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Dev-only checks, nothing happens in a normal game:
 * <ul>
 *   <li>{@code gradlew runClient -PmixinAudit=true}: applies every mixin at start (a broken injection shows up at once)</li>
 *   <li>{@code gradlew runClient -PvisualTest=true}: flat test world, the visuals turned on step by step,
 *   screenshots in run/screenshots, then quits</li>
 * </ul>
 */
public final class DevVisualsTest {
    private static int ticks;
    private static int stage;
    private static boolean maceHit;
    private static final Map<Integer, Consumer<MinecraftClient>> STEPS = new TreeMap<>();

    private DevVisualsTest() {
    }

    public static void register() {
        if (!FabricLoader.getInstance().isDevelopmentEnvironment()) return;
        if (Boolean.getBoolean("phantom.mixinAudit")) {
            ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
                Phantom.LOGGER.info("Mixin audit: applying every mixin...");
                org.spongepowered.asm.mixin.MixinEnvironment.getCurrentEnvironment().audit();
                Phantom.LOGGER.info("Mixin audit done");
            });
        }
        if (!Boolean.getBoolean("phantom.visualTest")) return;
        script();
        ClientTickEvents.END_CLIENT_TICK.register(DevVisualsTest::tick);
    }

    private static void script() {
        STEPS.put(0, mc -> {
            for (Module m : Phantom.MODULE_MANAGER.getModules()) if (m.getCategory() != Module.Category.CLIENT && m.isEnabled()) m.disable();
            String[] commands = {
                "time set day", "gamerule doDaylightCycle false", "gamerule doMobSpawning false",
                "summon zombie ~3 ~ ~6 {NoAI:1b,PersistenceRequired:1b}", "summon cow ~-3 ~ ~6 {NoAI:1b}",
                "summon end_crystal ~0 ~ ~9", "summon item ~1 ~ ~4 {Item:{id:\"minecraft:diamond\",count:3}}",
                "setblock ~-2 ~ ~4 chest", "setblock ~-3 ~ ~4 ender_chest", "setblock ~-4 ~ ~4 shulker_box",
                "item replace entity @s weapon.mainhand with diamond_sword[enchantments={\"sharpness\":5}]",
                "item replace entity @s armor.chest with diamond_chestplate[enchantments={\"protection\":4}]"
            };
            for (String command : commands) mc.player.networkHandler.sendChatCommand(command);
        });
        // 1: Skybox + Glint + Chams (lines + sides)
        STEPS.put(40, mc -> {
            enable("Skybox");
            set("Skybox", "Fog", true);
            enable("Glint");
            enable("Chams");
            enable("KillEffects");
        });
        STEPS.put(80, mc -> shot(mc, "visualtest-1-chams-skybox-glint"));
        STEPS.put(85, mc -> mc.options.setPerspective(Perspective.THIRD_PERSON_BACK));
        STEPS.put(110, mc -> shot(mc, "visualtest-2-chams-self"));
        // 2: Chams without texture + shine + bloom
        STEPS.put(115, mc -> {
            mc.options.setPerspective(Perspective.FIRST_PERSON);
            set("Chams", "Texture", false);
            set("Chams", "Shine", true);
            set("Chams", "Bloom", true);
        });
        STEPS.put(150, mc -> shot(mc, "visualtest-3-chams-bloom"));
        STEPS.put(151, mc -> {
            set("Chams", "Bloom", false);
            set("Chams", "Shine", false);
            setEnum("Chams", "Shape", "None");
        });
        STEPS.put(153, mc -> shot(mc, "visualtest-3b-chams-hidden"));
        STEPS.put(154, mc -> {
            disable("Glint");
        });
        STEPS.put(156, mc -> enable("Glint"));
        // 3: Shaders only (default outline + fill), with storages
        STEPS.put(155, mc -> {
            disable("Chams");
            enable("Shaders");
            set("Shaders", "Chests", true);
            set("Shaders", "EnderChests", true);
            set("Shaders", "Shulkers", true);
        });
        STEPS.put(190, mc -> shot(mc, "visualtest-4-shaders-default"));
        STEPS.put(195, mc -> {
            setEnum("Shaders", "Outline", "Custom");
            set("Shaders", "Glow", true);
            set("Shaders", "Width", 4.0F);
            setEnum("Shaders", "Fill", "RAINBOW");
            set("Shaders", "Texture", false);
        });
        STEPS.put(230, mc -> shot(mc, "visualtest-5-shaders-glow-rainbow"));
        // 4: PopChams on a real totem pop (self)
        STEPS.put(235, mc -> {
            disable("Shaders");
            enable("PopChams");
            set("PopChams", "IgnoreSelf", false);
            set("PopChams", "Yadd", 1.0F);
            set("PopChams", "Spin", 180.0F);
            set("PopChams", "AnimationTime", 2000);
            mc.player.networkHandler.sendChatCommand("gamemode survival");
            mc.player.networkHandler.sendChatCommand("item replace entity @s weapon.offhand with totem_of_undying");
        });
        STEPS.put(245, mc -> mc.player.networkHandler.sendChatCommand("damage @s 1000 minecraft:generic"));
        STEPS.put(247, mc -> mc.gameRenderer.showFloatingItem(net.minecraft.item.ItemStack.EMPTY)); // hide the totem animation
        STEPS.put(250, mc -> mc.options.setPerspective(Perspective.THIRD_PERSON_BACK));
        STEPS.put(262, mc -> shot(mc, "visualtest-6-popchams"));
        STEPS.put(270, mc -> {
            mc.options.setPerspective(Perspective.FIRST_PERSON);
            mc.player.networkHandler.sendChatCommand("gamemode creative");
            setEnum("Skybox", "Weather", "Ash");
            set("Skybox", "WorldTime", true);
            set("Skybox", "Time", 13000);
        });
        STEPS.put(320, mc -> shot(mc, "visualtest-7-skybox-ash-night"));
        // KillEffects on a real death (yours: IgnoreSelf / OnlyAttacked off for the test)
        STEPS.put(322, mc -> {
            set("KillEffects", "IgnoreSelf", false);
            set("KillEffects", "OnlyAttacked", false);
            set("KillEffects", "Strikes", 2);
            mc.player.networkHandler.sendChatCommand("gamemode survival");
            mc.player.networkHandler.sendChatCommand("damage @s 1000 minecraft:generic");
        });
        STEPS.put(326, mc -> mc.setScreen(null));
        STEPS.put(330, mc -> shot(mc, "visualtest-7b-killeffects"));
        STEPS.put(332, mc -> {
            mc.player.requestRespawn();
            mc.player.networkHandler.sendChatCommand("gamemode creative");
        });
        STEPS.put(340, mc -> com.phantom.modules.impl.client.ClickGuiModule.getInstance().openGui());
        STEPS.put(360, mc -> shot(mc, "visualtest-8-gui"));
        // MaceEffect on a real "mace_smash" damage packet (the zombie, so OnlyPlayers off)
        STEPS.put(365, mc -> {
            mc.setScreen(null);
            setEnum("Skybox", "Weather", "Clear");
            set("Skybox", "Time", 6000);
            enable("MaceEffect");
            set("MaceEffect", "OnlyPlayers", false);
            set("MaceEffect", "Height", 12.0F);
            mc.player.networkHandler.sendChatCommand("summon zombie ~ ~ ~2 {NoAI:1b,Tags:[\"maced\"],attributes:[{id:\"minecraft:max_health\",base:200}],Health:200f}");
            mc.player.networkHandler.sendChatCommand("item replace entity @s weapon.mainhand with mace");
            mc.player.networkHandler.sendChatCommand("gamemode survival");
        });
        // a real smash: fall from 6 blocks and hit the zombie while falling
        STEPS.put(368, mc -> mc.player.networkHandler.sendChatCommand("tp @s ~ ~6 ~ 0 40"));
        for (int t = 370; t < 400; t++) {
            STEPS.put(t, mc -> {
                if (maceHit) return;
                net.minecraft.entity.Entity zombie = mc.world.getOtherEntities(mc.player, mc.player.getBoundingBox().expand(4.0),
                        e -> e.getCommandTags().contains("maced") || e instanceof net.minecraft.entity.mob.ZombieEntity).stream().findFirst().orElse(null);
                if (zombie == null || mc.player.fallDistance <= 1.6 || mc.player.distanceTo(zombie) > 2.9) return;
                maceHit = true;
                mc.interactionManager.attackEntity(mc.player, zombie);
                mc.player.swingHand(net.minecraft.util.Hand.MAIN_HAND);
                Phantom.LOGGER.info("[VisualTest] mace smash at fall {}", mc.player.fallDistance);
                mc.inGameHud.getChatHud().clear(false);
                STEPS.put(ticks + 4, m -> shot(m, "visualtest-9-maceeffect", -10.0F));
                STEPS.put(ticks + 12, m -> shot(m, "visualtest-9b-maceeffect-late", -10.0F));
            });
        }
        // NameTags (self, third person) + Tracers + NoRender
        STEPS.put(415, mc -> {
            mc.player.networkHandler.sendChatCommand("gamemode creative");
            enable("NameTags");
            enable("Tracers");
            enable("NoRender");
            mc.options.setPerspective(Perspective.THIRD_PERSON_BACK);
        });
        STEPS.put(435, mc -> shot(mc, "visualtest-10-nametags-norender"));
        // CrystalEffect: Saturn rings around two crystals in front of you
        STEPS.put(440, mc -> {
            disable("NameTags");
            disable("Tracers");
            mc.options.setPerspective(Perspective.FIRST_PERSON);
            enable("CrystalEffect");
            set("CrystalEffect", "Tilt", 0.0F);
            setEnum("CrystalEffect", "ColorMode", "Gradient");
            mc.player.networkHandler.sendChatCommand("kill @e[type=zombie]");
            mc.player.networkHandler.sendChatCommand("tp @s ~40 ~ ~ 0 15");
        });
        STEPS.put(446, mc -> {
            mc.player.networkHandler.sendChatCommand("summon end_crystal ~-1.5 ~ ~5");
            mc.player.networkHandler.sendChatCommand("summon end_crystal ~2 ~ ~8 {ShowBottom:0b}");
        });
        STEPS.put(468, mc -> mc.inGameHud.getChatHud().clear(false));
        STEPS.put(470, mc -> {
            shot(mc, "visualtest-11-crystaleffect", 15.0F);
        });
        STEPS.put(480, mc -> {
            set("CrystalEffect", "Tilt", 20.0F);
            setEnum("CrystalEffect", "ColorMode", "Rainbow");
        });
        STEPS.put(486, mc -> shot(mc, "visualtest-11b-crystaleffect-tilt-rainbow", 15.0F));
        // AntiCrystal: obsidian / bedrock on the ground, and one obsidian floating above your head (needs AirPlace)
        STEPS.put(490, mc -> {
            disable("CrystalEffect");
            mc.player.networkHandler.sendChatCommand("kill @e[type=end_crystal]");
            mc.player.networkHandler.sendChatCommand("setblock ~2 ~-1 ~2 obsidian");
            mc.player.networkHandler.sendChatCommand("setblock ~-2 ~-1 ~3 obsidian");
            mc.player.networkHandler.sendChatCommand("setblock ~0 ~-1 ~4 bedrock");
            mc.player.networkHandler.sendChatCommand("setblock ~1 ~3 ~3 obsidian");
            mc.player.networkHandler.sendChatCommand("item replace entity @s hotbar.1 with crying_obsidian 64");
        });
        STEPS.put(495, mc -> {
            set("AntiCrystal", "AirPlace", false);
            set("AntiCrystal", "Rotate", false);
            set("AntiCrystal", "Range", 6.0);
            enable("AntiCrystal");
        });
        STEPS.put(520, mc -> {
            mc.inGameHud.getChatHud().clear(false);
            shot(mc, "visualtest-12-anticrystal", 30.0F);
        });
        STEPS.put(522, mc -> Phantom.LOGGER.info("[VisualTest] anticrystal floating spot before airplace: {}", mc.world.getBlockState(mc.player.getBlockPos().add(1, 4, 3)).getBlock()));
        STEPS.put(524, mc -> set("AntiCrystal", "AirPlace", true));
        STEPS.put(545, mc -> {
            Phantom.LOGGER.info("[VisualTest] anticrystal floating spot after airplace: {}", mc.world.getBlockState(mc.player.getBlockPos().add(1, 4, 3)).getBlock());
            for (int[] o : new int[][]{{2, 0, 2}, {-2, 0, 3}, {0, 0, 4}}) {
                Phantom.LOGGER.info("[VisualTest] anticrystal spot {} {} {}: {}", o[0], o[1], o[2], mc.world.getBlockState(mc.player.getBlockPos().add(o[0], o[1], o[2])).getBlock());
            }
            shot(mc, "visualtest-12b-anticrystal-airplace", -25.0F);
        });
        // AntiCrystal with Block = WoodenButton: a stone button comes first in the hotbar and must NOT be used
        STEPS.put(550, mc -> {
            disable("AntiCrystal");
            mc.player.networkHandler.sendChatCommand("tp @s ~20 ~ ~ 0 30");
        });
        STEPS.put(555, mc -> {
            mc.player.networkHandler.sendChatCommand("setblock ~2 ~-1 ~2 obsidian");
            mc.player.networkHandler.sendChatCommand("setblock ~-2 ~-1 ~3 bedrock");
            mc.player.networkHandler.sendChatCommand("setblock ~1 ~3 ~3 obsidian");
            mc.player.networkHandler.sendChatCommand("item replace entity @s hotbar.1 with stone_button 64");
            mc.player.networkHandler.sendChatCommand("item replace entity @s hotbar.2 with spruce_button 64");
        });
        STEPS.put(560, mc -> {
            setEnum("AntiCrystal", "Block", "WoodenButton");
            set("AntiCrystal", "AirPlace", true);
            enable("AntiCrystal");
        });
        STEPS.put(585, mc -> {
            for (int[] o : new int[][]{{2, 0, 2}, {-2, 0, 3}, {1, 4, 3}}) {
                Phantom.LOGGER.info("[VisualTest] anticrystal button spot {} {} {}: {}", o[0], o[1], o[2], mc.world.getBlockState(mc.player.getBlockPos().add(o[0], o[1], o[2])));
            }
            mc.inGameHud.getChatHud().clear(false);
            shot(mc, "visualtest-12c-anticrystal-buttons", 30.0F);
        });
        STEPS.put(590, mc -> {
            disable("AntiCrystal");
            setEnum("AntiCrystal", "Block", "CryingObsidian");
            com.phantom.modules.impl.client.ClickGuiModule.getInstance().openGui();
        });
        STEPS.put(605, mc -> shot(mc, "visualtest-13-gui"));
        STEPS.put(615, mc -> {
            Phantom.LOGGER.info("[VisualTest] done");
            mc.scheduleStop();
        });
    }

    private static void tick(MinecraftClient mc) {
        ticks++;
        if (stage == 0) {
            if (mc.currentScreen instanceof TitleScreen && ticks > 40) {
                stage = 1;
                String name = "phantom-visual-test-" + System.currentTimeMillis();
                LevelInfo info = new LevelInfo(name, GameMode.CREATIVE, false, Difficulty.EASY, true,
                        new GameRules(FeatureFlags.VANILLA_FEATURES), DataConfiguration.SAFE_MODE);
                Phantom.LOGGER.info("[VisualTest] creating world {}", name);
                mc.createIntegratedServerLoader().createAndStart(name, info, GeneratorOptions.createTestWorld(), WorldPresets::createTestOptions, mc.currentScreen);
            }
            return;
        }
        if (stage == 1) {
            if (mc.player != null && mc.world != null && mc.currentScreen == null) {
                stage = 2;
                ticks = 0;
                Phantom.LOGGER.info("[VisualTest] in world");
            } else {
                return;
            }
        }
        Consumer<MinecraftClient> step = STEPS.get(ticks);
        if (step == null) return;
        try {
            step.accept(mc);
        } catch (Throwable t) {
            Phantom.LOGGER.error("[VisualTest] step at tick {} failed", ticks, t);
        }
    }

    private static Module module(String name) {
        return Phantom.MODULE_MANAGER.getModules().stream().filter(m -> m.getName().equals(name)).findFirst().orElseThrow();
    }

    private static void enable(String name) {
        module(name).enable();
    }

    private static void disable(String name) {
        module(name).disable();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void set(String moduleName, String settingName, Object value) {
        for (Setting setting : module(moduleName).getSettings()) {
            if (setting.getName().equals(settingName)) {
                setting.setValue(value);
                return;
            }
        }
        throw new IllegalArgumentException(moduleName + " has no " + settingName);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void setEnum(String moduleName, String settingName, String constant) {
        for (Setting setting : module(moduleName).getSettings()) {
            if (setting.getName().equals(settingName)) {
                setting.parseValue(constant);
                return;
            }
        }
        throw new IllegalArgumentException(moduleName + " has no " + settingName);
    }

    private static void shot(MinecraftClient mc, String name) {
        shot(mc, name, 10.0F);
    }

    private static void shot(MinecraftClient mc, String name, float pitch) {
        mc.player.setYaw(0.0F);
        mc.player.setPitch(pitch);
        ScreenshotRecorder.saveScreenshot(mc.runDirectory, name + ".png", mc.getFramebuffer(), 1,
                message -> Phantom.LOGGER.info("[VisualTest] screenshot {}: {}", name, message.getString()));
    }
}
