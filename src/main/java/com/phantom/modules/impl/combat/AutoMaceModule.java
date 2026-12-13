package com.phantom.modules.impl.combat;

import net.minecraft.client.option.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import com.phantom.Phantom;
import com.phantom.event.impl.entity.player.PreTickEvent;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.Module;
import com.phantom.modules.impl.client.TargetsModule;
import com.phantom.modules.impl.movement.FakeFlyModule;
import com.phantom.settings.Setting;
import com.phantom.manager.RotationRequest;
import com.phantom.util.MaceUtil;
import com.phantom.util.MathUtil;
import com.phantom.util.inventory.Result;
import com.phantom.util.render.RenderUtil;

/**
 * Mace loop flown with FakeFly.
 *
 *   CLIMB - look up toward a point DiveHeight above the target and hold forward; FakeFly
 *           does the elytra + rockets and flies where we look.
 *   DIVE  - look straight at the target and hold forward. Once we have dropped MinFall
 *           blocks and they are inside reach, smash them with the mace (MaceSpoof logic).
 *           Then climb again. Repeats until they die.
 *
 * Runs before FakeFly each tick (higher priority) so the attack packet goes out before
 * FakeFly's start-gliding packet: the server must not see us gliding for the smash.
 *
 * Walls: the hit ignores blocks, only the flight cannot. The dive goes to a planned spot
 * inside reach (see planStrikePoint) and FakeFly's hover stops us there, so we never land
 * on a roof or floor.
 *
 * Fall distance: FakeFly glides every tick, so the usual tracker (reset while gliding)
 * would never count. This one counts consecutive descent and resets on any climb.
 */
public class AutoMaceModule extends Module {
   public static final String ID = "AutoMace";
   private static final int STEER_PRIORITY = 60;
   private static final int STRIKE_ROT_PRIORITY = 100;
   private static final int DIVE_TIMEOUT = 80;
   private static final int FROZEN_LIMIT = 6;
   private static final double PLAN_RADIUS = 2.5;
   private static final double PLAN_STEP = 0.5;
   private static final double REACH_MARGIN = 0.3;

   private final Setting<Double> range = this.num("Range", Double.valueOf(64.0), Double.valueOf(8.0), Double.valueOf(128.0));
   private final Setting<Double> hitRange = this.num("HitRange", Double.valueOf(3.0), Double.valueOf(1.0), Double.valueOf(6.0));
   /** Within this reach the hit goes through blocks (no line of sight needed); 0 = always need a clear shot. */
   private final Setting<Double> wallRange = this.num("WallRange", Double.valueOf(3.0), Double.valueOf(0.0), Double.valueOf(6.0));
   private final Setting<Double> diveHeight = this.num("DiveHeight", Double.valueOf(5.0), Double.valueOf(3.0), Double.valueOf(40.0));
   private final Setting<Double> minFall = this.num("MinFall", Double.valueOf(3.0), Double.valueOf(1.6), Double.valueOf(20.0));
   private final Setting<MaceUtil.Swap> swap = this.mode("Swap", MaceUtil.Swap.SILENT);
   private final Setting<Boolean> axeVsShield = this.bool("AxeVsShield", true);
   private final Setting<Boolean> maxDamage = this.bool("MaxDamage", true);
   private final Setting<Boolean> autoFakeFly = this.bool("AutoFakeFly", true);
   private final Setting<Boolean> rotate = this.bool("Rotate", true);
   private final Setting<Boolean> swing = this.bool("Swing", true);
   private final Setting<Boolean> render = this.bool("Render", true);

   private Phase phase = Phase.IDLE;
   private Entity target;
   private int phaseTicks;
   private int strikes;
   private boolean axeNext = true;
   private boolean steering;
   private boolean holdingForward;
   private boolean enabledFakeFly;
   private double lastY = Double.NaN;
   private double descent;
   private boolean hasPoint;
   private double offX;
   private double offZ;
   private double pointY;
   private int frozenTicks;

   public AutoMaceModule() {
      super("AutoMace", "Flies at the target with FakeFly, smashes them with the mace, climbs and repeats.", Module.Category.COMBAT);
   }

   @Override
   public void onEnable() {
      this.phase = Phase.IDLE;
      this.target = null;
      this.strikes = 0;
      this.axeNext = true;
      this.resetDescent();
      this.enabledFakeFly = false;
   }

