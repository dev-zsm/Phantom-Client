package com.phantom.modules.impl.combat;

import com.google.common.collect.Lists;
import com.phantom.Phantom;
import com.phantom.api.AutoCrystalApi;
import com.phantom.event.impl.entity.player.PreTickEvent;
import com.phantom.event.impl.entity.player.TickEvent;
import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.impl.render.Render2DEvent;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.manager.RotationRequest;
import com.phantom.mixin.client.ClientLevelAccessor;
import com.phantom.modules.Module;
import com.phantom.modules.impl.world.SpeedMineModule;
import com.phantom.settings.BooleanSetting;
import com.phantom.settings.ColorSetting;
import com.phantom.settings.EnumSetting;
import com.phantom.settings.NumberSetting;
import com.phantom.settings.Setting;
import com.phantom.util.ExplosionUtil;
import com.phantom.util.models.EasingAnimation;
import com.phantom.util.render.RenderUtil;
import com.phantom.util.render.WorldText;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.network.PendingUpdateManager;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.Angerable;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.mob.WaterCreatureEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractBlockC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerInteractEntityC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.packet.s2c.play.BlockBreakingProgressS2CPacket;
import net.minecraft.network.packet.s2c.play.BundleS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitiesDestroyS2CPacket;
import net.minecraft.network.packet.s2c.play.EntitySpawnS2CPacket;
import net.minecraft.network.packet.s2c.play.ExplosionS2CPacket;
import net.minecraft.network.packet.s2c.play.PlaySoundS2CPacket;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.awt.Color;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * AutoCrystal ported from Hachimi 2.0 (Shoreline base): pages Place / Break / Rotate / Misc / Calc / Render / Base,
 * instant break on spawn, sequential placing, inhibit, anti-stuck, anti-surround, lethal / anti-totem, base destroy.
 * Adapted to Phantom's managers (rotations, swap tracking, friends, pops) and to 1.21.11.
 */
public class AutoCrystalModule extends Module implements AutoCrystalApi {
    private static final int ROTATION_PRIORITY = 60;
    private static final Box FULL_CRYSTAL_BB = new Box(0.0, 0.0, 0.0, 1.0, 2.0, 1.0);
    private static final Box HALF_CRYSTAL_BB = new Box(0.0, 0.0, 0.0, 1.0, 1.0, 1.0);
    private static final EquipmentSlot[] ARMOR_SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    // ------------------------------------------------------------------ settings (same order / names as Hachimi)
    private final BooleanSetting multitaskConfig = bool("Multitask", "Allows actions while using items", false, () -> true);
    private final EnumSetting<Page> pageConfig = register(new EnumSetting<>("Page", "Settings page", Page.PLACE));

    private final BooleanSetting placeConfig = bool("Place", "Places crystals to damage enemies", true, () -> page(Page.PLACE));
    private final NumberSetting<Float> placeDelayConfig = num("PlaceDelay", "Delay between placements in ms", 0.0f, 0.0f, 500.0f, () -> page(Page.PLACE) && placeConfig.getValue());
    private final NumberSetting<Float> placeRangeConfig = num("PlaceRange", "Range to place crystals", 0.1f, 6.0f, 6.0f, () -> page(Page.PLACE) && placeConfig.getValue());
    private final NumberSetting<Float> placeWallRangeConfig = num("PlaceWallRange", "Range to place crystals through walls", 0.1f, 6.0f, 6.0f, () -> page(Page.PLACE) && placeConfig.getValue());
    private final EnumSetting<Swap> autoSwapConfig = mode("Swap", "Swaps to end crystal before placing", Swap.SILENT, () -> page(Page.PLACE) && placeConfig.getValue());
    private final EnumSetting<Placements> placementsConfig = mode("Placements", "Version standard for placing end crystals", Placements.NATIVE, () -> page(Page.PLACE) && placeConfig.getValue());
    private final EnumSetting<Sequential> sequentialConfig = mode("Sequential", "Places a crystal after spawn", Sequential.NORMAL, () -> page(Page.PLACE) && placeConfig.getValue());
    private final BooleanSetting forcePlaceEnabledConfig = bool("ForcePlace", "Force place even if items block the spot", false, () -> page(Page.PLACE) && placeConfig.getValue());
    private final EnumSetting<SwingMode> placeSwingConfig = mode("PlaceSwing", "Swing mode when placing crystals", SwingMode.Normal, () -> page(Page.PLACE) && placeConfig.getValue());
    private final BooleanSetting instantConfig = bool("Instant", "Instantly attacks crystals when they spawn", true, () -> page(Page.PLACE));
    private final BooleanSetting inhibitConfig = bool("Inhibit", "Prevents excessive attacks", true, () -> page(Page.PLACE));
    private final BooleanSetting antiSurroundConfig = bool("AntiSurround", "Places on mining blocks to damage enemies", true, () -> page(Page.PLACE) && placeConfig.getValue());

    private final NumberSetting<Float> breakDelayFloatConfig = num("BreakDelay", "Delay between break attempts in ms", 0.0f, 0.0f, 500.0f, () -> page(Page.BREAK));
    private final NumberSetting<Float> attackDelayConfig = num("AttackDelay", "Added attack delay", 0.0f, 0.0f, 5.0f, () -> page(Page.BREAK));
    private final NumberSetting<Integer> attackFactorConfig = num("AttackFactor", "Factor of attack delay", 0, 0, 3, () -> page(Page.BREAK) && attackDelayConfig.getValue() > 0.0f);
    private final NumberSetting<Float> attackLimitConfig = num("AttackLimit", "Max attacks before crystal considered unbreakable", 0.5f, 3.5f, 20.0f, () -> page(Page.BREAK));
    private final BooleanSetting breakDelayConfig = bool("Timeout", "Uses attack latency to calculate break delays", false, () -> page(Page.BREAK));
    private final NumberSetting<Float> breakTimeoutConfig = num("BreakTimeout", "Time after average break time before considered failed", 0.0f, 4.8f, 10.0f, () -> page(Page.BREAK) && breakDelayConfig.getValue());
    private final NumberSetting<Float> minTimeoutConfig = num("MinTimeout", "Minimum time before considering crystal failed", 0.0f, 9.7f, 20.0f, () -> page(Page.BREAK) && breakDelayConfig.getValue());
    private final NumberSetting<Integer> ticksExistedConfig = num("TicksExisted", "Min ticks alive to consider crystals for attack", 0, 0, 10, () -> page(Page.BREAK));
    private final NumberSetting<Float> breakRangeConfig = num("BreakRange", "Range to break crystals", 0.1f, 3.0f, 6.0f, () -> page(Page.BREAK));
    private final NumberSetting<Float> breakWallRangeConfig = num("BreakWallRange", "Range to break crystals through walls", 0.1f, 3.0f, 6.0f, () -> page(Page.BREAK));
    private final EnumSetting<SwingMode> breakSwingConfig = mode("BreakSwing", "Swing mode when breaking crystals", SwingMode.Normal, () -> page(Page.BREAK));

    private final BooleanSetting rotateConfig = bool("Rotate", "Rotate before placing and breaking", true, () -> page(Page.ROTATE));
    private final EnumSetting<Rotate> strictRotateConfig = mode("YawStep", "Rotates yaw over multiple ticks", Rotate.OFF, () -> page(Page.ROTATE) && rotateConfig.getValue());
    private final NumberSetting<Integer> rotateLimitConfig = num("YawStep-Limit", "Maximum yaw rotation per tick", 1, 180, 180, () -> page(Page.ROTATE) && rotateConfig.getValue() && strictRotateConfig.getValue() != Rotate.OFF);
    private final BooleanSetting whileMiningConfig = bool("WhileMining", "Allows attacking while mining blocks", true, () -> page(Page.ROTATE));
    private final NumberSetting<Float> swapPenaltyConfig = num("SwapPenalty", "Delay for attacking after swapping items", 0.0f, 0.0f, 10.0f, () -> page(Page.ROTATE));

    private final NumberSetting<Float> targetRangeConfig = num("EnemyRange", "Range to search for potential enemies", 1.0f, 13.0f, 15.0f, () -> page(Page.MISC));
    private final BooleanSetting ignoreNakedsConfig = bool("IgnoreNakeds", "Ignore players with no armor", true, () -> page(Page.MISC));
    private final BooleanSetting playersConfig = bool("Players", "Target players", true, () -> page(Page.MISC));
    private final BooleanSetting monstersConfig = bool("Monsters", "Target monsters", false, () -> page(Page.MISC));
    private final BooleanSetting neutralsConfig = bool("Neutrals", "Target neutrals", false, () -> page(Page.MISC));
    private final BooleanSetting animalsConfig = bool("Animals", "Target animals", false, () -> page(Page.MISC));
    private final BooleanSetting shulkersConfig = bool("Shulkers", "Treats targets next to shulker boxes as lethal", true, () -> page(Page.MISC));
    private final BooleanSetting debugConfig = bool("Debug", "Adds calc time to the module info", false, () -> page(Page.MISC));
    private final BooleanSetting debugDamageConfig = bool("Debug-Damage", "Renders the damage of the placement", false, () -> page(Page.MISC));

