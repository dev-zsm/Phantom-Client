package com.phantom.util;

import java.util.function.Predicate;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.ShieldItem;
import net.minecraft.registry.Registries;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.RaycastContext.FluidHandling;
import net.minecraft.world.RaycastContext.ShapeType;
import com.phantom.Phantom;
import com.phantom.manager.RotationRequest;
import com.phantom.util.inventory.InventoryUtil;
import com.phantom.util.inventory.Result;
import com.phantom.util.inventory.ResultType;
import com.phantom.util.traits.Util;

/**
 * Shared mace smash logic for MaceSpoof and AutoMace.
 *
 * Server rules (1.21): the smash bonus applies when the attacker's fall distance is above
 * 1.5 and they are not gliding. A smash resets the attacker's fall distance, sets their
 * vertical velocity to 0.01 and ignores fall damage from that impulse.
 */
public final class MaceUtil implements Util {
   public static final float SMASH_FALL = 1.5F;
   private static final double GRAVITY = 0.08;
   private static final double DRAG_Y = 0.98;

   /** Keep this much reach in hand before deciding a hit can wait another tick. */
   private static final double WAIT_MARGIN = 0.45;

   private MaceUtil() {
      throw new IllegalArgumentException();
   }

   public static enum Swap {
      NONE,
      NORMAL,
      SILENT;
   }

   public static float smashDamage(float fallDistance, ItemStack mace) {
      int density = EnchantmentUtil.getLevel(Enchantments.DENSITY, mace);
      int h = (int)Math.floor(Math.max(0.0F, fallDistance));
      float bonus = h <= 3 ? 4.0F * h : (h <= 8 ? 12.0F + 2.0F * (h - 3.0F) : 22.0F + h - 8.0F);
      float damage = 6.0F + bonus;
      if (density > 0) {
         damage += 0.5F * density * h;
      }

      return damage;
   }

   public static Result findMace(Swap mode) {
      if (mc.player.getMainHandStack().isOf(Items.MACE)) {
         return new Result(InventoryUtil.selected(), mc.player.getMainHandStack(), ResultType.HOTBAR, true);
      }

      if (mode == Swap.NONE) {
         return null;
      }

      Result r = InventoryUtil.find(Items.MACE, mode == Swap.NORMAL ? InventoryUtil.HOTBAR_SCOPE : InventoryUtil.PLACE_SCOPE);
      return r.found() && r.type() != ResultType.OFFHAND ? r : null;
   }

   /** Finds an axe (shield breaker) with the same swap-scope rules as {@link #findMace}. */
   public static Result findAxe(Swap mode) {
      if (isAxe(mc.player.getMainHandStack())) {
         return new Result(InventoryUtil.selected(), mc.player.getMainHandStack(), ResultType.HOTBAR, true);
      }

      if (mode == Swap.NONE) {
         return null;
      }

      Result r = InventoryUtil.find((Predicate<ItemStack>)(MaceUtil::isAxe), mode == Swap.NORMAL ? InventoryUtil.HOTBAR_SCOPE : InventoryUtil.PLACE_SCOPE);
      return r.found() && r.type() != ResultType.OFFHAND ? r : null;
   }

   /** Any wood/stone/iron/gold/diamond/netherite axe (never a pickaxe). */
   public static boolean isAxe(ItemStack stack) {
      return !stack.isEmpty() && Registries.ITEM.getId(stack.getItem()).toString().endsWith("_axe");
   }

   /** True when the target holds a shield in either hand (so an axe would disable it). */
   public static boolean holdingShield(Entity target) {
      if (target instanceof LivingEntity living) {
         return living.getMainHandStack().getItem() instanceof ShieldItem || living.getOffHandStack().getItem() instanceof ShieldItem;
      }

      return false;
   }

   public static double reach(Vec3d eye, Box box) {
      return eye.distanceTo(clampToBox(eye, box));
   }

   public static double reach(Entity target) {
      return reach(mc.player.getCameraPosVec(1.0F), target.getBoundingBox());
   }

   /**
    * True unless waiting one more tick is clearly safe: we will not touch down within two
    * ticks and the target stays well inside reach next tick. Waiting earns roughly one
    * block of fall per tick, missing the window loses the whole smash, so this leans early.
    */
   public static boolean lastChance(Entity target, double range) {
      Vec3d v = mc.player.getVelocity();
      double dy1 = v.y;
      double dy2 = dy1 + (dy1 - GRAVITY) * DRAG_Y;
      Box self = mc.player.getBoundingBox();
      if (!mc.world.isSpaceEmpty(mc.player, self.offset(v.x, dy1, v.z))
         || !mc.world.isSpaceEmpty(mc.player, self.offset(v.x * 1.9, dy2, v.z * 1.9))) {
         return true;
      }

      Vec3d eye = mc.player.getCameraPosVec(1.0F).add(v.x, dy1, v.z);
      Box box = target.getBoundingBox()
         .offset(target.getX() - target.lastX, target.getY() - target.lastY, target.getZ() - target.lastZ);
      return reach(eye, box) > range - WAIT_MARGIN;
   }

