package com.phantom.modules.impl.combat;

import java.awt.Color;
import java.util.HashMap;
import java.util.Map;
import java.util.Map.Entry;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.DamageUtil;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockPos.Mutable;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Direction.Type;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.Difficulty;
import com.phantom.Phantom;
import com.phantom.event.impl.entity.player.TickEvent;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.Module;
import com.phantom.modules.impl.client.TargetsModule;
import com.phantom.settings.Setting;
import com.phantom.manager.RotationRequest;
import com.phantom.util.MathUtil;
import com.phantom.util.PlaceUtil;
import com.phantom.util.inventory.InventoryUtil;
import com.phantom.util.inventory.Result;
import com.phantom.util.inventory.ResultType;
import com.phantom.util.render.RenderUtil;

public class PistonCrystalModule extends Module {
   private static final String ROTATION_ID = "PistonCrystal";
   private static final int ROTATION_PRIORITY = 70;
   private static final double TARGET_RANGE = 10.0;
   private static final double TARGET_RANGE_SQ = 100.0;
   private static final double PLACE_RANGE = 5.0;
   private static final double PLACE_RANGE_SQ = 25.0;
   private static final double BREAK_RANGE = 3.0;
   private static final double BREAK_RANGE_SQ = 9.0;
   private static final double NUDGE = 0.0625;
   private final Setting<Double> minDamage = this.num("MinDamage", Double.valueOf(6.0), Double.valueOf(0.0), Double.valueOf(36.0)).setPage("General");
   private final Setting<Double> maxSelfDamage = this.num("MaxSelfDamage", Double.valueOf(8.0), Double.valueOf(0.0), Double.valueOf(36.0)).setPage("General");
   private final Setting<Integer> delay = this.num("Delay", Integer.valueOf(10), Integer.valueOf(0), Integer.valueOf(20)).setPage("General");
   private final Setting<Boolean> offhandPlace = this.bool("OffhandPlace", true).setPage("General");
   private final Setting<Boolean> autoBase = this.bool("AutoBase", true).setPage("General");
   private final Setting<Boolean> render = this.bool("Render", true).setPage("Render");
   private final Setting<Float> fadeTime = this.num("FadeTime", Float.valueOf(0.2F), Float.valueOf(0.05F), Float.valueOf(2.0F)).setPage("Render");
   private final Setting<Color> fillColor = this.color("FillColor", 122, 184, 245, 148).setPage("Render");
   private final Setting<Color> outlineColor = this.color("OutlineColor", 122, 184, 245, 148).setPage("Render");
   private final Map<BlockPos, Integer> renderMap = new HashMap<>();
   private final Map<BlockPos, Integer> placedContraption = new HashMap<>();
   private PistonCrystalModule.Setup pending;
   private int delayTicks;
   private int rotateHeld;
   private float lastDamage;
   private BlockPos lastHead;
   private int breakScanTicks;
   private TargetsModule targetsModule;
   private OffhandModule offhandModule;
   private final Mutable rayCursor = new Mutable();

   public PistonCrystalModule() {
      super("PistonCrystal", "Pushes a crystal over a surrounded target with a piston and explodes it.", Module.Category.COMBAT);
   }

   @Override
   public void onEnable() {
      this.resetState();
      this.delayTicks = this.delay.getValue();
   }

   @Override
   public void onDisable() {
      Phantom.ROTATION_MANAGER.cancel("PistonCrystal");
      this.resetState();
   }

   private void resetState() {
      this.pending = null;
      this.delayTicks = 0;
      this.rotateHeld = 0;
      this.lastDamage = 0.0F;
      this.lastHead = null;
      this.breakScanTicks = 0;
      this.renderMap.clear();
      this.placedContraption.clear();
   }