    private final NumberSetting<Float> minDamageConfig = num("MinDamage", "Minimum damage to consider attacking or placing", 1.0f, 3.0f, 10.0f, () -> page(Page.CALC));
    private final NumberSetting<Float> maxLocalDamageConfig = num("MaxLocalDamage", "Maximum player damage", 4.0f, 10.0f, 20.0f, () -> page(Page.CALC));
    private final BooleanSetting instantCalcConfig = bool("Instant-Calc", "Calculates crystal on spawn and attacks if meets requirements", true, () -> page(Page.CALC));
    private final NumberSetting<Float> instantDamageConfig = num("InstantDamage", "Min damage to attack crystals instantly", 1.0f, 4.5f, 10.0f, () -> page(Page.CALC) && instantCalcConfig.getValue());
    private final BooleanSetting instantMaxConfig = bool("InstantMax", "Attacks instantly if exceeds previous max damage", true, () -> page(Page.CALC) && instantCalcConfig.getValue());
    private final BooleanSetting assumeArmorConfig = bool("AssumeBestArmor", "Assumes Prot 0 armor is max armor", true, () -> page(Page.CALC));
    private final NumberSetting<Float> lethalMultiplier = num("LethalMultiplier", "Kill multiplier to disregard damage values", 0.0f, 1.5f, 4.0f, () -> page(Page.CALC));
    private final BooleanSetting antiTotemConfig = bool("Lethal-Totem", "Predicts totems and places crystals to double pop", true, () -> page(Page.CALC));
    private final BooleanSetting lethalDamageConfig = bool("Lethal-DamageTick", "Places lethal crystals only on damage ticks", false, () -> page(Page.CALC));
    private final BooleanSetting safetyConfig = bool("Safety", "Accounts for total player safety", true, () -> page(Page.CALC));
    private final BooleanSetting safetyOverride = bool("SafetyOverride", "Overrides safety if crystal will kill enemy", false, () -> page(Page.CALC));
    private final BooleanSetting blockDestructionConfig = bool("BlockDestruction", "Accounts for explosion block destruction", true, () -> page(Page.CALC));
    private final BooleanSetting selfExtrapolateConfig = bool("SelfExtrapolate", "Accounts for motion when calculating self damage", true, () -> page(Page.CALC));
    private final NumberSetting<Integer> extrapolateTicksConfig = num("ExtrapolationTicks", "Ticks to extrapolate enemy positions", 0, 2, 10, () -> page(Page.CALC));
    private final BooleanSetting armorBreakerConfig = bool("ArmorBreaker", "Attempts to break enemy armor with crystals", true, () -> page(Page.CALC));
    private final NumberSetting<Float> armorScaleConfig = num("ArmorScale", "Armor durability % before breaking armor", 1.0f, 5.0f, 20.0f, () -> page(Page.CALC) && armorBreakerConfig.getValue());

    private final EnumSetting<RenderMode> renderModeConfig = mode("Render", "Render mode for placements", RenderMode.SLIDER, () -> page(Page.RENDER));
    private final EnumSetting<BoxMode> boxModeConfig = mode("BoxMode", "Box render mode", BoxMode.Both, () -> page(Page.RENDER) && renderModeConfig.getValue() != RenderMode.NONE);
    private final ColorSetting boxColorConfig = color("BoxColor", "Box outline color", new Color(-51016985, true), () -> page(Page.RENDER) && renderModeConfig.getValue() != RenderMode.NONE);
    private final ColorSetting fillColorConfig = color("FillColor", "Box fill color", new Color(452299495, true), () -> page(Page.RENDER) && renderModeConfig.getValue() != RenderMode.NONE);
    private final NumberSetting<Float> widthConfig = num("Width", "Box outline width", 0.1f, 1.5f, 5.0f, () -> page(Page.RENDER) && renderModeConfig.getValue() != RenderMode.NONE);
    private final NumberSetting<Integer> fadeTimeConfig = num("Fade-Time", "Timer for the fade", 0, 197, 1000, () -> page(Page.RENDER) && renderModeConfig.getValue() != RenderMode.NONE);

    private final BooleanSetting baseConfig = bool("Base", "Auto destroys enemy obsidian/bedrock bases in range", false, () -> page(Page.BASE));
    private final BooleanSetting baseRotateConfig = bool("Base-Rotate", "Rotate when placing base crystals", true, () -> page(Page.BASE) && baseConfig.getValue());
    private final NumberSetting<Float> baseEnemyRangeConfig = num("Base-EnemyRange", "Range to scan for base blocks", 0.1f, 10.0f, 15.0f, () -> page(Page.BASE) && baseConfig.getValue());
    private final NumberSetting<Float> baseShiftDelayConfig = num("Base-ShiftDelay", "Delay between base placements in seconds", 0.0f, 1.0f, 5.0f, () -> page(Page.BASE) && baseConfig.getValue());
    private final NumberSetting<Float> baseMinDamageConfig = num("Base-MinDamage", "Min damage required to place base crystal", 1.0f, 4.0f, 10.0f, () -> page(Page.BASE) && baseConfig.getValue());
    private final BooleanSetting baseAssumeArmorConfig = bool("Base-AssumeBestArmor", "Assumes Prot 0 armor is max armor", false, () -> page(Page.BASE) && baseConfig.getValue());
    private final BooleanSetting baseRenderConfig = bool("Base-Render", "Renders base placement positions", true, () -> page(Page.BASE) && baseConfig.getValue());
    private final NumberSetting<Integer> baseFadeTimeConfig = num("Base-FadeTime", "Fade time for base render", 0, 250, 1000, () -> page(Page.BASE) && baseConfig.getValue() && baseRenderConfig.getValue());

    // ------------------------------------------------------------------ state
    private DamageData<EndCrystalEntity> attackCrystal;
    private DamageData<BlockPos> placeCrystal;
    private volatile BlockPos renderPos;
    private double renderDamage;
    private Vec3d crystalRotation;
    private boolean attackRotate;
    private boolean rotated;
    private long calculatePlaceCrystalTime;
    private final CacheTimer lastAttackTimer = new CacheTimer();
    private final CacheTimer lastPlaceTimer = new CacheTimer();
    private final CacheTimer lastBaseTimer = new CacheTimer();
    private final CacheTimer lastSwapTimer = new CacheTimer();
    private final CacheTimer autoSwapTimer = new CacheTimer();
    private final Deque<Long> attackLatency = new ArrayDeque<>();
    private final Map<Integer, Long> attackPackets = new ConcurrentHashMap<>();
    private final Map<BlockPos, Long> placePackets = new ConcurrentHashMap<>();
    private final Deque<Long> crystalCounter = new ArrayDeque<>();
    private final Map<BlockPos, EasingAnimation> fadeList = new ConcurrentHashMap<>();
    private final Map<Integer, Integer> antiStuckCrystals = new ConcurrentHashMap<>();
    private final List<AntiStuckData> stuckCrystals = new CopyOnWriteArrayList<>();
    private final Map<Integer, int[][]> sphereOffsetCache = new ConcurrentHashMap<>();
    /** Blocks other players are mining: pos -> {stage 0-9, last update ms}. */
    private final Map<BlockPos, long[]> mines = new ConcurrentHashMap<>();

