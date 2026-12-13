# Phantom

A Fabric client for **Minecraft 1.21.11** (Yarn mappings), started with the ClickGUI style of Jesus Client.
Everything you add shows up in the GUI by itself.

> **Custom build (v4.1.1):** the v4.0 code base with the v3.4 visuals that were requested to stay
> (**Ambience**, **NameTags**, **NoRender**, **Tracers**). Every other v3.4 visual module was removed and all
> v4.0 visuals are included. See [Visuals](#visuals-v40-visuals-in-the-v34-build) below.
> v4.1.1 fixes Sprint's omni movement: strafing while the rotation fix is active (RageStrict / Grim) no longer
> mirrors the movement direction.

## Build / run

```
./gradlew runClient     # start Minecraft with the client
./gradlew build         # jar in build/libs/Phantom-v<version>.jar
```
Needs a **JDK 21**. The first run downloads Minecraft and takes a few minutes.

## Using the ClickGUI

| Action | Result |
|---|---|
| **Right Shift** (in a world) | open / close the GUI (`Phantom.GUI_KEY`, change it in Options > Controls > Phantom) |
| Left click a module | enable / disable |
| Right click a module | open / close its settings |
| Middle click a module | set its keybind (Esc / Delete / Backspace clears it) |
| Mouse wheel on a column | scroll |

The columns are Combat, Movement, Player, Render, World, Misc and Client.

## Commands

Type them in chat; messages starting with `.` are never sent to the server.

| Command | Result |
|---|---|
| `.help` | list the commands |
| `.friends add "name"` | add a friend (`"name"`, `« name »` or just `name`) |
| `.friends remove "name"` | remove a friend |
| `.friends list` | show your friends |
| `.friends clear` | remove every friend |

Friends are saved in `config/phantom/friends.txt`. In a module, check one with
`Phantom.FRIEND_MANAGER.isFriend(player)`. New commands: extend `commands/Command.java`, register in `CommandManager`.

## Project layout

```
src/main/java/com/phantom/
  Phantom.java              entry point (opens the GUI, ticks the modules)
  modules/Module.java       base class of a module (+ Category enum = the GUI columns)
  modules/ModuleManager.java  list of modules, keybinds, ticking  <- register your modules here
  settings/                 Boolean / Number / Mode / String / Bind / Color / Category settings
  gui/                      the ClickGUI (GuiScreen, GuiFrame, ModuleButton, SettingComponent, GuiRenderer)
  utils/KeyboardUtils.java  key names
src/main/resources/
  fabric.mod.json           mod metadata
  assets/phantom/font/      the GUI font
```

## Adding your first module

1. Create `src/main/java/com/phantom/modules/impl/SprintModule.java`:

```java
package com.phantom.modules.impl;

import com.phantom.modules.Module;
import com.phantom.settings.BooleanSetting;

public class SprintModule extends Module {
    public final BooleanSetting omni = new BooleanSetting("Omni", "Sprint in every direction.", false);

    public SprintModule() {
        super("Sprint", "Always sprint.", Category.MOVEMENT);
        addSettings(omni);
    }

    @Override
    public void onTick() {
        if (mc.player != null && mc.options.forwardKey.isPressed()) mc.player.setSprinting(true);
    }
}
```

2. Register it in `ModuleManager`'s constructor: `register(new SprintModule());`

That's all: the module appears in the **Movement** column with its settings.

Settings you can use: `BooleanSetting`, `NumberSetting` (int / float / double), `ModeSetting`,
`StringSetting`, `BindSetting`, `ColorSetting`, `CategorySetting`.
Hide a setting depending on another one with `.visibleWhen(() -> mode.is("Custom"))`.

## Changing the look

All colors are the constants at the top of `gui/GuiRenderer.java` (`ACCENT`, `BG_HEADER`, `BG_MODULE`, `BORDER`...).
Sizes: `GuiFrame.PANEL_WIDTH`, `GuiFrame.HEADER_HEIGHT`, `ModuleButton.BUTTON_HEIGHT`.
Categories (the columns): the `Category` enum in `modules/Module.java`.

## Combat modules (ported from Pagon 4.0)

AutoCrystal, AutoAnchor, AutoMace, MaceSpoof, KillAura, AutoTrap, Surround, PistonCrystal, AutoMine, Offhand,
KeyPotion (always on, uses its own binds), PearlBlocker, Phase, AutoLog, AutoEz, plus what they depend on:
FakeFly (Movement, used by AutoMace), SpeedMine (World, used by AutoMine/Surround)
and Targets (Client, picks which entities combat modules attack).
AutoCrystal uses the MercHax V2 placement logic (spreads placements over several spots instead of waiting on one).

Core pieces that came with them: `event/` (EventBus + `@Subscribe`), `manager/` (Rotation, Swap, Placement, TPS),
`util/` and the hooks in `mixin/`. Pagon settings pages show up as foldable headers in the GUI.
Module on/off states and all settings are saved to `config/phantom/config.json` (when the ClickGUI closes,
every 5 seconds if something changed, and on exit) and loaded at startup. Binds stay in `binds.txt`.

## Other ported modules

- **Combat:** Pusher (Mio) - piston + redstone push out of holes.
- **Movement:** Sprint (Mio) - Legit / Rage (omni) / Instant, DirectionSpoof, Keep, explosion Boost.
- **Christmas Gift** (v4.5, by crabs3 & victor, CC0, https://gitlab.com/victor3423/christmas-gift), ported from
  their Meteor addon into `com.phantom.addon.christmasgift` (mixins in `mixin/christmasgift`): **TridentFly** and
  **Disabler** (alias EdgeFly) in Movement, **MaceKill** in Combat. All three need **ViaFabricPlus set to 1.20.5**
  (ghost block / ghost water desyncs); Disabler and MaceKill are patched on 2b2t / 2btr per the authors. Sources were
  remapped Mojang -> Yarn with Loom's migrateMappings, Meteor's API swapped for Phantom's (settings, @Subscribe,
  PacketEvent.Send / new PacketEvent.Sent + sendSilently, GameLeftEvent from Fabric DISCONNECT, a small GameTimer
  for Meteor's Timer). Item checklists and settings: see the original README in the repo.
- **Phase AntiRubberband** (v4.4, Phase setting, on by default, works after Phase turned itself off): while you are
  phased in a block and not pressing a movement key, `util/PhaseGuard` skips the vanilla push out of blocks and turns
  position packets that don't move you (the 1/s heartbeat, the extra packet of silent rotations) into look-only
  packets or drops them. Moving, jumping or sneaking turns it off at once. Silent rotations also send the real
  horizontalCollision flag now (it was always true). Dev check: `gradlew runClient -PphaseTest="NoGuard;Base;Velocity"`.
- **Player:** AntiCrystal (v4.2) - crying obsidian on top of every obsidian / bedrock within Range (1-10), so no
  crystal can be placed there. It clicks a neighbour face you can see; AirPlace places the spots that have no
  clickable face from where you stand (e.g. a floating obsidian above your head) with an air place
  (`PlacementManager.placeAir`). Setting Block (v4.3): CryingObsidian or WoodenButton (any button of the
  `minecraft:wooden_buttons` tag, never stone / blackstone ones). The chosen block must be in the hotbar.
- **Misc:** ChestStealer and ChestSwap (Hachimi). ChestStealer's KitMode refills the kit saved with `.kit save`.
- **Render (custom build):** Ambience, NameTags, NoRender and Tracers kept from v3.4, plus all v4.0 visuals:
  Chams, Glint, KillEffects, PopChams, Shaders, Skybox, MaceEffect and CrystalEffect. The other v3.4 visual
  modules (Animations, Blur, Borders, BreakHighlight, Crosshair, ESP, FreeLook, Highlight, Hitmarker, HoleESP,
  LogoutSpots, Markers, NoBob, Particles, PhaseESP, Search, Shader, Skeleton, SkyColor, Tooltips, Trails,
  Trajectories, Tunnels, ViewClip, ViewModel, VoidESP, Waypoints, Xray, Zoom) were removed on request.
  NoRender's block / entity / particle lists are typed as comma separated ids, e.g. `ender_chest, minecraft:spawner`.

Extra commands: `.waypoint <add|remove|list|clear> [name] [x y z]` (waypoint data; no renderer in this build) and `.kit <save|load|clear> [name]` (ChestStealer).

## Binds

Every module (except always-on KeyPotion) has a **Bind** row at the top of its settings in the ClickGUI: click it and press a key (Esc / Delete clears it).
Middle click on a module still works, and so does the command:

    .bind <module> <key|none>     e.g. .bind Velocity G   /   .bind Sprint MOUSE4   /   .bind Surround none
    .bind list                    show the bound modules
    .bind clear                   remove every bind

Binds are saved in `config/phantom/binds.txt` and loaded at startup.

## Velocity

Ported from Pagon 4.0 (modes Vanilla / Walls / Grim, Horizontal / Vertical %, Cancel, Entity / Block / Liquid push, FishingRod...).
It needs three packet accessors (`mixin/network/*Accessor`) and three push hooks (`MixinClientPlayerEntity`, `MixinEntity`, `MixinPlayerEntity`).
If the game refuses to start with "accessor target not found", the Yarn field name in the accessor is wrong (see the comments in those files).

## Visuals (v4.0 visuals in the v3.4 build)

The **Render** column has the four v3.4 modules that were kept — **Ambience**, **NameTags**, **NoRender**,
**Tracers** — plus the v4.0 visuals: **Chams**, **Glint**, **KillEffects**, **PopChams**, **Shaders**, **Skybox**,
**MaceEffect** and **CrystalEffect** (`modules/impl/render`). Every other v3.4 visual module was removed.

- Shaders and the Chams bloom draw the targets as flat-colored silhouettes into an off-screen buffer
  (`util/render/MaskTarget`), then a full-screen GLSL pass (`util/render/PostShader`, sources in
  `assets/phantom/glsl`) makes the outline / fill / glow / dots / image, like Hachimi did with Satin.
- Glint bakes the color and strength into the glint textures; Override makes the texture neutral so the color is exact.
- Shaders "Image": put `shader.png` in `config/phantom`.
- Settings saved by the old visuals are ignored once (config marker `visuals`), so the new ones start from their defaults.

v3.9 adds to the Render column:

- **MaceEffect**: starts with the vanilla mace smash particles (world event 2013, hooked in `MixinMaceParticles`):
  a colored lightning bolt shoots out of the maced player up to the sky and round shockwave rings spread on the
  ground. Lightning / shockwave colors, height, radius, ring count, duration and easing are settings.
- **CrystalEffect** (v4.0): flat Saturn-like rings around every end crystal. The center comes from the crystal model,
  so the rings follow the bobbing; they spin, grow when the crystal spawns and go behind the crystal (ThroughWalls off).
  Rings, radius, width, spacing, tilt, spin and colors (Static / Gradient / Rainbow) are settings.
- **NameTags**, **NoRender**, **Tracers**: Phantom's own versions kept from v3.4. Their hooks are the
  `MixinNoRender*` mixins, NoRender fog / entities share `MixinVisualsFogRenderer` / `MixinVisualsEntityRenderManager`.
- **Ambience**: also kept from v3.4 (brightness, fixed time, weather). Its hooks are `MixinBiome` and
  `MixinLightmapTextureManager`.

- Dev checks: `gradlew runClient -PmixinAudit=true` applies every mixin at start, `gradlew runClient -PvisualTest=true`
  makes a test world, turns the visuals on step by step and saves screenshots in `run/screenshots`.