   @Subscribe
   private void onTick(TickEvent event) {
      if (!nullCheck() && !mc.player.isDead()) {
         int fadeTicks = (int)(this.fadeTime.getValue() * 20.0F);
         int now = mc.player.age;
         this.renderMap.entrySet().removeIf(e -> now - e.getValue() > fadeTicks);
         this.placedContraption.entrySet().removeIf(e -> now - e.getValue() > 60);
         if (this.offhandModule == null) {
            this.offhandModule = Phantom.MODULE_MANAGER.getModuleByClass(OffhandModule.class);
         }

         if (this.offhandModule == null || !this.offhandModule.shouldDeferForEat()) {
            if (this.lastHead != null && this.breakScanTicks > 0) {
               this.breakCrystalsAround(this.lastHead);
               this.breakScanTicks--;
               if (this.breakScanTicks <= 0) {
                  this.lastHead = null;
               }
            }

            if (this.delayTicks < this.delay.getValue()) {
               this.delayTicks++;
            } else {
               int pistonSlot = this.pistonSlot();
               int redstoneSlot = this.hotbarSlotOf(Items.REDSTONE_BLOCK);
               int crystalSlot = this.hotbarSlotOf(Items.END_CRYSTAL);
               if (pistonSlot >= 0 && redstoneSlot >= 0 && crystalSlot >= 0) {
                  PistonCrystalModule.Setup setup = this.findSetup(pistonSlot, redstoneSlot, crystalSlot);
                  if (setup == null) {
                     this.clearPending();
                  } else if (!this.breakCrystalsAround(setup.head())) {
                     if (this.pending == null || this.pending.dir() != setup.dir()) {
                        this.rotateHeld = 0;
                     }

                     this.pending = setup;
                     Phantom.ROTATION_MANAGER
                        .submit(new RotationRequest("PistonCrystal", 70, setup.dir().getPositiveHorizontalDegrees(), 0.0F, RotationRequest.Mode.MOTION, true, false));
                     if (Phantom.ROTATION_MANAGER.isCompleted("PistonCrystal")) {
                        this.rotateHeld++;
                     } else {
                        this.rotateHeld = 0;
                     }

                     if (this.rotateHeld >= 2) {
                        this.place(setup, pistonSlot, redstoneSlot, crystalSlot);
                     }
                  }
               } else {
                  this.clearPending();
                  this.lastDamage = 0.0F;
               }
            }
         }
      }
   }

   private void clearPending() {
      if (this.pending != null) {
         Phantom.ROTATION_MANAGER.cancel("PistonCrystal");
         this.pending = null;
      }

      this.rotateHeld = 0;
      this.lastDamage = 0.0F;
   }

   private void place(PistonCrystalModule.Setup setup, int pistonSlot, int redstoneSlot, int crystalSlot) {
      int obsidianSlot = -1;
      if (setup.placeBase()) {
         obsidianSlot = this.hotbarSlotOf(Items.OBSIDIAN);
         if (obsidianSlot < 0) {
            return;
         }
      }

      if (!setup.placeBase() || Phantom.PLACEMENT_MANAGER.placeDirect(setup.base(), null, obsidianSlot)) {
         if (Phantom.PLACEMENT_MANAGER.placeDirect(setup.piston(), null, pistonSlot)) {
            if (setup.placeRedstone()) {
               Phantom.PLACEMENT_MANAGER.placeDirect(setup.redstone(), null, redstoneSlot);
            }

            this.placeCrystal(setup.base(), crystalSlot);
            int tick = mc.player.age;
            if (setup.placeBase()) {
               this.renderMap.put(setup.base(), tick);
               this.placedContraption.put(setup.base(), tick);
            }

            this.renderMap.put(setup.piston(), tick);
            this.placedContraption.put(setup.piston(), tick);
            if (setup.placeRedstone()) {
               this.renderMap.put(setup.redstone(), tick);
               this.placedContraption.put(setup.redstone(), tick);
            }

            this.renderMap.put(setup.crystal(), tick);
            Phantom.ROTATION_MANAGER.cancel("PistonCrystal");
            this.pending = null;
            this.rotateHeld = 0;
            this.lastHead = setup.head();
            this.breakScanTicks = 3;
            this.delayTicks = 0;
         }
      }
   }

   private void placeCrystal(BlockPos base, int slot) {
      if (this.offhandPlace.getValue()) {
         Phantom.PLACEMENT_MANAGER.placeCrystalOffhand(base, slot, true);
      } else {
         Phantom.PLACEMENT_MANAGER.placeCrystal(base, slot, true);
      }
   }

   public boolean isOwnPistonBlock(BlockPos pos) {
      return this.placedContraption.containsKey(pos);
   }