    public AutoCrystalModule() {
        super("AutoCrystal", "Attacks entities with end crystals", Category.COMBAT);
        // Hachimi's AddEntityEvent: runs on the client thread as soon as the crystal is in the world
        ClientEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (isEnabled() && entity instanceof EndCrystalEntity crystal) onAddCrystal(crystal);
        });
        // Hachimi disabled the module on disconnect; here only its state is cleared so the on/off choice is kept
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> resetState());
    }

    // ------------------------------------------------------------------ setting helpers
    private boolean page(Page page) {
        return pageConfig.getValue() == page;
    }

    private BooleanSetting bool(String name, String desc, boolean value, Supplier<Boolean> visible) {
        return register(new BooleanSetting(name, desc, value)).visibleWhen(visible);
    }

    private <N extends Number> NumberSetting<N> num(String name, String desc, N min, N value, N max, Supplier<Boolean> visible) {
        return register(new NumberSetting<>(name, desc, value, min, max)).visibleWhen(visible);
    }

    private <E extends Enum<?>> EnumSetting<E> mode(String name, String desc, E value, Supplier<Boolean> visible) {
        return register(new EnumSetting<>(name, desc, value)).visibleWhen(visible);
    }

    private ColorSetting color(String name, String desc, Color value, Supplier<Boolean> visible) {
        return register(new ColorSetting(name, desc, value)).visibleWhen(visible);
    }

    // ------------------------------------------------------------------ lifecycle
    @Override
    public void onDisable() {
        resetState();
    }

    private void resetState() {
        renderPos = null;
        attackCrystal = null;
        placeCrystal = null;
        crystalRotation = null;
        calculatePlaceCrystalTime = 0L;
        stuckCrystals.clear();
        attackPackets.clear();
        antiStuckCrystals.clear();
        placePackets.clear();
        synchronized (attackLatency) {
            attackLatency.clear();
        }
        fadeList.clear();
        mines.clear();
    }

    @Override
    public String getDisplayInfo() {
        int breakMs = lastAttackTimer.passed(breakDelayFloatConfig.getValue() + 2000.0f) ? 0 : getBreakMs();
        if (debugConfig.getValue()) {
            return String.format("%.2fms, %dms, %d", calculatePlaceCrystalTime / 1_000_000.0, breakMs, getCrystalCps());
        }
        return String.format("%dms, %d", breakMs, getCrystalCps());
    }

    // ------------------------------------------------------------------ main loop (Hachimi PlayerTickEvent)
    @Subscribe
    private void onPreTick(PreTickEvent event) {
        if (nullCheck() || mc.player.isSpectator()) return;
        if (isSilentSwap(autoSwapConfig.getValue()) && Phantom.SWAP_MANAGER.isBlockedByOther("AutoCrystal", 78)) return;

        for (AntiStuckData d : stuckCrystals) {
            double dist = mc.player.squaredDistanceTo(d.pos());
            if (d.stuckDist() - dist > 0.5) stuckCrystals.remove(d);
        }
        long now = System.currentTimeMillis();
        mines.entrySet().removeIf(e -> now - e.getValue()[1] > 3000L);

        if (mc.player.isUsingItem() && mc.player.getActiveHand() == Hand.MAIN_HAND
                || mc.options.attackKey.isPressed() || isHotbarKeysPressed()) {
            autoSwapTimer.reset();
        }
        renderPos = null;

        ArrayList<Entity> entities = Lists.newArrayList(mc.world.getEntities());
        Set<Entity> entitySet = Collections.newSetFromMap(new IdentityHashMap<>(entities.size() + 8));
        entitySet.addAll(entities);
        for (PlayerEntity p : mc.world.getPlayers()) {
            if (entitySet.add(p)) entities.add(p);
        }
        List<Entity> validTargets = new ArrayList<>();
        for (Entity entity : entities) {
            if (entity == null || entity == mc.player || !entity.isAlive() || !isValidTarget(entity) || isFriend(entity)) continue;
            validTargets.add(entity);
        }

        boolean hasPlaceMaterials = placeConfig.getValue() && countCrystals() > 0;
        List<BlockPos> blocks = validTargets.isEmpty() || !hasPlaceMaterials ? Collections.emptyList() : getSphere(mc.player.getEntityPos());
        if (baseConfig.getValue() && !validTargets.isEmpty()) handleBaseDestroy(validTargets);

        long timePre = System.nanoTime();
        placeCrystal = hasPlaceMaterials && !validTargets.isEmpty() ? calculatePlaceCrystal(blocks, validTargets) : null;
        attackCrystal = calculateAttackCrystal(entities, validTargets);
        if (attackCrystal == null) {
            EndCrystalEntity crystalEntity;
            if (placeCrystal != null && (crystalEntity = intersectingCrystalCheck(placeCrystal.getDamageData())) != null) {
                double self = ExplosionUtil.getDamageTo(mc.player, crystalEntity.getEntityPos(), blockDestructionConfig.getValue(),
                        selfExtrapolateConfig.getValue() ? extrapolateTicksConfig.getValue() : 0, false);
                if (!safetyConfig.getValue() || !playerDamageCheck(self)) {
                    attackCrystal = new DamageData<>(crystalEntity, placeCrystal.getAttackTarget(), placeCrystal.getDamage(), self,
                            crystalEntity.getBlockPos().down(), false);
                }
            }
            calculatePlaceCrystalTime = System.nanoTime() - timePre;
        }

        if (inhibitConfig.getValue() && attackCrystal != null && attackPackets.containsKey(attackCrystal.getDamageData().getId())) {
            float delay;
            if (attackDelayConfig.getValue() > 0.0f) {
                float attackFactor = 50.0f / Math.max(1.0f, attackFactorConfig.getValue());
                delay = attackDelayConfig.getValue() * attackFactor;
            } else {
                delay = Math.max(0.0f, breakDelayFloatConfig.getValue());
            }
            lastAttackTimer.setDelay(delay + 100.0f);
            attackPackets.remove(attackCrystal.getDamageData().getId());
        }

        float breakDelay = getBreakDelay();
        if (breakDelayConfig.getValue()) {
            breakDelay = Math.max(minTimeoutConfig.getValue() * 50.0f, getBreakMs() + breakTimeoutConfig.getValue() * 50.0f);
        }
        attackRotate = attackCrystal != null && attackDelayConfig.getValue() <= 0.0f && lastAttackTimer.passed(breakDelay);
        if (attackCrystal != null) {
            crystalRotation = attackCrystal.getDamageData().getEntityPos();
        } else if (placeCrystal != null) {
            crystalRotation = placeCrystal.getDamageData().toCenterPos().add(0.0, 0.5, 0.0);
        }

        if (rotateConfig.getValue() && crystalRotation != null && (placeCrystal == null || canHoldCrystal())) {
            float[] rotations = getRotationsTo(mc.player.getEyePos(), crystalRotation);
            if (strictRotateConfig.getValue() == Rotate.FULL || strictRotateConfig.getValue() == Rotate.SEMI && attackRotate) {
                float serverYaw = MathHelper.wrapDegrees(Phantom.ROTATION_MANAGER.getServerYaw());
                float diff = serverYaw - rotations[0];
                float absDiff = Math.abs(diff);
                if (absDiff > 180.0f) diff += diff > 0.0f ? -360.0f : 360.0f;
                int dir = diff > 0.0f ? -1 : 1;
                float yaw;
                if (absDiff > rotateLimitConfig.getValue()) {
                    yaw = serverYaw + dir * rotateLimitConfig.getValue();
                    rotated = false;
                } else {
                    yaw = rotations[0];
                    rotated = true;
                    crystalRotation = null;
                }
                rotations[0] = yaw;
            } else {
                rotated = true;
                crystalRotation = null;
            }
            setRotation(rotations[0], rotations[1]);
        }
        if (!rotated && rotateConfig.getValue()) return;

        Hand hand = getCrystalHand();
        if (attackCrystal != null && attackRotate) {
            attackCrystal(attackCrystal.getDamageData(), hand);
            lastAttackTimer.reset();
        }
        boolean placeRotate = lastPlaceTimer.passed(1000.0f - placeDelayConfig.getValue() * 50.0f);
        if (placeCrystal != null) {
            renderPos = placeCrystal.getDamageData();
            renderDamage = placeCrystal.getDamage();
            if (placeRotate) {
                placeCrystal(placeCrystal.getDamageData(), hand);
                lastPlaceTimer.reset();
            }
        }
    }

    /** Hachimi RunTickEvent: the AttackDelay path attacks on its own clock. */
    @Subscribe
    private void onTick(TickEvent event) {
        if (nullCheck() || attackDelayConfig.getValue() <= 0.0f) return;
        float attackFactor = 50.0f / Math.max(1.0f, attackFactorConfig.getValue());
        if (attackCrystal != null && lastAttackTimer.passed(attackDelayConfig.getValue() * attackFactor)) {
            attackCrystal(attackCrystal.getDamageData(), getCrystalHand());
            lastAttackTimer.reset();
        }
    }

    // ------------------------------------------------------------------ base destroy
    private void handleBaseDestroy(List<Entity> validTargets) {
        if (!lastBaseTimer.passed(baseShiftDelayConfig.getValue() * 1000.0f) || attackCrystal != null || getCrystalSlot() == -1) return;
        double rad = Math.ceil(baseEnemyRangeConfig.getValue());
        double rangeSq = baseEnemyRangeConfig.getValue() * baseEnemyRangeConfig.getValue();
        int selfTicks = selfExtrapolateConfig.getValue() ? extrapolateTicksConfig.getValue() : 0;

        BlockPos existingPos = null;
        double bestExistingDist = Double.MAX_VALUE;
        for (BlockPos pos : getSphere(rad, mc.player.getEntityPos())) {
            if (!canUseCrystalOnBlock(pos)) continue;
            double dist = mc.player.squaredDistanceTo(pos.toCenterPos());
            if (dist > rangeSq) continue;
            double enemyDamage = 0.0;
            for (Entity entity : validTargets) {
                enemyDamage = Math.max(enemyDamage, ExplosionUtil.getDamageTo(entity, crystalDamageVec(pos), baseAssumeArmorConfig.getValue()));
            }
            if (enemyDamage < baseMinDamageConfig.getValue()) continue;
            double selfDamage = ExplosionUtil.getDamageTo(mc.player, crystalDamageVec(pos), blockDestructionConfig.getValue(), Set.of(pos), selfTicks, baseAssumeArmorConfig.getValue());
            if (playerDamageCheck(selfDamage) || dist >= bestExistingDist) continue;
            bestExistingDist = dist;
            existingPos = pos;
        }
        if (existingPos != null) {
            float[] rotations = getRotationsTo(mc.player.getEyePos(), existingPos.toCenterPos());
            setRotation(rotations[0], rotations[1]);
            placeCrystal(existingPos, getCrystalHand());
            if (baseRenderConfig.getValue()) fadeList.put(existingPos, new EasingAnimation(true, baseFadeTimeConfig.getValue()));
            lastBaseTimer.reset();
            return;
        }

        int obsidianSlot = getBlockItemSlot(Blocks.OBSIDIAN);
        if (obsidianSlot == -1) return;
        BlockPos placePos = null;
        double bestPlaceDamage = 0.0;
        for (BlockPos pos : getSphere(rad, mc.player.getEyePos())) {
            BlockPos basePos = pos.down();
            if (basePos.getY() >= mc.player.getBlockY() || !mc.world.getBlockState(basePos).isReplaceable() || !isCrystalHitboxClear(pos)) continue;
            if (mc.player.squaredDistanceTo(basePos.toCenterPos()) > rangeSq) continue;
            double selfDamage = ExplosionUtil.getDamageTo(mc.player, crystalDamageVec(pos), blockDestructionConfig.getValue(), Set.of(pos), selfTicks, baseAssumeArmorConfig.getValue());
            if (playerDamageCheck(selfDamage)) continue;
            double enemyDamage = 0.0;
            for (Entity entity : validTargets) {
                enemyDamage = Math.max(enemyDamage, ExplosionUtil.getDamageTo(entity, crystalDamageVec(pos), baseAssumeArmorConfig.getValue()));
            }
            if (enemyDamage < baseMinDamageConfig.getValue() || !mc.world.canPlace(Blocks.OBSIDIAN.getDefaultState(), basePos, ShapeContext.absent())
                    || enemyDamage <= bestPlaceDamage) continue;
            bestPlaceDamage = enemyDamage;
            placePos = basePos;
        }
        if (placePos == null) return;
        if (baseRotateConfig.getValue()) {
            float[] angles = getRotationsTo(mc.player.getEyePos(), placePos.toCenterPos());
            setRotation(angles[0], angles[1]);
        }
        Phantom.PLACEMENT_MANAGER.placeDirect(placePos, null, obsidianSlot);
        if (baseRenderConfig.getValue()) fadeList.put(placePos, new EasingAnimation(true, baseFadeTimeConfig.getValue()));
        lastBaseTimer.reset();
    }

    // ------------------------------------------------------------------ render
    @Override
    public void onRender3D(Render3DEvent event) {
        if (renderModeConfig.getValue() == RenderMode.NONE) return;
        BlockPos current = renderPos;
        Color fill = Phantom.COLOR_MANAGER.getAccentOrCustom(fillColorConfig);
        Color line = Phantom.COLOR_MANAGER.getAccentOrCustom(boxColorConfig);
        for (Map.Entry<BlockPos, EasingAnimation> entry : fadeList.entrySet()) {
            if (!entry.getKey().equals(current)) entry.getValue().setState(false);
            double factor = entry.getValue().getFactor();
            if (factor <= 0.0) continue;
            if (boxModeConfig.getValue() != BoxMode.Outline) {
                RenderUtil.drawBoxFilled(event.getMatrix(), entry.getKey(), RenderUtil.withAlpha(fill, (int) (fill.getAlpha() * factor)));
            }
            if (boxModeConfig.getValue() != BoxMode.Fill) {
                RenderUtil.drawBox(event.getMatrix(), entry.getKey(), RenderUtil.withAlpha(line, (int) (line.getAlpha() * factor)), widthConfig.getValue());
            }
        }
        fadeList.entrySet().removeIf(e -> !e.getKey().equals(current) && e.getValue().getFactor() <= 0.0);
        if (current != null && isHoldingCrystal()) {
            EasingAnimation animation = fadeList.get(current);
            if (animation == null) fadeList.put(current, new EasingAnimation(true, fadeTimeConfig.getValue()));
            else animation.setState(true);
        }
    }

    @Override
    public void onRender2D(Render2DEvent event) {
        BlockPos current = renderPos;
        if (!debugDamageConfig.getValue() || current == null || renderModeConfig.getValue() == RenderMode.NONE) return;
        WorldText.drawCentered(event.getContext(), String.format("%.1f", renderDamage), current.toCenterPos(), 1.0f, -1, 0x80000000);
    }

    // ------------------------------------------------------------------ packets
    @Subscribe(priority = Integer.MAX_VALUE)
    private void onPacketReceive(PacketEvent.Receive event) {
        if (mc.player == null || mc.world == null) return;
        if (event.getPacket() instanceof BundleS2CPacket bundle) {
            for (Packet<?> packet : bundle.getPackets()) handleServerPacket(packet);
        } else {
            handleServerPacket(event.getPacket());
        }
    }

    private void handleServerPacket(Packet<?> serverPacket) {
        if (serverPacket instanceof ExplosionS2CPacket packet) {
            Vec3d center = packet.center();
            mc.execute(() -> removeCrystalsNear(center));
        } else if (serverPacket instanceof PlaySoundS2CPacket packet
                && packet.getSound().value() == SoundEvents.ENTITY_GENERIC_EXPLODE.value()
                && packet.getCategory() == SoundCategory.BLOCKS) {
            Vec3d center = new Vec3d(packet.getX(), packet.getY(), packet.getZ());
            mc.execute(() -> removeCrystalsNear(center));
        } else if (serverPacket instanceof EntitiesDestroyS2CPacket packet) {
            for (int id : packet.getEntityIds()) {
                antiStuckCrystals.remove(id);
                recordAttackLatency(attackPackets.remove(id));
            }
        } else if (serverPacket instanceof BlockBreakingProgressS2CPacket packet) {
            if (packet.getEntityId() == mc.player.getId()) return;
            int stage = packet.getProgress();
            if (stage < 0 || stage > 9) mines.remove(packet.getPos());
            else mines.put(packet.getPos().toImmutable(), new long[]{stage, System.currentTimeMillis()});
        }
    }

    /** Client thread: the crystals around an explosion are gone, so drop them now instead of waiting for the server. */
    private void removeCrystalsNear(Vec3d center) {
        if (mc.world == null) return;
        for (Entity entity : Lists.newArrayList(mc.world.getEntities())) {
            if (!(entity instanceof EndCrystalEntity) || entity.squaredDistanceTo(center) >= 144.0) continue;
            mc.world.removeEntity(entity.getId(), Entity.RemovalReason.DISCARDED);
            antiStuckCrystals.remove(entity.getId());
            recordAttackLatency(attackPackets.remove(entity.getId()));
        }
    }

    private void recordAttackLatency(Long attackTime) {
        if (attackTime == null) return;
        synchronized (attackLatency) {
            attackLatency.addLast(System.currentTimeMillis() - attackTime);
            while (attackLatency.size() > 20) attackLatency.removeFirst();
        }
    }

    @Subscribe
    private void onPacketSend(PacketEvent.Send event) {
        if (mc.player != null && event.getPacket() instanceof UpdateSelectedSlotC2SPacket) lastSwapTimer.reset();
    }

    // ------------------------------------------------------------------ instant break (Hachimi AddEntityEvent)
    private void onAddCrystal(EndCrystalEntity crystalEntity) {
        if (nullCheck()) return;
        Vec3d crystalPos = crystalEntity.getEntityPos();
        BlockPos blockPos = BlockPos.ofFloored(crystalPos.add(0.0, -1.0, 0.0));
        Long time = placePackets.remove(blockPos);
        attackRotate = time != null;
        if (attackRotate) countCrystal();
        if (!instantConfig.getValue()) return;

        if (attackRotate) {
            Hand hand = getCrystalHand();
            attackInternal(crystalEntity.getId(), hand);
            lastAttackTimer.reset();
            if (sequentialConfig.getValue() == Sequential.NORMAL) placeSequentialCrystal(hand);
            return;
        }
        if (!instantCalcConfig.getValue() || attackRangeCheck(crystalPos)) return;

        double selfDamage = ExplosionUtil.getDamageTo(mc.player, crystalPos, blockDestructionConfig.getValue(),
                selfExtrapolateConfig.getValue() ? extrapolateTicksConfig.getValue() : 0, false);
        if (playerDamageCheck(selfDamage)) return;
        double rangeSq = targetRangeConfig.getValue() * targetRangeConfig.getValue();
        for (Entity entity : mc.world.getEntities()) {
            if (entity == null || !entity.isAlive() || entity == mc.player || !isValidTarget(entity) || isFriend(entity)
                    || crystalPos.squaredDistanceTo(entity.getEntityPos()) > 144.0 || mc.player.squaredDistanceTo(entity) > rangeSq) continue;
            double damage = ExplosionUtil.getDamageTo(entity, crystalPos, blockDestructionConfig.getValue(), extrapolateTicksConfig.getValue(), assumeArmorConfig.getValue());
            DamageData<EndCrystalEntity> data = new DamageData<>(crystalEntity, entity, damage, selfDamage, crystalEntity.getBlockPos().down(), false);
            attackRotate = damage > instantDamageConfig.getValue()
                    || attackCrystal != null && damage >= attackCrystal.getDamage() && instantMaxConfig.getValue()
                    || entity instanceof LivingEntity living && isCrystalLethalTo(data, living);
            if (!attackRotate) continue;
            Hand hand = getCrystalHand();
            attackInternal(crystalEntity.getId(), hand);
            lastAttackTimer.reset();
            if (sequentialConfig.getValue() == Sequential.NORMAL) placeSequentialCrystal(hand);
            break;
        }
    }

    // ------------------------------------------------------------------ attacking
    public boolean isAttacking() {
        return attackCrystal != null;
    }

    public boolean isPlacing() {
        return placeCrystal != null && isHoldingCrystal();
    }

    public void attackCrystal(EndCrystalEntity entity, Hand hand) {
        if (attackCheckPre(hand)) return;
        StatusEffectInstance weakness = mc.player.getStatusEffect(StatusEffects.WEAKNESS);
        StatusEffectInstance strength = mc.player.getStatusEffect(StatusEffects.STRENGTH);
        if (weakness != null && (strength == null || weakness.getAmplifier() > strength.getAmplifier())) {
            // anti-weakness: hit with a tool on a silent swap
            int slot = -1;
            for (int i = 0; i < 9; ++i) {
                ItemStack stack = mc.player.getInventory().getStack(i);
                if (!stack.isEmpty() && (stack.isIn(ItemTags.SWORDS) || stack.isIn(ItemTags.AXES) || stack.isIn(ItemTags.PICKAXES))) {
                    slot = i;
                    break;
                }
            }
            if (slot == -1) return;
            int serverSlot = Phantom.SWAP_MANAGER.serverSlot();
            boolean swap = slot != serverSlot;
            if (swap) mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(slot));
            attackInternal(entity.getId(), Hand.MAIN_HAND);
            if (swap) mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(serverSlot));
        } else {
            attackInternal(entity.getId(), hand);
        }
        if (sequentialConfig.getValue() == Sequential.STRICT) placeSequentialCrystal(hand);
    }

    private void attackInternal(int crystalId, Hand hand) {
        hand = hand != null ? hand : Hand.MAIN_HAND;
        EndCrystalEntity dummy = new EndCrystalEntity(EntityType.END_CRYSTAL, mc.world);
        dummy.setId(crystalId);
        mc.getNetworkHandler().sendPacket(PlayerInteractEntityC2SPacket.attack(dummy, mc.player.isSneaking()));
        swing(breakSwingConfig.getValue(), hand);
        attackPackets.put(crystalId, System.currentTimeMillis());
        antiStuckCrystals.merge(crystalId, 1, Integer::sum);
    }

    private void swing(SwingMode mode, Hand hand) {
        switch (mode) {
            case Normal -> mc.player.swingHand(hand);
            case Packet -> mc.getNetworkHandler().sendPacket(new HandSwingC2SPacket(hand));
            case None -> {
            }
        }
    }

    // ------------------------------------------------------------------ placing
    private void placeSequentialCrystal(Hand hand) {
        if (placeCrystal == null) return;
        if (!is2b2t() || getLatency() >= 50) placeCrystal(placeCrystal.getBlockPos(), hand);
    }

    private void placeCrystal(BlockPos blockPos, Hand hand) {
        if (!rotated && rotateConfig.getValue()) return;
        placeCrystal(blockPos, hand, true);
    }

    public void placeCrystal(BlockPos blockPos, Hand hand, boolean checkPlacement) {
        if (checkPlacement && checkCanUseCrystal()) return;
        Direction sidePlace = getPlaceDirection(blockPos);
        BlockHitResult result = new BlockHitResult(blockPos.toCenterPos(), sidePlace, blockPos, false);
        if (autoSwapConfig.getValue() != Swap.OFF && hand != Hand.OFF_HAND && getCrystalHand() == null) {
            if (isSilentSwap(autoSwapConfig.getValue()) && countCrystals() == 0) return;
            int crystalSlot = getCrystalSlot();
            if (crystalSlot == -1) return;
            int serverSlot = Phantom.SWAP_MANAGER.serverSlot();
            boolean canSwap = crystalSlot != serverSlot && (autoSwapConfig.getValue() != Swap.NORMAL || autoSwapTimer.passed(500.0f));
            if (canSwap) {
                switch (autoSwapConfig.getValue()) {
                    case SILENT_ALT -> mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, crystalSlot + 36,
                            serverSlot, SlotActionType.SWAP, mc.player);
                    case SILENT -> mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(crystalSlot));
                    default -> {
                        mc.player.getInventory().setSelectedSlot(crystalSlot);
                        mc.interactionManager.syncSelectedSlot();
                    }
                }
            }
            placeInternal(result, Hand.MAIN_HAND);
            placePackets.put(blockPos, System.currentTimeMillis());
            if (canSwap) {
                if (autoSwapConfig.getValue() == Swap.SILENT_ALT) {
                    mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, crystalSlot + 36,
                            serverSlot, SlotActionType.SWAP, mc.player);
                } else if (autoSwapConfig.getValue() == Swap.SILENT) {
                    mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(serverSlot));
                }
            }
        } else if (isHoldingCrystal()) {
            placeInternal(result, hand);
            placePackets.put(blockPos, System.currentTimeMillis());
        }
    }

    private void placeInternal(BlockHitResult result, Hand hand) {
        if (hand == null) return;
        try (PendingUpdateManager pending = ((ClientLevelAccessor) mc.world).phantom$getBlockStatePredictionHandler().incrementSequence()) {
            mc.getNetworkHandler().sendPacket(new PlayerInteractBlockC2SPacket(hand, result, pending.getSequence()));
        }
        swing(placeSwingConfig.getValue(), hand);
    }

    private Direction getPlaceDirection(BlockPos blockPos) {
        if (mc.world.isOutOfHeightLimit(blockPos.up())) return Direction.DOWN;
        BlockHitResult result = mc.world.raycast(new RaycastContext(mc.player.getEyePos(), blockPos.toCenterPos(),
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, mc.player));
        if (result != null && result.getType() == HitResult.Type.BLOCK && result.getBlockPos().equals(blockPos)) return result.getSide();
        return Direction.UP;
    }

    // ------------------------------------------------------------------ calculations
    private DamageData<EndCrystalEntity> calculateAttackCrystal(List<Entity> entities, List<Entity> validTargets) {
        if (entities.isEmpty()) return null;
        List<DamageData<EndCrystalEntity>> validData = new ArrayList<>();
        DamageData<EndCrystalEntity> data = null;
        double rangeSq = targetRangeConfig.getValue() * targetRangeConfig.getValue();
        int selfTicks = selfExtrapolateConfig.getValue() ? extrapolateTicksConfig.getValue() : 0;
        for (Entity entity1 : entities) {
            if (!(entity1 instanceof EndCrystalEntity crystal) || !crystal.isAlive()) continue;
            if (stuckCrystals.stream().anyMatch(d -> d.id() == crystal.getId())) continue;
            Long time = attackPackets.get(crystal.getId());
            boolean attacked = time != null && System.currentTimeMillis() - time < getBreakMs();
            if ((crystal.age < ticksExistedConfig.getValue() || attacked) && inhibitConfig.getValue() || attackRangeCheck(crystal.getEntityPos())) continue;
            double selfDamage = ExplosionUtil.getDamageTo(mc.player, crystal.getEntityPos(), blockDestructionConfig.getValue(), selfTicks, false);
            boolean unsafeToPlayer = playerDamageCheck(selfDamage);
            if (unsafeToPlayer && !safetyOverride.getValue()) continue;
            for (Entity entity : validTargets) {
                if (crystal.squaredDistanceTo(entity) > 144.0 || mc.player.squaredDistanceTo(entity) > rangeSq) continue;
                boolean antiSurround = isAntiSurround(entity, crystal.getBlockPos().down());
                double damage = ExplosionUtil.getDamageTo(entity, crystal.getEntityPos(), blockDestructionConfig.getValue(),
                        extrapolateTicksConfig.getValue(), assumeArmorConfig.getValue());
                if (checkOverrideSafety(unsafeToPlayer, damage, entity)) continue;
                DamageData<EndCrystalEntity> current = new DamageData<>(crystal, entity, damage, selfDamage, crystal.getBlockPos().down(), antiSurround);
                validData.add(current);
                if (data == null || damage > data.getDamage()) data = current;
            }
        }
        if (data == null || targetDamageCheck(data)) {
            if (antiSurroundConfig.getValue()) {
                return validData.stream().filter(DamageData::isAntiSurround)
                        .min(Comparator.comparingDouble(d -> mc.player.squaredDistanceTo(d.getBlockPos().toCenterPos()))).orElse(null);
            }
            return null;
        }
        return data;
    }

    private DamageData<BlockPos> calculatePlaceCrystal(List<BlockPos> placeBlocks, List<Entity> validTargets) {
        if (placeBlocks.isEmpty() || validTargets.isEmpty()) return null;
        List<DamageData<BlockPos>> validData = new ArrayList<>();
        DamageData<BlockPos> data = null;
        double rangeSq = targetRangeConfig.getValue() * targetRangeConfig.getValue();
        int selfTicks = selfExtrapolateConfig.getValue() ? extrapolateTicksConfig.getValue() : 0;
        for (BlockPos pos : placeBlocks) {
            if (!canUseCrystalOnBlock(pos) || placeRangeCheck(pos) || intersectingAntiStuckCheck(pos)) continue;
            double selfDamage = ExplosionUtil.getDamageTo(mc.player, crystalDamageVec(pos), blockDestructionConfig.getValue(), selfTicks, false);
            boolean unsafeToPlayer = playerDamageCheck(selfDamage);
            if (unsafeToPlayer && !safetyOverride.getValue()) continue;
            for (Entity entity : validTargets) {
                if (pos.getSquaredDistance(entity.getEntityPos()) > 144.0 || mc.player.squaredDistanceTo(entity) > rangeSq) continue;
                boolean antiSurround = isAntiSurround(entity, pos);
                double damage = ExplosionUtil.getDamageTo(entity, crystalDamageVec(pos), blockDestructionConfig.getValue(),
                        extrapolateTicksConfig.getValue(), assumeArmorConfig.getValue());
                if (checkOverrideSafety(unsafeToPlayer, damage, entity)) continue;
                DamageData<BlockPos> current = new DamageData<>(pos, entity, damage, selfDamage, pos, antiSurround);
                validData.add(current);
                if (data == null || damage > data.getDamage()) data = current;
            }
        }
        if (data == null || targetDamageCheck(data)) {
            if (antiSurroundConfig.getValue()) {
                return validData.stream().filter(DamageData::isAntiSurround)
                        .min(Comparator.comparingDouble(d -> mc.player.squaredDistanceTo(d.getBlockPos().toCenterPos()))).orElse(null);
            }
            return null;
        }
        return data;
    }

    /** True when a crystal on {@code crystalBase} sits next to a surround block of the target that is being mined. */
    private boolean isAntiSurround(Entity entity, BlockPos crystalBase) {
        if (!antiSurroundConfig.getValue() || !(entity instanceof PlayerEntity player)) return false;
        if (isUnbreakable(player.getBlockPos())) return false;
        Set<BlockPos> miningPositions = new HashSet<>();
        SpeedMineModule speedMine = Phantom.MODULE_MANAGER.getModuleByClass(SpeedMineModule.class);
        if (speedMine != null && speedMine.isEnabled() && speedMine.getDelayedDestroyBlockPos() != null) {
            miningPositions.add(speedMine.getDelayedDestroyBlockPos());
        }
        if (getMines(0.75f).contains(player.getBlockPos().up())) miningPositions.add(player.getBlockPos().up());
        List<BlockPos> surround = getSurroundNoDown(player);
        for (BlockPos miningBlockPos : miningPositions) {
            if (!surround.contains(miningBlockPos)) continue;
            for (Direction direction : Direction.values()) {
                if (crystalBase.equals(miningBlockPos.offset(direction).down())) return true;
            }
        }
        return false;
    }

    private List<BlockPos> getMines(float minProgress) {
        List<BlockPos> out = new ArrayList<>();
        for (Map.Entry<BlockPos, long[]> entry : mines.entrySet()) {
            if ((entry.getValue()[0] + 1) / 10.0f >= minProgress) out.add(entry.getKey());
        }
        return out;
    }

    /** The blocks around the target's feet (every column its hitbox touches), without the floor. */
    private static List<BlockPos> getSurroundNoDown(PlayerEntity player) {
        Box box = player.getBoundingBox();
        int y = player.getBlockY();
        Set<BlockPos> feet = new HashSet<>();
        for (int x = MathHelper.floor(box.minX); x <= MathHelper.floor(box.maxX - 1.0E-6); x++) {
            for (int z = MathHelper.floor(box.minZ); z <= MathHelper.floor(box.maxZ - 1.0E-6); z++) feet.add(new BlockPos(x, y, z));
        }
        List<BlockPos> surround = new ArrayList<>();
        for (BlockPos pos : feet) {
            for (Direction dir : Direction.Type.HORIZONTAL) {
                BlockPos side = pos.offset(dir);
                if (!feet.contains(side) && !surround.contains(side)) surround.add(side);
            }
        }
        return surround;
    }

    private boolean attackRangeCheck(Vec3d entityPos) {
        double breakRange = breakRangeConfig.getValue();
        double breakWallRange = breakWallRangeConfig.getValue();
        Vec3d playerPos = mc.player.getEyePos();
        double dist = playerPos.squaredDistanceTo(entityPos);
        if (dist > breakRange * breakRange) return true;
        if (Math.abs(entityPos.getY() - mc.player.getY()) > 5.0) return true;
        BlockHitResult result = mc.world.raycast(new RaycastContext(playerPos, entityPos, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, mc.player));
        return result.getType() != HitResult.Type.MISS && dist > breakWallRange * breakWallRange;
    }

    private boolean placeRangeCheck(BlockPos pos) {
        double placeRange = placeRangeConfig.getValue();
        double placeWallRange = placeWallRangeConfig.getValue();
        double dist = mc.player.getEntityPos().squaredDistanceTo(pos.toCenterPos());
        if (dist > placeRange * placeRange) return true;
        Vec3d raytrace = Vec3d.of(pos).add(0.5, 2.70000004768372, 0.5);
        BlockHitResult result = mc.world.raycast(new RaycastContext(mc.player.getEyePos(), raytrace, RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE, mc.player));
        return result != null && result.getType() == HitResult.Type.BLOCK && !result.getBlockPos().equals(pos)
                && dist > placeWallRange * placeWallRange;
    }

    private boolean checkOverrideSafety(boolean unsafeToPlayer, double damage, Entity entity) {
        return safetyOverride.getValue() && unsafeToPlayer && damage < getHealth(entity) + 0.5;
    }

    private boolean targetDamageCheck(DamageData<?> crystal) {
        double minDmg = minDamageConfig.getValue();
        if (crystal.getAttackTarget() instanceof LivingEntity living && isCrystalLethalTo(crystal, living)) minDmg = 2.0;
        return crystal.getDamage() < minDmg;
    }

    private boolean playerDamageCheck(double playerDamage) {
        if (mc.player.isCreative()) return false;
        float health = mc.player.getHealth() + mc.player.getAbsorptionAmount();
        if (safetyConfig.getValue() && playerDamage >= health + 0.5f) return true;
        return playerDamage > maxLocalDamageConfig.getValue();
    }

    private boolean checkAntiTotem(double damage, LivingEntity entity) {
        if (!(entity instanceof PlayerEntity player)) return false;
        float health = getHealth(player);
        if (health > 2.0f || health - damage >= 0.5) return false;
        long time = Phantom.POP_MANAGER.getLastPopTime(player);
        return time != -1L && System.currentTimeMillis() - time <= 500L;
    }

    private boolean isCrystalLethalTo(DamageData<?> crystal, LivingEntity entity) {
        return isCrystalLethalTo(crystal.getDamage(), entity);
    }

    private boolean isCrystalLethalTo(double damage, LivingEntity entity) {
        if (lethalDamageConfig.getValue() && lastAttackTimer.passed(500.0f)) return true;
        if (antiTotemConfig.getValue() && checkAntiTotem(damage, entity)) return true;
        float health = entity.getHealth() + entity.getAbsorptionAmount();
        if (damage * (1.0f + lethalMultiplier.getValue()) >= health + 0.5f) return true;
        if (armorBreakerConfig.getValue()) {
            for (EquipmentSlot slot : ARMOR_SLOTS) {
                ItemStack armor = entity.getEquippedStack(slot);
                if (armor.isEmpty() || armor.getMaxDamage() <= 0) continue;
                float durability = (float) (armor.getMaxDamage() - armor.getDamage()) / armor.getMaxDamage() * 100.0f;
                if (durability < armorScaleConfig.getValue()) return true;
            }
        }
        if (shulkersConfig.getValue() && entity instanceof PlayerEntity) {
            for (BlockPos pos : getSphere(3.0, entity.getEntityPos())) {
                if (mc.world.getBlockState(pos).getBlock() instanceof ShulkerBoxBlock) return true;
            }
        }
        return false;
    }

    private boolean attackCheckPre(Hand hand) {
        if (!lastSwapTimer.passed(swapPenaltyConfig.getValue() * 25.0f)) return true;
        return hand == Hand.MAIN_HAND && checkCanUseCrystal();
    }

    private boolean checkCanUseCrystal() {
        OffhandModule offhand = Phantom.MODULE_MANAGER.getModuleByClass(OffhandModule.class);
        if (offhand != null && offhand.shouldDeferForEat()) return true;
        return !multitaskConfig.getValue() && mc.player.isUsingItem()
                || !whileMiningConfig.getValue() && mc.interactionManager.isBreakingBlock();
    }

    private boolean isHoldingCrystal() {
        if (!checkCanUseCrystal() && isSilentSwap(autoSwapConfig.getValue())) return true;
        return getCrystalHand() != null;
    }

    private Vec3d crystalDamageVec(BlockPos pos) {
        return Vec3d.of(pos).add(0.5, 1.0, 0.5);
    }

    private boolean isValidTarget(Entity e) {
        if (e instanceof PlayerEntity player) {
            if (!playersConfig.getValue()) return false;
            if (ignoreNakedsConfig.getValue()) {
                boolean naked = true;
                for (EquipmentSlot slot : ARMOR_SLOTS) {
                    if (!player.getEquippedStack(slot).isEmpty()) {
                        naked = false;
                        break;
                    }
                }
                if (naked) return false;
            }
            return true;
        }
        if (e instanceof Monster) return monstersConfig.getValue();
        if (e instanceof Angerable) return neutralsConfig.getValue();
        if (e instanceof AnimalEntity || e instanceof WaterCreatureEntity) return animalsConfig.getValue();
        return false;
    }

    private static boolean isFriend(Entity entity) {
        return entity instanceof PlayerEntity player && Phantom.FRIEND_MANAGER.isFriend(player);
    }

    private static float getHealth(Entity entity) {
        return entity instanceof LivingEntity living ? living.getHealth() + living.getAbsorptionAmount() : 0.0f;
    }

    private static boolean isUnbreakable(BlockPos pos) {
        Block block = mc.world.getBlockState(pos).getBlock();
        return block == Blocks.BEDROCK || block == Blocks.COMMAND_BLOCK || block == Blocks.CHAIN_COMMAND_BLOCK
                || block == Blocks.END_PORTAL_FRAME || block == Blocks.BARRIER;
    }

    public boolean canUseCrystalOnBlock(BlockPos pos) {
        BlockState state = mc.world.getBlockState(pos);
        if (!state.isOf(Blocks.OBSIDIAN) && !state.isOf(Blocks.BEDROCK)) return false;
        return isCrystalHitboxClear(pos);
    }

    public boolean isCrystalHitboxClear(BlockPos pos) {
        BlockPos p2 = pos.up();
        BlockState state2 = mc.world.getBlockState(p2);
        if (placementsConfig.getValue() == Placements.PROTOCOL && !mc.world.isAir(p2.up())) return false;
        if (!mc.world.isAir(p2) && !state2.isOf(Blocks.FIRE)) return false;
        Box bb = isCrystalPvpCC() ? HALF_CRYSTAL_BB : FULL_CRYSTAL_BB;
        double d = p2.getX();
        double e = p2.getY();
        double f = p2.getZ();
        return getEntitiesBlockingCrystal(new Box(d, e, f, d + bb.maxX, e + bb.maxY, f + bb.maxZ)).isEmpty();
    }

    private List<Entity> getEntitiesBlockingCrystal(Box box) {
        List<Entity> entities = new ArrayList<>(mc.world.getOtherEntities(null, box));
        entities.removeIf(entity -> {
            if (entity == null || !entity.isAlive() || entity instanceof ExperienceOrbEntity
                    || forcePlaceEnabledConfig.getValue() && entity instanceof ItemEntity && entity.age <= 10) return true;
            if (!(entity instanceof EndCrystalEntity crystal) || !crystal.getBoundingBox().intersects(box)) return false;
            Integer antiStuckAttacks = antiStuckCrystals.get(crystal.getId());
            if (!attackRangeCheck(crystal.getEntityPos()) && (antiStuckAttacks == null || antiStuckAttacks <= attackLimitConfig.getValue() * 10.0f)) {
                return true; // we can break it, so it doesn't block the spot
            }
            stuckCrystals.add(new AntiStuckData(crystal.getId(), crystal.getBlockPos(), crystal.getEntityPos(), mc.player.squaredDistanceTo(crystal)));
            return false;
        });
        return entities;
    }

    private boolean intersectingAntiStuckCheck(BlockPos blockPos) {
        return !stuckCrystals.isEmpty() && stuckCrystals.stream().anyMatch(d -> d.blockPos().equals(blockPos.up()));
    }

    private EndCrystalEntity intersectingCrystalCheck(BlockPos pos) {
        return mc.world.getOtherEntities(null, new Box(pos)).stream()
                .filter(e -> e instanceof EndCrystalEntity).map(e -> (EndCrystalEntity) e)
                .min(Comparator.comparingDouble(e -> mc.player.distanceTo(e))).orElse(null);
    }

    private int[][] getSphereOffsets(int rad) {
        return sphereOffsetCache.computeIfAbsent(rad, r -> {
            List<int[]> offsets = new ArrayList<>();
            for (int x = -r; x <= r; ++x) {
                for (int y = -r; y <= r; ++y) {
                    for (int z = -r; z <= r; ++z) {
                        if (x * x + y * y + z * z <= r * r) offsets.add(new int[]{x, y, z});
                    }
                }
            }
            return offsets.toArray(new int[0][]);
        });
    }

    private List<BlockPos> getSphere(Vec3d origin) {
        return getSphere(Math.ceil(placeRangeConfig.getValue()), origin);
    }

    private List<BlockPos> getSphere(double rad, Vec3d origin) {
        int[][] offsets = getSphereOffsets((int) rad);
        int ox = MathHelper.floor(origin.getX());
        int oy = MathHelper.floor(origin.getY());
        int oz = MathHelper.floor(origin.getZ());
        List<BlockPos> sphere = new ArrayList<>(offsets.length);
        for (int[] off : offsets) sphere.add(new BlockPos(ox + off[0], oy + off[1], oz + off[2]));
        return sphere;
    }

    private boolean canHoldCrystal() {
        return isHoldingCrystal() || autoSwapConfig.getValue() != Swap.OFF && getCrystalSlot() != -1;
    }

    private Hand getCrystalHand() {
        if (mc.player.getOffHandStack().isOf(Items.END_CRYSTAL)) return Hand.OFF_HAND;
        if (mc.player.getMainHandStack().isOf(Items.END_CRYSTAL)) return Hand.MAIN_HAND;
        return null;
    }

    private int getCrystalSlot() {
        for (int i = 0; i < 9; ++i) {
            if (mc.player.getInventory().getStack(i).isOf(Items.END_CRYSTAL)) return i;
        }
        return -1;
    }

    private int getBlockItemSlot(Block block) {
        for (int i = 0; i < 9; ++i) {
            Item item = mc.player.getInventory().getStack(i).getItem();
            if (item instanceof BlockItem blockItem && blockItem.getBlock() == block) return i;
        }
        return -1;
    }

    private int countCrystals() {
        int count = mc.player.getOffHandStack().isOf(Items.END_CRYSTAL) ? mc.player.getOffHandStack().getCount() : 0;
        for (int i = 0; i < 36; ++i) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (stack.isOf(Items.END_CRYSTAL)) count += stack.getCount();
        }
        return count;
    }

    private boolean isSilentSwap(Swap swap) {
        return swap == Swap.SILENT || swap == Swap.SILENT_ALT;
    }

    private static boolean isHotbarKeysPressed() {
        for (KeyBinding key : mc.options.hotbarKeys) {
            if (key.isPressed()) return true;
        }
        return false;
    }

    private void setRotation(float yaw, float pitch) {
        Phantom.ROTATION_MANAGER.submit(new RotationRequest("AutoCrystal", ROTATION_PRIORITY, yaw, pitch, RotationRequest.Mode.SILENT));
    }

    private static float[] getRotationsTo(Vec3d from, Vec3d to) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90.0f;
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, horizontal));
        return new float[]{MathHelper.wrapDegrees(yaw), MathHelper.clamp(pitch, -90.0f, 90.0f)};
    }

    // ------------------------------------------------------------------ server / network helpers
    private static String serverAddress() {
        return mc.getCurrentServerEntry() == null ? "" : mc.getCurrentServerEntry().address.toLowerCase();
    }

    private static boolean is2b2t() {
        return serverAddress().contains("2b2t");
    }

    private static boolean isCrystalPvpCC() {
        return serverAddress().contains("crystalpvp.cc");
    }

    private static int getLatency() {
        if (mc.getNetworkHandler() == null || mc.player == null) return 0;
        PlayerListEntry entry = mc.getNetworkHandler().getPlayerListEntry(mc.player.getUuid());
        return entry == null ? 0 : entry.getLatency();
    }

    public float getBreakDelay() {
        return Math.max(0.0f, breakDelayFloatConfig.getValue());
    }

    public int getBreakMs() {
        synchronized (attackLatency) {
            if (attackLatency.isEmpty()) return 0;
            long total = 0L;
            for (long t : attackLatency) total += t;
            return (int) (total / attackLatency.size());
        }
    }

    public float getPlaceRange() {
        return placeRangeConfig.getValue();
    }

    private void countCrystal() {
        synchronized (crystalCounter) {
            crystalCounter.addLast(System.currentTimeMillis());
        }
    }

    // ------------------------------------------------------------------ API used by AutoMine / FeetPlaceBreaker / AutoSword / MaceSpoof
    @Override
    public float getLastBestDamage() {
        DamageData<BlockPos> place = placeCrystal;
        return place == null ? 0.0f : (float) place.getDamage();
    }

    @Override
    public double getMinDamage() {
        return minDamageConfig.getValue();
    }

    @Override
    public int getCrystalCps() {
        synchronized (crystalCounter) {
            long now = System.currentTimeMillis();
            while (!crystalCounter.isEmpty() && now - crystalCounter.peekFirst() > 1000L) crystalCounter.removeFirst();
            return crystalCounter.size();
        }
    }

    /** A crystal was placed and its spawn hasn't come back yet. */
    public boolean hasPendingPlacement() {
        long now = System.currentTimeMillis();
        long window = Math.min(400L, Math.max(100L, getLatency() * 2L + 60L));
        for (long time : placePackets.values()) {
            if (now - time < window) return true;
        }
        return false;
    }

    /**
     * Places a crystal in {@code airPos} (the spot above obsidian/bedrock) right now, e.g. on a block that is about
     * to be mined out. Returns true if a place packet was sent.
     */
    public boolean preplaceCrystal(BlockPos airPos, boolean snap) {
        if (nullCheck() || !placeConfig.getValue()) return false;
        BlockPos base = airPos.down();
        BlockState baseState = mc.world.getBlockState(base);
        if (!baseState.isOf(Blocks.OBSIDIAN) && !baseState.isOf(Blocks.BEDROCK)) return false;
        Box box = new Box(airPos.getX(), airPos.getY(), airPos.getZ(), airPos.getX() + 1.0, airPos.getY() + 2.0, airPos.getZ() + 1.0);
        if (!getEntitiesBlockingCrystal(box).isEmpty() || placeRangeCheck(base)) return false;
        Long previous = placePackets.get(base);
        if (previous != null && System.currentTimeMillis() - previous < 40L) return false;
        if (snap && rotateConfig.getValue()) {
            float[] angles = getRotationsTo(mc.player.getEyePos(), base.toCenterPos().add(0.0, 0.5, 0.0));
            setRotation(angles[0], angles[1]);
        }
        placeCrystal(base, getCrystalHand(), false);
        Long sent = placePackets.get(base);
        boolean placed = sent != null && !sent.equals(previous);
        if (placed) fadeList.put(base, new EasingAnimation(true, fadeTimeConfig.getValue()));
        return placed;
    }

    /** Would a crystal in {@code airPos} hurt a target enough (and us little enough) to be worth placing. */
    public boolean isDesirablePlacement(BlockPos airPos) {
        if (nullCheck()) return false;
        BlockPos base = airPos.down();
        BlockState baseState = mc.world.getBlockState(base);
        if (!baseState.isOf(Blocks.OBSIDIAN) && !baseState.isOf(Blocks.BEDROCK) || placeRangeCheck(base)) return false;
        Vec3d explosion = crystalDamageVec(base);
        double selfDamage = ExplosionUtil.getDamageTo(mc.player, explosion, blockDestructionConfig.getValue(), Set.of(airPos),
                selfExtrapolateConfig.getValue() ? extrapolateTicksConfig.getValue() : 0, false);
        if (playerDamageCheck(selfDamage)) return false;
        double rangeSq = targetRangeConfig.getValue() * targetRangeConfig.getValue();
        for (PlayerEntity player : mc.world.getPlayers()) {
            if (player == mc.player || !player.isAlive() || !isValidTarget(player) || isFriend(player)
                    || mc.player.squaredDistanceTo(player) > rangeSq || explosion.squaredDistanceTo(player.getEntityPos()) > 144.0) continue;
            double damage = ExplosionUtil.getDamageTo(player, explosion, blockDestructionConfig.getValue(), Set.of(airPos),
                    extrapolateTicksConfig.getValue(), assumeArmorConfig.getValue());
            if (damage >= minDamageConfig.getValue() || isCrystalLethalTo(damage, player)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ types
    public enum Page { PLACE, BREAK, ROTATE, MISC, CALC, RENDER, BASE }

    public enum Swap { NORMAL, SILENT, SILENT_ALT, OFF }

    public enum Placements { NATIVE, PROTOCOL }

    public enum Sequential { NORMAL, STRICT, NONE }

    public enum SwingMode { Normal, Packet, None }

    public enum Rotate { FULL, SEMI, OFF }

    public enum RenderMode { SLIDER, STATIC, NONE }

    public enum BoxMode { Both, Outline, Fill }

    private static final class DamageData<T> {
        private final T damageData;
        private final Entity attackTarget;
        private final BlockPos blockPos;
        private final double damage;
        private final double selfDamage;
        private final boolean antiSurround;

        DamageData(T damageData, Entity attackTarget, double damage, double selfDamage, BlockPos blockPos, boolean antiSurround) {
            this.damageData = damageData;
            this.attackTarget = attackTarget;
            this.damage = damage;
            this.selfDamage = selfDamage;
            this.blockPos = blockPos;
            this.antiSurround = antiSurround;
        }

        T getDamageData() { return damageData; }
        Entity getAttackTarget() { return attackTarget; }
        double getDamage() { return damage; }
        double getSelfDamage() { return selfDamage; }
        BlockPos getBlockPos() { return blockPos; }
        boolean isAntiSurround() { return antiSurround; }
    }

    private record AntiStuckData(int id, BlockPos blockPos, Vec3d pos, double stuckDist) {
    }

    /** Hachimi CacheTimer: ms since the last reset, with {@link #setDelay} to fake an older reset. */
    private static final class CacheTimer {
        private volatile long time = System.currentTimeMillis();

        boolean passed(float ms) {
            return System.currentTimeMillis() - time >= ms;
        }

        void reset() {
            time = System.currentTimeMillis();
        }

        /** Makes the timer read as if {@code ms} already passed since the last reset. */
        void setDelay(float ms) {
            time = System.currentTimeMillis() - (long) ms;
        }
    }
}