   @Override
   public void onDisable() {
      this.stopSteering();
      this.releaseForward();
      FakeFlyModule fakeFly = Phantom.MODULE_MANAGER.getModuleByClass(FakeFlyModule.class);
      // only switch it back off on the ground; turning FakeFly off mid-air drops the player
      if (this.enabledFakeFly && fakeFly != null && fakeFly.isEnabled() && !nullCheck() && mc.player.isOnGround()) {
         fakeFly.disable();
      }

      this.enabledFakeFly = false;
      this.target = null;
      this.phase = Phase.IDLE;
   }

   private void enter(Phase next) {
      this.phase = next;
      this.phaseTicks = 0;
   }

   @Subscribe(priority = 10)
   private void onPreTick(PreTickEvent event) {
      if (nullCheck() || mc.interactionManager == null || mc.getNetworkHandler() == null || mc.player.isDead()) {
         this.idle();
         return;
      }

      this.trackDescent();
      this.phaseTicks++;
      this.updateTarget();
      Result mace = MaceUtil.findMace(this.swap.getValue());
      if (this.target == null || mace == null) {
         this.idle();
         return;
      }

      FakeFlyModule fakeFly = Phantom.MODULE_MANAGER.getModuleByClass(FakeFlyModule.class);
      if (fakeFly == null) {
         this.idle();
         return;
      }

      if (!fakeFly.isEnabled()) {
         if (!this.autoFakeFly.getValue()) {
            this.idle();
            return;
         }

         fakeFly.enable();
         this.enabledFakeFly = true;
      }

      if (this.phase == Phase.IDLE) {
         this.enter(Phase.CLIMB);
      }

      if (this.phase == Phase.CLIMB) {
         this.tickClimb();
      } else {
         this.tickDive(mace);
      }
   }

   private void idle() {
      this.stopSteering();
      this.releaseForward();
      this.phase = Phase.IDLE;
   }

   // ---------------------------------------------------------------- strike point

   /**
    * Finds where to dive to: an open-air spot whose eye is inside reach of the target, at
    * the bottom of a clear column from dive height. Walls and roofs between us and them do
    * not matter for the hit, only for the flight path. Prefers the deepest drop, then the
    * spot closest to straight above them. Stored relative to the target so it follows them.
    */
   private boolean planStrikePoint() {
      Box tb = this.target.getBoundingBox();
      double tx = this.target.getX();
      double tz = this.target.getZ();
      double topY = tb.maxY + this.diveHeight.getValue();
      double reach = this.hitRange.getValue() - REACH_MARGIN;
      double bestScore = Double.NEGATIVE_INFINITY;
      boolean found = false;

      for (double ox = -PLAN_RADIUS; ox <= PLAN_RADIUS + 1.0E-6; ox += PLAN_STEP) {
         for (double oz = -PLAN_RADIUS; oz <= PLAN_RADIUS + 1.0E-6; oz += PLAN_STEP) {
            double h = Math.sqrt(ox * ox + oz * oz);
            if (h > PLAN_RADIUS) {
               continue;
            }

            double x = tx + ox;
            double z = tz + oz;
            double lowestOk = Double.NaN;
            for (double y = topY; y >= tb.minY - 1.5; y -= PLAN_STEP) {
               if (!mc.world.isSpaceEmpty(mc.player, new Box(x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3))) {
                  break;
               }

               if (MaceUtil.reach(new Vec3d(x, y + 1.62, z), tb) <= reach) {
                  lowestOk = y;
               }
            }

            // only dive on a spot that can actually see the target (lenient: feet/chest/head).
            // A fully boxed-in target is not visible from anywhere, so found stays false and we
            // hover and wait; an open target in the air or on the ground always passes. The exact
            // reach + line of sight for the swing is enforced at hit time (strike requireClear).
            // WallRange: a spot that can't see them is fine too if it is close enough to hit through blocks
            Vec3d spotEye = Double.isNaN(lowestOk) ? null : new Vec3d(x, lowestOk + 1.62, z);
            if (spotEye != null && (MaceUtil.targetVisible(spotEye, tb) || MaceUtil.reach(spotEye, tb) <= this.wallReach())) {
               double score = topY - lowestOk - h * 0.5;
               if (score > bestScore) {
                  bestScore = score;
                  this.offX = ox;
                  this.offZ = oz;
                  this.pointY = lowestOk + 0.25;
                  found = true;
               }
            }
         }
      }

      this.hasPoint = found;
      return found;
   }

   /** The through-walls reach: WallRange, never more than HitRange. */
   private double wallReach() {
      return Math.min(this.wallRange.getValue(), this.hitRange.getValue());
   }

   private Vec3d strikePoint() {
      return new Vec3d(this.target.getX() + this.offX, this.pointY, this.target.getZ() + this.offZ);
   }

   // ---------------------------------------------------------------- climb