   private boolean breakCrystalsAround(BlockPos head) {
      Vec3d eye = mc.player.getEyePos();
      Box area = new Box(head).expand(1.0);
      boolean found = false;

      for (EndCrystalEntity crystal : mc.world.getEntitiesByClass(EndCrystalEntity.class, area, e -> true)) {
         found = true;
         if (!(distSqToBox(eye, crystal.getBoundingBox()) > 9.0)) {
            this.breakCrystal(crystal);
         }
      }

      return found;
   }

   private void breakCrystal(EndCrystalEntity crystal) {
      Vec3d eyePos = mc.player.getCameraPosVec(1.0F);
      Vec3d hit = this.closestPointOnBox(eyePos, crystal.getBoundingBox());
      float[] angles = MathUtil.calcAngle(eyePos, hit);
      if (this.canHitCrystal(crystal, angles[0], angles[1])) {
         Phantom.ROTATION_MANAGER.submit(new RotationRequest("PistonCrystal_break", 60, angles[0], angles[1], RotationRequest.Mode.SILENT));
         mc.interactionManager.attackEntity(mc.player, crystal);
         mc.player.networkHandler.sendPacket(new HandSwingC2SPacket(Hand.MAIN_HAND));
      }
   }

   private boolean canHitCrystal(EndCrystalEntity crystal, float yaw, float pitch) {
      Box bb = crystal.getBoundingBox();
      Vec3d eye = mc.player.getCameraPosVec(1.0F);
      if (bb.contains(eye)) {
         return true;
      } else {
         Vec3d look = this.getLookVector(yaw, pitch);
         Vec3d reachEnd = eye.add(look.multiply(3.0));
         return bb.raycast(eye, reachEnd).isPresent();
      }
   }

   private PistonCrystalModule.Setup findSetup(int pistonSlot, int redstoneSlot, int crystalSlot) {
      PlayerEntity target = this.findTarget();
      if (target == null) {
         this.lastDamage = 0.0F;
         return null;
      } else {
         PistonCrystalModule.ArmorProfile targetProfile = this.profileOf(target);
         PistonCrystalModule.ArmorProfile selfProfile = this.profileOf(mc.player);
         Difficulty diff = mc.world.getDifficulty();
         Vec3d eye = mc.player.getEyePos();
         Box bb = target.getBoundingBox();
         int minX = MathHelper.floor(bb.minX);
         int maxX = MathHelper.floor(bb.maxX - 1.0E-7);
         int minY = MathHelper.floor(bb.minY);
         int maxY = MathHelper.floor(bb.maxY - 1.0E-7);
         int minZ = MathHelper.floor(bb.minZ);
         int maxZ = MathHelper.floor(bb.maxZ - 1.0E-7);
         PistonCrystalModule.Setup best = null;
         Mutable cursor = new Mutable();
         boolean lowPose = target.getHeight() <= 1.0F;

         for (int bx = minX; bx <= maxX; bx++) {
            for (int by = minY; by <= maxY; by++) {
               for (int bz = minZ; bz <= maxZ; bz++) {
                  cursor.set(bx, by, bz);
                  BlockPos cell = cursor.toImmutable();
                  BlockPos[] heads = lowPose ? new BlockPos[]{cell, cell.up()} : new BlockPos[]{cell.up()};

                  for (BlockPos head : heads) {
                     for (Direction dir : Type.HORIZONTAL) {
                        PistonCrystalModule.Setup side = this.sideSetup(target, targetProfile, selfProfile, diff, head, dir, eye);
                        if (side != null && (best == null || side.damage() > best.damage())) {
                           best = side;
                        }

                        PistonCrystalModule.Setup top = this.topSetup(target, targetProfile, selfProfile, diff, head, dir, eye);
                        if (top != null && (best == null || top.damage() > best.damage())) {
                           best = top;
                        }
                     }
                  }
               }
            }
         }

         this.lastDamage = best != null ? best.damage() : 0.0F;
         return best;
      }
   }

   private PistonCrystalModule.Setup sideSetup(
      PlayerEntity target,
      PistonCrystalModule.ArmorProfile targetProfile,
      PistonCrystalModule.ArmorProfile selfProfile,
      Difficulty diff,
      BlockPos head,
      Direction dir,
      Vec3d eye
   ) {
      BlockPos crystalPos = head.offset(dir);
      BlockPos base = crystalPos.down();
      BlockPos pistonPos = head.offset(dir, 2);
      boolean placeBase = this.needsBase(base);
      if (placeBase && !this.canAutoBase(base)) {
         return null;
      } else if (!mc.world.getBlockState(crystalPos).isAir()) {
         return null;
      } else if (!mc.world.getBlockState(head).isAir()) {
         return null;
      } else {
         Vec3d explosionPos = new Vec3d((double)head.getX() + 0.5, (double)head.getY(), (double)head.getZ() + 0.5);
         return this.buildSetup(target, targetProfile, selfProfile, diff, head, dir, crystalPos, base, pistonPos, explosionPos, eye, placeBase);
      }
   }

