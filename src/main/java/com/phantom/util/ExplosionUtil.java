package com.phantom.util;

import com.phantom.util.traits.Util;
import net.minecraft.block.BlockState;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;

import java.util.Set;
import java.util.function.BiFunction;

/**
 * Crystal / explosion damage prediction, ported from Hachimi's ExplosionUtil (Shoreline base) to 1.21.11:
 * exposure ray-casts, difficulty scaling, armor + toughness, resistance and protection enchants.
 */
public final class ExplosionUtil implements Util {
    private static final EquipmentSlot[] ARMOR_SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final float CRYSTAL_POWER = 12.0f;

    private ExplosionUtil() {
    }

    public static double getDamageTo(Entity entity, Vec3d explosion, boolean assumeBestArmor) {
        return getDamageTo(entity, explosion, false, Set.of(), 0, assumeBestArmor);
    }

    public static double getDamageTo(Entity entity, Vec3d explosion, boolean ignoreTerrain, int extrapolationTicks, boolean assumeBestArmor) {
        return getDamageTo(entity, explosion, ignoreTerrain, Set.of(), extrapolationTicks, assumeBestArmor);
    }

    /**
     * @param ignoreTerrain      blocks under 600 blast resistance don't shield (they get destroyed by the blast)
     * @param ignoreBlocks       positions treated as air (e.g. the block a crystal will sit on)
     * @param extrapolationTicks predicts where the entity will be after that many ticks of its current motion
     */
    public static double getDamageTo(Entity entity, Vec3d explosion, boolean ignoreTerrain, Set<BlockPos> ignoreBlocks,
                                     int extrapolationTicks, boolean assumeBestArmor) {
        double x = entity.getX();
        double y = entity.getY();
        double z = entity.getZ();
        Vec3d offset = Vec3d.ZERO;
        if (extrapolationTicks != 0) {
            double ox = (x - entity.lastX) * extrapolationTicks;
            double oy = (y - entity.lastY) * extrapolationTicks * 0.3;
            double oz = (z - entity.lastZ) * extrapolationTicks;
            x += ox;
            y += oy;
            z += oz;
            offset = new Vec3d(ox, oy, oz);
        }
        double distance = Math.sqrt(new Vec3d(x, y, z).squaredDistanceTo(explosion));
        if (distance > CRYSTAL_POWER) return 0.0;
        double exposure = getExposure(explosion, entity.getBoundingBox().offset(offset), ignoreTerrain, ignoreBlocks);
        double impact = (1.0 - distance / CRYSTAL_POWER) * exposure;
        double damage = (int) ((impact * impact + impact) / 2.0 * 7.0 * CRYSTAL_POWER + 1.0);
        return Math.max(0.0, getReduction(entity, damage, assumeBestArmor));
    }

    private static double getReduction(Entity entity, double damage, boolean assumeBestArmor) {
        // explosions without an attacker scale with difficulty
        switch (mc.world.getDifficulty()) {
            case PEACEFUL -> damage = 0.0;
            case EASY -> damage = Math.min(damage / 2.0 + 1.0, damage);
            case HARD -> damage *= 1.5;
            default -> {
            }
        }
        if (entity instanceof LivingEntity living) {
            float armor = (float) Math.floor(living.getAttributeValue(EntityAttributes.ARMOR));
            float toughness = (float) living.getAttributeValue(EntityAttributes.ARMOR_TOUGHNESS);
            damage = armorAbsorb((float) damage, armor, toughness);
            StatusEffectInstance resistance = living.getStatusEffect(StatusEffects.RESISTANCE);
            if (resistance != null) {
                damage *= 1.0f - (resistance.getAmplifier() + 1) * 0.2f;
            }
            damage = protectionAbsorb((float) damage, protectionAmount(living, assumeBestArmor));
        }
        return Math.max(damage, 0.0);
    }

    /** Vanilla DamageUtil.getDamageLeft. */
    private static float armorAbsorb(float damage, float armor, float toughness) {
        float f = 2.0f + toughness / 4.0f;
        float g = MathHelper.clamp(armor - damage / f, armor * 0.2f, 20.0f);
        return damage * (1.0f - g / 25.0f);
    }

    /** Vanilla DamageUtil.getInflictedDamage. */
    private static float protectionAbsorb(float damage, float protection) {
        float f = MathHelper.clamp(protection, 0.0f, 20.0f);
        return damage * (1.0f - f / 25.0f);
    }

    private static int protectionAmount(LivingEntity entity, boolean assumeBestArmor) {
        int total = 0;
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack stack = entity.getEquippedStack(slot);
            if (stack.isEmpty()) continue;
            if (assumeBestArmor && !stack.hasEnchantments()) {
                // 2b2t-style hidden enchants: assume Prot IV everywhere, Blast Prot IV on leggings
                total += slot == EquipmentSlot.LEGS ? 8 : 4;
            } else {
                total += EnchantmentUtil.getLevel(Enchantments.BLAST_PROTECTION, stack) * 2
                        + EnchantmentUtil.getLevel(Enchantments.PROTECTION, stack);
            }
        }
        return total;
    }

    private static float getExposure(Vec3d source, Box box, boolean ignoreTerrain, Set<BlockPos> ignoreBlocks) {
        BiFunction<RaycastContext, BlockPos, BlockHitResult> raycaster = (context, pos) -> {
            if (!ignoreBlocks.isEmpty() && ignoreBlocks.contains(pos)) return null;
            BlockState state = mc.world.getBlockState(pos);
            if (state.isAir()) return null;
            if (ignoreTerrain && state.getBlock().getBlastResistance() < 600.0f) return null;
            return state.getCollisionShape(mc.world, pos).raycast(context.start(), context.end(), pos);
        };

        double xDiff = box.maxX - box.minX;
        double yDiff = box.maxY - box.minY;
        double zDiff = box.maxZ - box.minZ;
        double xStep = 1.0 / (xDiff * 2.0 + 1.0);
        double yStep = 1.0 / (yDiff * 2.0 + 1.0);
        double zStep = 1.0 / (zDiff * 2.0 + 1.0);
        if (xStep <= 0.0 || yStep <= 0.0 || zStep <= 0.0) return 0.0f;

        int misses = 0;
        int total = 0;
        double xOffset = (1.0 - Math.floor(1.0 / xStep) * xStep) * 0.5;
        double zOffset = (1.0 - Math.floor(1.0 / zStep) * zStep) * 0.5;
        xStep *= xDiff;
        yStep *= yDiff;
        zStep *= zDiff;
        for (double x = box.minX + xOffset; x <= box.maxX + xOffset; x += xStep) {
            for (double y = box.minY; y <= box.maxY; y += yStep) {
                for (double z = box.minZ + zOffset; z <= box.maxZ + zOffset; z += zStep) {
                    Vec3d point = new Vec3d(x, y, z);
                    RaycastContext context = new RaycastContext(point, source);
                    if (BlockView.raycast(point, source, context, raycaster, c -> null) == null) misses++;
                    total++;
                }
            }
        }
        return total == 0 ? 0.0f : (float) misses / total;
    }

    private record RaycastContext(Vec3d start, Vec3d end) {
    }
}