   private void tickClimb() {
      if (this.phaseTicks % 5 == 1 || !this.hasPoint) {
         this.planStrikePoint();
      }

      Box tb = this.target.getBoundingBox();
      double topY = tb.maxY + this.diveHeight.getValue();
      double y = mc.player.getY();
      Vec3d col = this.hasPoint ? this.strikePoint() : new Vec3d(this.target.getX(), tb.minY, this.target.getZ());
      double hd = this.horizontalTo(col);

      // high enough and close enough for a dive of at least 45 degrees
      if (this.hasPoint && y >= topY - 0.5 && hd <= Math.max(6.0, y - col.y)) {
         this.resetDescent();
         this.frozenTicks = 0;
         this.enter(Phase.DIVE);
         this.tickDive(MaceUtil.findMace(this.swap.getValue()));
         return;
      }

      Vec3d aim;
      if (y < topY - 0.5) {
         // climb: straight up when over the spot, diagonal toward its column when not
         aim = new Vec3d(col.x, y + Math.max(6.0, hd), col.z);
      } else {
         // high enough but too far out: level flight toward the column
         aim = new Vec3d(col.x, topY, col.z);
      }

      this.steer(MathUtil.calcAngle(mc.player.getCameraPosVec(1.0F), aim));
      this.holdForward();
   }

   // ---------------------------------------------------------------- dive

   private void tickDive(Result mace) {
      if (this.phaseTicks % 2 == 0) {
         this.planStrikePoint();
      }

      Box tb = this.target.getBoundingBox();
      Vec3d eye = mc.player.getCameraPosVec(1.0F);
      double dist = MaceUtil.reach(eye, tb);

      // If they are holding a shield, break it with an axe first (instant weapon swap), then
      // smash with the mace; keep alternating while the shield stays up. The axe hit does not
      // need a fall, so it lands the moment we are in reach.
      Result axe = this.axeVsShield.getValue() && MaceUtil.holdingShield(this.target) ? MaceUtil.findAxe(this.swap.getValue()) : null;
      boolean canAxe = axe != null;
      boolean useAxe = canAxe && this.axeNext;
      Result weapon = useAxe ? axe : mace;

      // Axe hits land the instant we are in reach (just breaking the shield). Mace hits need the
      // fall for the smash bonus. With MaxDamage on we keep falling (more bonus) only while we are
      // still getting CLOSER and in reach, and fire the moment we reach the nearest approach - the
      // deepest fall that still lands - so we never overshoot and climb without hitting.
      boolean fire;
      if (useAxe) {
         fire = true;
      } else if (this.descent < this.minFall.getValue()) {
         fire = false;
      } else if (!this.maxDamage.getValue()) {
         fire = true;
      } else {
         Vec3d v = mc.player.getVelocity();
         double nextDist = MaceUtil.reach(eye.add(v.x, v.y, v.z), tb);
         fire = this.frozenTicks > 0 || nextDist + 0.05 >= dist || MaceUtil.lastChance(this.target, this.hitRange.getValue());
      }

      // inside WallRange the hit may go through blocks; further out it still needs a clear shot
      boolean requireClear = dist > this.wallReach();
      if (weapon != null
         && fire
         && dist <= this.hitRange.getValue()
         && MaceUtil.strike(
            ID, STRIKE_ROT_PRIORITY, this.target, weapon, this.swap.getValue(), this.rotate.getValue(), this.swing.getValue(), this.hitRange.getValue(), requireClear
         )) {
         this.strikes++;
         this.axeNext = canAxe ? !useAxe : true;
         this.resetDescent();
         this.enter(Phase.CLIMB);
         this.tickClimb();
         return;
      }

      if (!this.hasPoint || this.phaseTicks > DIVE_TIMEOUT || mc.player.getY() < tb.minY - 1.5) {
         this.enter(Phase.CLIMB);
         this.tickClimb();
         return;
      }

      // lead the spot by how far they move before we get there
      Vec3d pos = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
      double speed = Math.max(0.5, mc.player.getVelocity().length());
      double toPoint = pos.distanceTo(this.strikePoint());
      double lead = MathHelper.clamp(toPoint / speed, 0.0, 8.0);
      Vec3d aim = this.strikePoint()
         .add((this.target.getX() - this.target.lastX) * lead, 0.0, (this.target.getZ() - this.target.lastZ) * lead);
      this.steer(MathUtil.calcAngle(pos, aim));

      // FakeFly stops dead when no key is held, one tick after the release. Let go just
      // before the spot, or before any block, so we hang in the air instead of landing.
      if (toPoint <= speed + 1.0 || this.blockAhead()) {
         this.releaseForward();
         if (++this.frozenTicks > FROZEN_LIMIT) {
            // stopped but still out of reach: go back up and come in again
            this.enter(Phase.CLIMB);
            this.tickClimb();
         }

         return;
      }

      this.frozenTicks = 0;
      this.holdForward();
   }