   private PistonCrystalModule.Setup topSetup(
      PlayerEntity target,
      PistonCrystalModule.ArmorProfile targetProfile,
      PistonCrystalModule.ArmorProfile selfProfile,
      Difficulty diff,
      BlockPos head,
      Direction dir,
      Vec3d eye
   ) {
      BlockPos base = head.offset(dir);
      BlockPos crystalPos = base.up();
      BlockPos pistonPos = crystalPos.offset(dir);
      boolean placeBase = this.needsBase(base);
      if (placeBase && !this.canAutoBase(base)) {
         return null;
      } else if (!mc.world.getBlockState(crystalPos).isAir()) {
         return null;
      } else {
         BlockPos dest = head.up();
         Vec3d explosionPos = mc.world.getBlockState(dest).isAir()
            ? new Vec3d((double)dest.getX() + 0.5, (double)dest.getY(), (double)dest.getZ() + 0.5)
            : new Vec3d(
               (double)crystalPos.getX() + 0.5 - (double)dir.getOffsetX() * 0.5,
               (double)crystalPos.getY(),
               (double)crystalPos.getZ() + 0.5 - (double)dir.getOffsetZ() * 0.5
            );
         return this.buildSetup(target, targetProfile, selfProfile, diff, head, dir, crystalPos, base, pistonPos, explosionPos, eye, placeBase);
      }
   }

   private boolean needsBase(BlockPos base) {
      BlockState s = mc.world.getBlockState(base);
      return !s.isOf(Blocks.OBSIDIAN) && !s.isOf(Blocks.BEDROCK);
   }

   private boolean canAutoBase(BlockPos base) {
      return this.autoBase.getValue() && this.hotbarSlotOf(Items.OBSIDIAN) >= 0 && PlaceUtil.canPlace(base);
   }

   private PistonCrystalModule.Setup buildSetup(
      PlayerEntity target,
      PistonCrystalModule.ArmorProfile targetProfile,
      PistonCrystalModule.ArmorProfile selfProfile,
      Difficulty diff,
      BlockPos head,
      Direction dir,
      BlockPos crystalPos,
      BlockPos base,
      BlockPos pistonPos,
      Vec3d explosionPos,
      Vec3d eye,
      boolean placeBase
   ) {
      if (!PlaceUtil.canPlace(pistonPos)) {
         return null;
      } else if (placeBase && !PlaceUtil.canPlace(base)) {
         return null;
      } else {
         Box crystalBox = new Box(
            explosionPos.x - 1.0,
            explosionPos.y,
            explosionPos.z - 1.0,
            explosionPos.x + 1.0,
            explosionPos.y + 2.0,
            explosionPos.z + 1.0
         );
         if (distSqToBox(eye, crystalBox) > 9.0) {
            return null;
         } else {
            float targetDmg = this.calcDamage(target, targetProfile, diff, explosionPos, placeBase ? base : null);
            if ((double)targetDmg < this.minDamage.getValue()) {
               return null;
            } else {
               float selfDmg = this.calcDamage(mc.player, selfProfile, diff, explosionPos, null);
               if ((double)selfDmg > this.maxSelfDamage.getValue()) {
                  return null;
               } else {
                  PistonCrystalModule.RedstoneSpot redstone = this.findRedstoneSpot(pistonPos, dir, explosionPos, eye);
                  return redstone == null
                     ? null
                     : new PistonCrystalModule.Setup(dir, pistonPos, redstone.pos(), crystalPos, base, head, redstone.place(), placeBase, targetDmg);
               }
            }
         }
      }
   }