   /**
    * Rotates (silently) onto the best point of the hitbox, swaps to the weapon and attacks.
    * The aim point is the reachable point with a clear line of sight, so a block edge between
    * us and them cannot get the hit rejected by a line-of-sight anticheat check.
    */
   public static boolean strike(String id, int rotPriority, Entity target, Result weapon, Swap mode, boolean rotate, boolean swing, double maxReach, boolean requireClear) {
      Vec3d eye = mc.player.getCameraPosVec(1.0F);
      Vec3d point;
      if (requireClear) {
         // too many blocks between us and them: don't swing until there is a clear shot
         point = clearAimPoint(eye, target.getBoundingBox(), maxReach);
         if (point == null) {
            return false;
         }
      } else {
         point = aimPoint(eye, target.getBoundingBox(), maxReach);
      }

      if (rotate) {
         float[] ang = MathUtil.calcAngle(eye, point);
         Phantom.ROTATION_MANAGER.submit(new RotationRequest(id, rotPriority, ang[0], ang[1], RotationRequest.Mode.SILENT, false, true));
      }

      boolean[] sent = new boolean[1];
      Runnable hit = () -> {
         mc.interactionManager.attackEntity(mc.player, target);
         if (swing) {
            mc.player.swingHand(Hand.MAIN_HAND);
         }

         sent[0] = true;
      };

      if (weapon.holding() || mode == Swap.NONE) {
         hit.run();
      } else if (mode == Swap.NORMAL) {
         InventoryUtil.swap(weapon.slot());
         hit.run();
      } else {
         InventoryUtil.withSwap(weapon, hit);
      }

      return sent[0];
   }

   /**
    * The point on the target's hitbox to aim the hit at: the reachable point with a clear line
    * of sight, or the plain closest point if nothing is clear (so we still swing rather than
    * stall). Use {@link #clearAimPoint} instead when a blocked shot should be skipped entirely.
    */
   public static Vec3d aimPoint(Vec3d eye, Box box, double maxReach) {
      Vec3d clear = clearAimPoint(eye, box, maxReach);
      return clear != null ? clear : clampToBox(eye, box.contract(0.05));
   }

   /**
    * The closest point on the target's hitbox (within reach) with a clear line of sight, or
    * null when every point is blocked by blocks. Samples a grid over the box. A null means the
    * mace cannot land through the cover, so the caller should wait instead of swinging.
    */
   public static Vec3d clearAimPoint(Vec3d eye, Box box, double maxReach) {
      Box b = box.contract(0.05);
      double limit = maxReach + 0.05;
      Vec3d best = null;
      double bestDist = Double.MAX_VALUE;

      for (double fx = 0.0; fx <= 1.0 + 1.0E-6; fx += 0.25) {
         for (double fy = 0.0; fy <= 1.0 + 1.0E-6; fy += 0.25) {
            for (double fz = 0.0; fz <= 1.0 + 1.0E-6; fz += 0.25) {
               Vec3d p = new Vec3d(
                  b.minX + (b.maxX - b.minX) * fx,
                  b.minY + (b.maxY - b.minY) * fy,
                  b.minZ + (b.maxZ - b.minZ) * fz
               );
               double d = eye.distanceTo(p);
               if (d <= limit && d < bestDist && hasLineOfSight(eye, p)) {
                  bestDist = d;
                  best = p;
               }
            }
         }
      }

      return best;
   }

   /** True when at least one point of the box is within reach and visible (no blocks in the way). */
   public static boolean canReachThroughBlocks(Vec3d eye, Box box, double maxReach) {
      return clearAimPoint(eye, box, maxReach) != null;
   }

   /**
    * Lenient cover check: true if any point down the target's centre line (feet, chest, head)
    * can be seen from the eye. Used to decide whether a dive is worth it - a fully boxed-in
    * target is not visible from anywhere so we wait, but an open target in the air or on the
    * ground always passes (the precise reach + line-of-sight is still enforced at hit time).
    */
   public static boolean targetVisible(Vec3d eye, Box box) {
      double cx = (box.minX + box.maxX) * 0.5;
      double cz = (box.minZ + box.maxZ) * 0.5;
      double minY = box.minY;
      double maxY = box.maxY;

      for (double f = 0.2; f <= 0.9 + 1.0E-6; f += 0.35) {
         if (hasLineOfSight(eye, new Vec3d(cx, minY + (maxY - minY) * f, cz))) {
            return true;
         }
      }

      return false;
   }

   /** No solid block between the eye and the point (fluids ignored). */
   public static boolean hasLineOfSight(Vec3d eye, Vec3d point) {
      BlockHitResult r = mc.world.raycast(new RaycastContext(eye, point, ShapeType.OUTLINE, FluidHandling.NONE, mc.player));
      return r.getPos().squaredDistanceTo(eye) >= point.squaredDistanceTo(eye) - 1.0E-4;
   }

   public static Vec3d clampToBox(Vec3d point, Box box) {
      return new Vec3d(
         MathHelper.clamp(point.x, box.minX, box.maxX),
         MathHelper.clamp(point.y, box.minY, box.maxY),
         MathHelper.clamp(point.z, box.minZ, box.maxZ)
      );
   }

   /** Client-side copy of the server's fall distance (gliding, water, climbing and ground reset it). */
   public static final class FallTracker {
      private double lastY = Double.NaN;
      private float fall;

      public void reset() {
         this.lastY = Double.NaN;
         this.fall = 0.0F;
      }

      public void tick() {
         double y = mc.player.getY();
         if (mc.player.isOnGround()
            || mc.player.isTouchingWater()
            || mc.player.isSubmergedInWater()
            || mc.player.isClimbing()
            || mc.player.isGliding()
            || mc.player.getAbilities().flying
            || Double.isNaN(this.lastY)) {
            this.lastY = y;
            this.fall = 0.0F;
            return;
         }

         if (y < this.lastY) {
            this.fall += (float)(this.lastY - y);
         }

         this.lastY = y;
      }

      public float get() {
         return this.fall;
      }
   }
}