   /** A block within two ticks of our current motion. */
   private boolean blockAhead() {
      Vec3d v = mc.player.getVelocity();
      Box box = mc.player.getBoundingBox();
      return !mc.world.isSpaceEmpty(mc.player, box.offset(v.x * 2.0, v.y * 2.0, v.z * 2.0));
   }

   // ---------------------------------------------------------------- fall distance

   private void resetDescent() {
      this.lastY = Double.NaN;
      this.descent = 0.0;
   }

   private void trackDescent() {
      double y = mc.player.getY();
      if (mc.player.isOnGround() || mc.player.isTouchingWater() || mc.player.isClimbing() || Double.isNaN(this.lastY)) {
         this.descent = 0.0;
      } else if (y < this.lastY) {
         this.descent += this.lastY - y;
      } else if (y > this.lastY + 0.05) {
         this.descent = 0.0;
      }

      this.lastY = y;
   }

   // ---------------------------------------------------------------- input

   private void steer(float[] ang) {
      Phantom.ROTATION_MANAGER
         .submit(
            new RotationRequest(ID, STEER_PRIORITY, ang[0], MathHelper.clamp(ang[1], -90.0F, 90.0F), RotationRequest.Mode.MOTION, true, true)
         );
      this.steering = true;
   }

   private void stopSteering() {
      if (this.steering) {
         Phantom.ROTATION_MANAGER.cancel(ID);
         this.steering = false;
      }
   }

   /** FakeFly only flies while a movement key is down, and flies where we look. */
   private void holdForward() {
      mc.options.forwardKey.setPressed(true);
      this.holdingForward = true;
   }

   private void releaseForward() {
      if (this.holdingForward) {
         KeyBinding.updatePressedStates();
         this.holdingForward = false;
      }
   }

   // ---------------------------------------------------------------- targeting

   private double horizontalTo(Vec3d p) {
      double dx = p.x - mc.player.getX();
      double dz = p.z - mc.player.getZ();
      return Math.sqrt(dx * dx + dz * dz);
   }

   private void updateTarget() {
      TargetsModule targets = Phantom.MODULE_MANAGER.getModuleByClass(TargetsModule.class);
      if (targets == null) {
         this.target = null;
         return;
      }

      double max = this.range.getValue();
      Vec3d eye = mc.player.getCameraPosVec(1.0F);
      // stay on the same player until they die or get away
      if (this.target != null
         && this.target.isAlive()
         && !this.target.isRemoved()
         && targets.isValidTarget(this.target)
         && MaceUtil.reach(eye, this.target.getBoundingBox()) <= max * 1.5) {
         return;
      }

      Entity best = null;
      double bestDist = max;
      for (Entity e : mc.world.getEntities()) {
         if (e == mc.player || !e.isAlive() || !targets.isValidTarget(e)) {
            continue;
         }

         double d = MaceUtil.reach(eye, e.getBoundingBox());
         if (d <= bestDist) {
            bestDist = d;
            best = e;
         }
      }

      if (best != this.target) {
         this.strikes = 0;
         this.hasPoint = false;
         this.axeNext = true;
      }

      this.target = best;
   }

   // ---------------------------------------------------------------- render

   @Override
   public void onRender3D(Render3DEvent event) {
      Entity e = this.target;
      if (this.render.getValue() && e != null && !nullCheck()) {
         float pt = event.getDelta();
         double ix = e.lastRenderX + (e.getX() - e.lastRenderX) * (double)pt;
         double iy = e.lastRenderY + (e.getY() - e.lastRenderY) * (double)pt;
         double iz = e.lastRenderZ + (e.getZ() - e.lastRenderZ) * (double)pt;
         Box box = e.getBoundingBox().offset(ix - e.getX(), iy - e.getY(), iz - e.getZ());
         RenderUtil.drawBox(event.getMatrix(), box, Phantom.COLOR_MANAGER.get("ui"), 1.5F);
      }
   }

   @Override
   public String getDisplayInfo() {
      if (nullCheck() || this.target == null) {
         return null;
      }

      String p = this.phase.name().charAt(0) + this.phase.name().substring(1).toLowerCase();
      return this.phase == Phase.DIVE ? String.format("Dive %.1f %d", this.descent, this.strikes) : p + " " + this.strikes;
   }

   public static enum Phase {
      IDLE,
      CLIMB,
      DIVE;
   }
}