   private PistonCrystalModule.RedstoneSpot findRedstoneSpot(BlockPos pistonPos, Direction dir, Vec3d explosionPos, Vec3d eye) {
      BlockPos above = pistonPos.up();
      BlockPos inDir = pistonPos.offset(dir);
      BlockPos cw = pistonPos.offset(dir.rotateYClockwise());
      BlockPos ccw = pistonPos.offset(dir.rotateYCounterclockwise());
      BlockPos below = pistonPos.down();
      if (mc.world.getBlockState(above).isOf(Blocks.REDSTONE_BLOCK)) {
         return new PistonCrystalModule.RedstoneSpot(above, false);
      } else if (mc.world.getBlockState(inDir).isOf(Blocks.REDSTONE_BLOCK)) {
         return new PistonCrystalModule.RedstoneSpot(inDir, false);
      } else if (mc.world.getBlockState(cw).isOf(Blocks.REDSTONE_BLOCK)) {
         return new PistonCrystalModule.RedstoneSpot(cw, false);
      } else if (mc.world.getBlockState(ccw).isOf(Blocks.REDSTONE_BLOCK)) {
         return new PistonCrystalModule.RedstoneSpot(ccw, false);
      } else if (mc.world.getBlockState(below).isOf(Blocks.REDSTONE_BLOCK)) {
         return new PistonCrystalModule.RedstoneSpot(below, false);
      } else {
         BlockPos fallback = null;

         for (BlockPos pos : new BlockPos[]{above, inDir, cw, ccw, below}) {
            if (PlaceUtil.canPlace(pos) && !(eye.squaredDistanceTo(Vec3d.ofCenter(pos)) > 25.0)) {
               if (this.redstoneSafe(pos, explosionPos)) {
                  return new PistonCrystalModule.RedstoneSpot(pos, true);
               }

               if (fallback == null) {
                  fallback = pos;
               }
            }
         }

         return fallback == null ? null : new PistonCrystalModule.RedstoneSpot(fallback, true);
      }
   }

   private boolean redstoneSafe(BlockPos pos, Vec3d explosionPos) {
      Vec3d to = Vec3d.ofCenter(pos);
      if (explosionPos.squaredDistanceTo(to) > 36.0) {
         return true;
      } else {
         Vec3d diff = to.subtract(explosionPos);
         int steps = (int)Math.ceil(diff.length() / 0.25);
         long last = Long.MIN_VALUE;

         for (int i = 1; i < steps; i++) {
            double s = (double)i / (double)steps;
            this.rayCursor
               .set(
                  MathHelper.floor(explosionPos.x + diff.x * s),
                  MathHelper.floor(explosionPos.y + diff.y * s),
                  MathHelper.floor(explosionPos.z + diff.z * s)
               );
            long key = this.rayCursor.asLong();
            if (key != last) {
               last = key;
               if (this.rayCursor.equals(pos)) {
                  break;
               }

               if (mc.world.getBlockState(this.rayCursor).getBlock().getBlastResistance() >= 600.0F) {
                  return true;
               }
            }
         }

         return false;
      }
   }

   private double calcExposure(Vec3d source, Box box, BlockPos phantomBase) {
      double dx = box.getLengthX();
      double dy = box.getLengthY();
      double dz = box.getLengthZ();
      int steps = 2;
      int total = 0;
      int unblocked = 0;

      for (int xi = 0; xi <= steps; xi++) {
         for (int yi = 0; yi <= steps; yi++) {
            for (int zi = 0; zi <= steps; zi++) {
               Vec3d point = new Vec3d(
                  box.minX + dx * (double)xi / (double)steps,
                  box.minY + dy * (double)yi / (double)steps,
                  box.minZ + dz * (double)zi / (double)steps
               );
               if (!this.explosionBlocked(point, source, phantomBase)) {
                  unblocked++;
               }

               total++;
            }
         }
      }

      return total == 0 ? 0.0 : (double)unblocked / (double)total;
   }

   private boolean explosionBlocked(Vec3d from, Vec3d to, BlockPos phantomBase) {
      Vec3d diff = to.subtract(from);
      int steps = (int)Math.ceil(diff.length() / 0.25);
      long last = Long.MIN_VALUE;

      for (int i = 1; i < steps; i++) {
         double s = (double)i / (double)steps;
         this.rayCursor
            .set(
               MathHelper.floor(from.x + diff.x * s),
               MathHelper.floor(from.y + diff.y * s),
               MathHelper.floor(from.z + diff.z * s)
            );
         long key = this.rayCursor.asLong();
         if (key != last) {
            last = key;
            if (phantomBase != null && this.rayCursor.equals(phantomBase)) {
               return true;
            }

            if (mc.world.getBlockState(this.rayCursor).getBlock().getBlastResistance() >= 600.0F) {
               return true;
            }
         }
      }

      return false;
   }

   private float calcDamage(PlayerEntity target, PistonCrystalModule.ArmorProfile profile, Difficulty diff, Vec3d explosionPos, BlockPos phantomBase) {
      double distSq = target.getEntityPos().squaredDistanceTo(explosionPos);
      if (distSq > 144.0) {
         return 0.0F;
      } else {
         double exposure = this.calcExposure(explosionPos, target.getBoundingBox(), phantomBase);
         if (exposure <= 0.0) {
            return 0.0F;
         } else {
            double impact = (1.0 - Math.sqrt(distSq) / 12.0) * exposure;
            if (impact <= 0.0) {
               return 0.0F;
            } else {
               float damage = (float)((impact * impact + impact) / 2.0 * 7.0 * 12.0 + 1.0);
               switch (diff) {
                  case EASY:
                     damage = Math.min(damage / 2.0F + 1.0F, damage);
                     break;
                  case HARD:
                     damage *= 1.5F;
               }

               float i = 2.0F + profile.toughness() / 4.0F;
               float j = MathHelper.clamp(profile.armor() - damage / i, profile.armor() * 0.2F, 20.0F);
               damage *= 1.0F - j / 25.0F;
               damage *= profile.resistanceMul();
               damage = DamageUtil.getInflictedDamage(damage, (float)profile.protPoints());
               return Math.max(damage, 0.0F);
            }
         }
      }
   }

   private PistonCrystalModule.ArmorProfile profileOf(PlayerEntity target) {
      float armor = (float)target.getAttributeValue(EntityAttributes.ARMOR);
      float tough = (float)target.getAttributeValue(EntityAttributes.ARMOR_TOUGHNESS);
      float resistanceMul = 1.0F;
      StatusEffectInstance res = target.getStatusEffect(StatusEffects.RESISTANCE);
      if (res != null) {
         resistanceMul = 1.0F - 0.2F * (float)(res.getAmplifier() + 1);
      }

      int protPoints = 0;
      if (!target.getEquippedStack(EquipmentSlot.HEAD).isEmpty()) {
         protPoints += 4;
      }

      if (!target.getEquippedStack(EquipmentSlot.CHEST).isEmpty()) {
         protPoints += 4;
      }

      if (!target.getEquippedStack(EquipmentSlot.LEGS).isEmpty()) {
         protPoints += 8;
      }

      if (!target.getEquippedStack(EquipmentSlot.FEET).isEmpty()) {
         protPoints += 4;
      }

      return new PistonCrystalModule.ArmorProfile(armor, tough, resistanceMul, protPoints);
   }

   private PlayerEntity findTarget() {
      if (this.targetsModule == null) {
         this.targetsModule = Phantom.MODULE_MANAGER.getModuleByClass(TargetsModule.class);
      }

      PlayerEntity best = null;
      double bestSq = Double.MAX_VALUE;

      for (PlayerEntity p : mc.world.getPlayers()) {
         if (p != mc.player && !p.isDead() && (this.targetsModule == null || this.targetsModule.isValidPlayerTarget(p)) && !this.isPhased(p)) {
            double dSq = mc.player.squaredDistanceTo(p);
            if (!(dSq > 100.0) && !(dSq >= bestSq)) {
               bestSq = dSq;
               best = p;
            }
         }
      }

      return best;
   }

   private boolean isPhased(PlayerEntity target) {
      Box bb = target.getBoundingBox().contract(0.001);
      int minX = MathHelper.floor(bb.minX);
      int maxX = MathHelper.floor(bb.maxX);
      int minY = MathHelper.floor(bb.minY);
      int maxY = MathHelper.floor(bb.maxY);
      int minZ = MathHelper.floor(bb.minZ);
      int maxZ = MathHelper.floor(bb.maxZ);
      Mutable cursor = new Mutable();

      for (int x = minX; x <= maxX; x++) {
         for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
               cursor.set(x, y, z);
               BlockState state = mc.world.getBlockState(cursor);
               if (!state.isAir()) {
                  VoxelShape shape = state.getCollisionShape(mc.world, cursor);
                  if (!shape.isEmpty() && shape.getBoundingBox().offset((double)x, (double)y, (double)z).intersects(bb)) {
                     return true;
                  }
               }
            }
         }
      }

      return false;
   }

   private Vec3d closestPointOnBox(Vec3d eye, Box box) {
      boolean minX = eye.x < box.minX;
      boolean maxX = eye.x > box.maxX;
      boolean minZ = eye.z < box.minZ;
      boolean maxZ = eye.z > box.maxZ;
      double x = MathHelper.clamp(eye.x, box.minX, box.maxX);
      double y = MathHelper.clamp(eye.y, box.minY, box.maxY);
      double z = MathHelper.clamp(eye.z, box.minZ, box.maxZ);
      if (minX) {
         x += 0.0625;
      } else if (maxX) {
         x -= 0.0625;
      }

      if (minZ) {
         z += 0.0625;
      } else if (maxZ) {
         z -= 0.0625;
      }

      return new Vec3d(x, y, z);
   }

   private static double distSqToBox(Vec3d p, Box box) {
      double dx = p.x < box.minX ? box.minX - p.x : (p.x > box.maxX ? p.x - box.maxX : 0.0);
      double dy = p.y < box.minY ? box.minY - p.y : (p.y > box.maxY ? p.y - box.maxY : 0.0);
      double dz = p.z < box.minZ ? box.minZ - p.z : (p.z > box.maxZ ? p.z - box.maxZ : 0.0);
      return dx * dx + dy * dy + dz * dz;
   }

   private Vec3d getLookVector(float yaw, float pitch) {
      float f = (float)Math.cos((double)(-yaw * (float) (Math.PI / 180.0)) - Math.PI);
      float g = (float)Math.sin((double)(-yaw * (float) (Math.PI / 180.0)) - Math.PI);
      float h = -((float)Math.cos((double)(-pitch * (float) (Math.PI / 180.0))));
      float k = (float)Math.sin((double)(-pitch * (float) (Math.PI / 180.0)));
      return new Vec3d((double)(g * h), (double)k, (double)(f * h));
   }

   private int pistonSlot() {
      int s = this.hotbarSlotOf(Items.PISTON);
      return s >= 0 ? s : this.hotbarSlotOf(Items.STICKY_PISTON);
   }

   private int hotbarSlotOf(Item item) {
      Result r = InventoryUtil.find(item, InventoryUtil.PLACE_SCOPE);
      return r.found() && r.type() != ResultType.OFFHAND ? r.slot() : -1;
   }

   @Override
   public void onRender3D(Render3DEvent event) {
      if (this.render.getValue()) {
         int fadeTicks = (int)(this.fadeTime.getValue() * 20.0F);
         int now = mc.player.age;

         for (Entry<BlockPos, Integer> entry : this.renderMap.entrySet()) {
            int age = now - entry.getValue();
            if (age <= fadeTicks) {
               double t = (double)age / (double)fadeTicks;
               Color fc = Phantom.COLOR_MANAGER.getAccentOrCustom(this.fillColor, new Color(0, 62, 122));
               Color oc = Phantom.COLOR_MANAGER.getAccentOrCustom(this.outlineColor, new Color(0, 62, 122));
               RenderUtil.drawBoxFilled(event.getMatrix(), entry.getKey(), withAlpha(fc, (int)((double)fc.getAlpha() * (1.0 - t))));
               RenderUtil.drawBox(event.getMatrix(), entry.getKey(), withAlpha(oc, (int)((double)oc.getAlpha() * (1.0 - t))), 1.0F);
            }
         }
      }
   }

   private static Color withAlpha(Color c, int a) {
      return new Color(c.getRed(), c.getGreen(), c.getBlue(), MathHelper.clamp(a, 0, 255));
   }

   @Override
   public String getDisplayInfo() {
      return this.lastDamage > 0.0F ? String.format("%.1f", this.lastDamage) : null;
   }

   private static record ArmorProfile(float armor, float toughness, float resistanceMul, int protPoints) {
   }

   private static record RedstoneSpot(BlockPos pos, boolean place) {
   }

   private static record Setup(
      Direction dir,
      BlockPos piston,
      BlockPos redstone,
      BlockPos crystal,
      BlockPos base,
      BlockPos head,
      boolean placeRedstone,
      boolean placeBase,
      float damage
   ) {
   }
}
