package com.phantom.modules.impl.world;

import java.awt.Color;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.block.BlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket.Action;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Direction.Axis;
import net.minecraft.util.math.Direction.AxisDirection;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import com.phantom.Phantom;
import com.phantom.api.SpeedMineApi;
import com.phantom.event.impl.entity.player.PreTickEvent;
import com.phantom.event.impl.network.AttackBlockEvent;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.Module;
import com.phantom.modules.impl.combat.OffhandModule;
import com.phantom.settings.Setting;
import com.phantom.manager.SwapManager;
import com.phantom.manager.SwapRequest;
import com.phantom.util.InteractionUtil;
import com.phantom.util.inventory.Result;
import com.phantom.util.inventory.ResultType;
import com.phantom.util.render.RenderUtil;

public class SpeedMineModule extends Module implements MineApi, SpeedMineApi {
   private static final int DECOY_Y_OFFSET = 2000;
   private static final double GRIM_MIN_EYE = 0.4;
   private static final double GRIM_MAX_EYE = 1.62;
   private static final int SECONDARY_TIMEOUT = 10;
   private static final double BREAK_AHEAD_EDGE = 0.05;
   private final Setting<Double> threshold = this.num("Threshold", Double.valueOf(0.7), Double.valueOf(0.1), Double.valueOf(1.0));
   private final Setting<Integer> fudgeTicks = this.num("FudgeTicks", Integer.valueOf(1), Integer.valueOf(0), Integer.valueOf(5));
   private final Setting<Integer> breakDelay = this.num("BreakDelay", Integer.valueOf(6), Integer.valueOf(0), Integer.valueOf(10));
   private final Setting<Boolean> pauseOnEat = this.bool("PauseOnEat", true);
   private final Setting<Boolean> decoy = this.bool("GrimDecoy", true);
   private final Setting<Boolean> doubleBreak = this.bool("DoubleBreak", true);
   private final Setting<Boolean> breakAhead = this.bool("BreakAhead", false);
   private final Setting<Boolean> rebreak = this.bool("Rebreak", true);
   private final Setting<Boolean> swing = this.bool("Swing", true);
   private final Setting<Double> range = this.num("Range", Double.valueOf(5.0), Double.valueOf(1.0), Double.valueOf(7.0));
   private final Setting<Boolean> render = this.bool("Render", true).setPage("Render");
   private final Setting<SpeedMineModule.Animation> animation = this.mode("Animation", SpeedMineModule.Animation.Out).setPage("Render");
   private final Setting<Boolean> fill = this.bool("Fill", true).setPage("Render");
   private final Setting<Boolean> outline = this.bool("Outline", true).setPage("Render");
   private final Setting<Float> lineWidth = this.num("LineWidth", Float.valueOf(1.5F), Float.valueOf(0.1F), Float.valueOf(5.0F)).setPage("Render");
   private final Setting<Float> fadeTime = this.num("FadeTime", Float.valueOf(250.0F), Float.valueOf(0.0F), Float.valueOf(1000.0F)).setPage("Render");
   private final Setting<Boolean> dynamicColor = this.bool("DynamicColor", true).setPage("Render");
   private final Setting<Color> fillStart = this.color("FillStart", 0, 255, 150, 60).setPage("Render");
   private final Setting<Color> fillEnd = this.color("FillEnd", 255, 50, 50, 90).setPage("Render");
   private final Setting<Color> outlineStart = this.color("OutlineStart", 0, 255, 150, 255).setPage("Render");
   private final Setting<Color> outlineEnd = this.color("OutlineEnd", 255, 50, 50, 255).setPage("Render");
   private BlockPos pos;
   private Direction direction;
   private int ticks;
   private double progress;
   private boolean started;
   private boolean finished;
   private BlockPos secondaryPos;
   private int secondaryTicks;
   private boolean secondaryHolding;
   private SwapManager.SwapHandle secondarySwapHandle;
   private int secondarySwapSlot = -1;
   private int stopCooldown;
   private long lastStopMs;
   private double delayBalance;
   private final SpeedMineModule.Fade primaryFade = new SpeedMineModule.Fade();
   private final SpeedMineModule.Fade secondaryFade = new SpeedMineModule.Fade();
   private long lastNanos;
   private final CopyOnWriteArrayList<SpeedMineModule.MineFinishListener> finishListeners = new CopyOnWriteArrayList<>();

   public SpeedMineModule() {
      super("SpeedMine", "Packet mines clicked blocks at best-tool speed with Grim decoy and rebreak.", Module.Category.WORLD);
      this.breakAhead.setVisibility(v -> this.doubleBreak.getValue());
      this.animation.setVisibility(v -> this.render.getValue());
      this.fill.setVisibility(v -> this.render.getValue());
      this.outline.setVisibility(v -> this.render.getValue());
      this.lineWidth.setVisibility(v -> this.render.getValue() && this.outline.getValue());
      this.fadeTime.setVisibility(v -> this.render.getValue());
      this.dynamicColor.setVisibility(v -> this.render.getValue());
      this.fillStart.setVisibility(v -> this.render.getValue() && this.fill.getValue());
      this.fillEnd.setVisibility(v -> this.render.getValue() && this.fill.getValue() && this.dynamicColor.getValue());
      this.outlineStart.setVisibility(v -> this.render.getValue() && this.outline.getValue());
      this.outlineEnd.setVisibility(v -> this.render.getValue() && this.outline.getValue() && this.dynamicColor.getValue());
   }

   @Override
   public void onDisable() {
      if (!nullCheck() && this.pos != null && this.started && !this.finished) {
         this.abortBreak();
      }

      this.clearSecondary();
      this.clearMine();
      this.finishListeners.clear();
   }

   @Override
   public String getDisplayInfo() {
      String extra = this.secondaryPos != null ? " +1" : "";
      if (this.pos == null) {
         return this.secondaryPos != null ? "+1" : null;
      } else {
         return !this.started
            ? "wait" + extra
            : (this.finished ? "rebreak" : (int)(Math.min(this.progress / this.threshold.getValue(), 1.0) * 100.0) + "%") + extra;
      }
   }

   @Subscribe
   private void onAttackBlock(AttackBlockEvent event) {
      if (!nullCheck()) {
         if (!mc.player.isCreative()) {
            event.cancel();
            if (!this.isMining(event.getPos())) {
               if (InteractionUtil.canBreak(event.getPos(), event.getState())) {
                  BlockPos ahead = this.breakAheadPos(event.getPos());
                  if (ahead != null) {
                     this.startMine(ahead, this.validFace(ahead));
                  }

                  this.startMine(event.getPos(), event.getDirection());
               }
            }
         }
      }
   }

   private BlockPos breakAheadPos(BlockPos target) {
      if (this.breakAhead.getValue() && this.doubleBreak.getValue()) {
         if (this.secondaryPos == null && (this.pos == null || !this.started || this.finished)) {
            Vec3d eye = mc.player.getEyePos();
            Vec3d dir = mc.player.getRotationVector();
            Box box = new Box(target);
            double tEnter = Double.NEGATIVE_INFINITY;
            double tExit = Double.POSITIVE_INFINITY;
            Direction exitFace = null;

            for (Axis axis : Axis.values()) {
               double d = axis.choose(dir.x, dir.y, dir.z);
               double o = axis.choose(eye.x, eye.y, eye.z);
               double min = axis.choose(box.minX, box.minY, box.minZ);
               double max = axis.choose(box.maxX, box.maxY, box.maxZ);
               if (Math.abs(d) < 1.0E-7) {
                  if (o < min || o > max) {
                     return null;
                  }
               } else {
                  double t1 = (min - o) / d;
                  double t2 = (max - o) / d;
                  double near = Math.min(t1, t2);
                  double far = Math.max(t1, t2);
                  if (near > tEnter) {
                     tEnter = near;
                  }

                  if (far < tExit) {
                     tExit = far;
                     exitFace = Direction.from(axis, d > 0.0 ? AxisDirection.POSITIVE : AxisDirection.NEGATIVE);
                  }
               }
            }

            if (exitFace != null && !(tEnter > tExit) && !(tExit <= 0.0)) {
               Vec3d exit = eye.add(dir.multiply(tExit));

               for (Axis axisx : Axis.values()) {
                  if (axisx != exitFace.getAxis()) {
                     double p = axisx.choose(exit.x, exit.y, exit.z)
                        - (double)axisx.choose(target.getX(), target.getY(), target.getZ());
                     if (p < 0.05 || p > 0.95) {
                        return null;
                     }
                  }
               }

               BlockPos ahead = target.offset(exitFace);
               if (!this.inMineRange(ahead)) {
                  return null;
               } else {
                  BlockState state = mc.world.getBlockState(ahead);
                  return !state.isAir() && InteractionUtil.canBreak(ahead, state) ? ahead : null;
               }
            } else {
               return null;
            }
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   private void startMine(BlockPos target, Direction dir) {
      if (this.pos != null && this.started && !this.finished && (!this.doubleBreak.getValue() || this.secondaryPos != null || !this.demote())) {
         this.abortBreak();
      }

      this.pos = target.toImmutable();
      this.direction = dir;
      this.ticks = 0;
      this.progress = 0.0;
      this.started = false;
      this.finished = false;
      this.primaryFade.reset();
      if (this.stopCooldown == 0 && this.canBegin()) {
         this.begin();
      }
   }

   private boolean canBegin() {
      long delay = System.currentTimeMillis() - this.lastStopMs;
      if (delay >= 275L) {
         return true;
      } else {
         double cost = (double)((300L - delay) * (long)(this.decoy.getValue() ? 2 : 1));
         return this.delayBalance + cost <= 900.0;
      }
   }

   private void trackStarts(int starts) {
      long delay = System.currentTimeMillis() - this.lastStopMs;

      for (int i = 0; i < starts; i++) {
         if (delay >= 275L) {
            this.delayBalance *= 0.9;
         } else {
            this.delayBalance += (double)(300L - delay);
         }
      }

      this.delayBalance = MathHelper.clamp(this.delayBalance, -1000.0, 1000.0);
   }

   @Override
   public boolean isAvailable() {
      return this.isEnabled() && !nullCheck() && !mc.player.isCreative();
   }

   @Override
   public boolean requestBreak(BlockPos target) {
      if (!this.isAvailable()) {
         return false;
      } else if (this.isMining(target)) {
         return true;
      } else if (!this.inMineRange(target)) {
         return false;
      } else {
         BlockState state = mc.world.getBlockState(target);
         if (!state.isAir() && InteractionUtil.canBreak(target, state)) {
            if (this.pos != null && !this.finished) {
               if (!this.started) {
                  return false;
               }

               if (!this.doubleBreak.getValue() || this.secondaryPos != null) {
                  return false;
               }
            }

            this.startMine(target, this.validFace(target));
            return true;
         } else {
            return false;
         }
      }
   }

   @Override
   public boolean isMining(BlockPos target) {
      return target == null ? false : target.equals(this.pos) || target.equals(this.secondaryPos);
   }

   @Override
   public BlockPos getRebreakPos() {
      return this.finished && this.rebreak.getValue() ? this.pos : null;
   }

   @Override
   public boolean hasFreePrimary() {
      return this.pos == null || this.finished;
   }

   @Override
   public boolean hasFreeSecondary() {
      return this.doubleBreak.getValue() && this.secondaryPos == null;
   }

   @Override
   public boolean inMineRange(BlockPos target) {
      return target != null && mc.player != null
         ? mc.player.getEyePos().distanceTo(Vec3d.ofCenter(target)) <= this.range.getValue()
         : false;
   }

   @Override
   public void collectMiningPositions(Set<BlockPos> out, double minProgress) {
      if (this.pos != null && this.started && (this.finished || this.progress >= minProgress)) {
         out.add(this.pos);
      }

      if (this.secondaryPos != null && !nullCheck()) {
         BlockState state = mc.world.getBlockState(this.secondaryPos);
         if (!state.isAir()) {
            double delta = InteractionUtil.getBreakDelta(
               mc.player.getInventory().getStack(this.bestSlot(state, this.secondaryPos)), state, this.secondaryPos
            );
            if (delta > 0.0 && (double)this.secondaryTicks * delta >= minProgress) {
               out.add(this.secondaryPos);
            }
         }
      }
   }

   private boolean demote() {
      BlockState state = mc.world.getBlockState(this.pos);
      if (state.isAir()) {
         return false;
      } else {
         if (!this.stopBreak(this.bestSlot(state, this.pos), false)) {
            this.sendAction(Action.STOP_DESTROY_BLOCK, this.pos, this.validFace(this.pos));
         }

         this.secondaryPos = this.pos;
         this.secondaryTicks = this.ticks;
         this.secondaryHolding = false;
         this.secondaryFade.box = this.primaryFade.box;
         this.secondaryFade.alpha = this.primaryFade.alpha;
         this.secondaryFade.prev = this.secondaryFade.cur = (float)Math.min(this.progress, 1.0);
         return true;
      }
   }

   private void begin() {
      this.started = true;
      this.trackStarts(this.decoy.getValue() ? 2 : 1);
      if (this.faceMargin(this.direction, this.targetBox(this.pos)) <= 0.0) {
         this.direction = this.validFace(this.pos);
      }

      this.sendAction(Action.START_DESTROY_BLOCK, this.pos, this.direction);
      if (this.decoy.getValue()) {
         BlockPos decoyPos = this.pos.down(2000);
         this.sendAction(Action.START_DESTROY_BLOCK, decoyPos, this.validFace(decoyPos));
      }

      if (this.swing.getValue()) {
         mc.getNetworkHandler().sendPacket(new HandSwingC2SPacket(Hand.MAIN_HAND));
      }
   }

   @Subscribe
   private void onTick(PreTickEvent event) {
      if (!nullCheck()) {
         if (this.stopCooldown > 0) {
            this.stopCooldown--;
         }

         this.tickSecondary();
         if (this.pos != null) {
            if (!this.inMineRange(this.pos)) {
               if (this.started && !this.finished) {
                  this.abortBreak();
               }

               this.clearMine();
            } else {
               BlockState state = mc.world.getBlockState(this.pos);
               if (!this.started) {
                  if (state.isAir() || !InteractionUtil.canBreak(this.pos, state)) {
                     this.clearMine();
                  } else if (this.stopCooldown <= 0 && this.canBegin()) {
                     this.direction = this.validFace(this.pos);
                     this.begin();
                  }
               } else if (!this.finished) {
                  if (state.isAir()) {
                     this.fireFinish(this.pos);
                     this.clearMine();
                  } else {
                     int slot = this.bestSlot(state, this.pos);
                     double delta = InteractionUtil.getBreakDelta(mc.player.getInventory().getStack(slot), state, this.pos);
                     if (delta <= 0.0) {
                        this.abortBreak();
                        this.clearMine();
                     } else {
                        this.ticks++;
                        this.progress = (double)Math.max(this.ticks - this.fudgeTicks.getValue(), 0) * delta;
                        this.primaryFade.push((float)Math.min(this.progress / this.threshold.getValue(), 1.0));
                        if (this.progress >= this.threshold.getValue()) {
                           this.finished = this.stopBreak(slot, true);
                           if (this.finished) {
                              this.fireFinish(this.pos);
                           }
                        }
                     }
                  }
               } else {
                  this.primaryFade.push(1.0F);
                  if (!this.rebreak.getValue()) {
                     this.clearMine();
                  } else if (!state.isAir()) {
                     if (this.stopBreak(this.bestSlot(state, this.pos), true)) {
                        this.fireFinish(this.pos);
                     }
                  }
               }
            }
         }
      }
   }

   private void tickSecondary() {
      if (this.secondaryPos != null) {
         BlockState state = mc.world.getBlockState(this.secondaryPos);
         if (state.isAir()) {
            this.fireFinish(this.secondaryPos);
            this.clearSecondary();
         } else {
            this.secondaryTicks++;
            int slot = this.bestSlot(state, this.secondaryPos);
            double delta = InteractionUtil.getBreakDelta(mc.player.getInventory().getStack(slot), state, this.secondaryPos);
            if (delta <= 0.0) {
               this.clearSecondary();
            } else {
               int expected = MathHelper.ceil(1.0 / delta) - 1;
               this.secondaryFade.push((float)Math.min((double)this.secondaryTicks * delta, 1.0));
               if (this.secondaryTicks > expected + 10) {
                  this.clearSecondary();
               } else {
                  if (this.secondaryHolding
                     && this.secondarySwapHandle != null
                     && Phantom.SWAP_MANAGER.holdsActive(this.secondarySwapHandle)
                     && Phantom.SWAP_MANAGER.serverSlot() != this.secondarySwapSlot
                     && mc.getNetworkHandler() != null) {
                     mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(this.secondarySwapSlot));
                  }

                  if (this.secondaryTicks >= expected - 1 && !this.secondaryHolding && (!this.pauseOnEat.getValue() || !this.isEating())) {
                     Result result = new Result(slot, mc.player.getInventory().getStack(slot), ResultType.HOTBAR);
                     if (!result.holding() && !Phantom.SWAP_MANAGER.isHotbarReserved()) {
                        this.secondarySwapHandle = Phantom.SWAP_MANAGER.acquireLease("SpeedMine", 75);
                        if (this.secondarySwapHandle != null) {
                           if (mc.getNetworkHandler() != null) {
                              int previousServerSlot = Phantom.SWAP_MANAGER.serverSlot();
                              this.secondarySwapSlot = slot;
                              if (previousServerSlot != this.secondarySwapSlot) {
                                 mc.getNetworkHandler().sendPacket(new UpdateSelectedSlotC2SPacket(this.secondarySwapSlot));
                              }

                              this.secondaryHolding = true;
                           } else {
                              Phantom.SWAP_MANAGER.release(this.secondarySwapHandle);
                              this.secondarySwapHandle = null;
                           }
                        }
                     }
                  }
               }
            }
         }
      }
   }

   private void clearSecondary() {
      this.secondarySwapSlot = -1;
      if (this.secondarySwapHandle != null) {
         Phantom.SWAP_MANAGER.release(this.secondarySwapHandle);
         this.secondarySwapHandle = null;
      }

      this.secondaryPos = null;
      this.secondaryTicks = 0;
      this.secondaryHolding = false;
   }

   @Subscribe
   private void onRender(Render3DEvent event) {
      if (this.render.getValue() && !nullCheck()) {
         long now = System.nanoTime();
         float dtMs = this.lastNanos == 0L ? 0.0F : (float)(now - this.lastNanos) / 1000000.0F;
         this.lastNanos = now;
         this.renderTarget(event, this.primaryFade, this.pos, dtMs);
         this.renderTarget(event, this.secondaryFade, this.secondaryPos, dtMs);
      } else {
         this.lastNanos = 0L;
         this.primaryFade.alpha = 0.0F;
         this.secondaryFade.alpha = 0.0F;
      }
   }

   private void renderTarget(Render3DEvent event, SpeedMineModule.Fade fade, BlockPos target, float dtMs) {
      boolean visible = target != null && !mc.world.getBlockState(target).isAir();
      if (visible) {
         VoxelShape shape = mc.world.getBlockState(target).getOutlineShape(mc.world, target);
         fade.box = shape.isEmpty() ? new Box(target) : shape.getBoundingBox().offset(target);
      }

      float step = this.fadeTime.getValue() <= 0.0F ? 1.0F : dtMs / this.fadeTime.getValue();
      fade.alpha = MathHelper.clamp(fade.alpha + (visible ? step : -step), 0.0F, 1.0F);
      if (fade.box != null && !(fade.alpha <= 0.004F)) {
         float p = MathHelper.clamp(MathHelper.lerp(event.getDelta(), fade.prev, fade.cur), 0.0F, 1.0F);
         float alpha = this.smoothstep(fade.alpha);
         Box box = this.animateBox(fade.box, p);
         if (this.fill.getValue()) {
            Color c = this.dynamicColor.getValue() ? this.mix(this.fillStart.getValue(), this.fillEnd.getValue(), p) : this.fillStart.getValue();
            RenderUtil.drawBoxFilled(event.getMatrix(), box, this.faded(c, alpha));
         }

         if (this.outline.getValue()) {
            Color c = this.dynamicColor.getValue() ? this.mix(this.outlineStart.getValue(), this.outlineEnd.getValue(), p) : this.outlineStart.getValue();
            RenderUtil.drawBox(event.getMatrix(), box, this.faded(c, alpha), this.lineWidth.getValue());
         }
      }
   }

   private Box animateBox(Box box, float progress) {
      return switch ((SpeedMineModule.Animation)this.animation.getValue()) {
         case None -> box;
         case Out -> this.lerpBox(box, progress, true);
         case In -> this.lerpBox(box, progress, false);
         case InOut -> progress >= 0.5F ? this.lerpBox(box, (progress - 0.5F) * 2.0F, true) : this.lerpBox(box, progress * 2.0F, false);
         case OutIn -> progress >= 0.5F ? this.lerpBox(box, (progress - 0.5F) * 2.0F, false) : this.lerpBox(box, progress * 2.0F, true);
      };
   }

   private Box lerpBox(Box box, float t, boolean growing) {
      float k = this.smoothstep(MathHelper.clamp(growing ? t : 1.0F - t, 0.0F, 1.0F));
      Vec3d c = box.getCenter();
      return new Box(
         MathHelper.lerp((double)k, c.x, box.minX),
         MathHelper.lerp((double)k, c.y, box.minY),
         MathHelper.lerp((double)k, c.z, box.minZ),
         MathHelper.lerp((double)k, c.x, box.maxX),
         MathHelper.lerp((double)k, c.y, box.maxY),
         MathHelper.lerp((double)k, c.z, box.maxZ)
      );
   }

   private Color mix(Color from, Color to, float t) {
      return new Color(
         Math.round(MathHelper.lerp(t, (float)from.getRed(), (float)to.getRed())),
         Math.round(MathHelper.lerp(t, (float)from.getGreen(), (float)to.getGreen())),
         Math.round(MathHelper.lerp(t, (float)from.getBlue(), (float)to.getBlue())),
         Math.round(MathHelper.lerp(t, (float)from.getAlpha(), (float)to.getAlpha()))
      );
   }

   private Color faded(Color c, float alpha) {
      return alpha >= 1.0F ? c : new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.round((float)c.getAlpha() * alpha));
   }

   private float smoothstep(float t) {
      return t * t * (3.0F - 2.0F * t);
   }

   private boolean isEating() {
      OffhandModule offhand = Phantom.MODULE_MANAGER.getModuleByClass(OffhandModule.class);
      return offhand != null && offhand.shouldDeferForEat() || mc.player != null && mc.player.isUsingItem();
   }

   private boolean stopBreak(int slot, boolean cooldown) {
      if (this.pauseOnEat.getValue() && this.isEating()) {
         return false;
      } else {
         ItemStack stack = mc.player.getInventory().getStack(slot);
         Result result = new Result(slot, stack, ResultType.HOTBAR);
         SwapRequest req = new SwapRequest("SpeedMine", 75, result, res -> {
            if (cooldown) {
               this.stopCooldown = this.breakDelay.getValue();
            }

            this.sendAction(Action.STOP_DESTROY_BLOCK, this.pos, this.validFace(this.pos));
            if (this.swing.getValue()) {
               mc.getNetworkHandler().sendPacket(new HandSwingC2SPacket(Hand.MAIN_HAND));
            }
         }, true);
         return Phantom.SWAP_MANAGER.submit(req);
      }
   }

   private void abortBreak() {
      if (this.pos != null) {
         this.sendAction(Action.ABORT_DESTROY_BLOCK, this.pos, Direction.DOWN);
      }
   }

   private Direction validFace(BlockPos target) {
      Box box = this.targetBox(target);
      Direction best = Direction.UP;
      double bestMargin = -Double.MAX_VALUE;

      for (Direction dir : Direction.values()) {
         double margin = this.faceMargin(dir, box);
         if (margin > bestMargin) {
            bestMargin = margin;
            best = dir;
         }
      }

      return best;
   }

   private double faceMargin(Direction dir, Box box) {
      Vec3d now = mc.player.getEntityPos();
      Vec3d prev = new Vec3d(mc.player.lastX, mc.player.lastY, mc.player.lastZ);
      return Math.min(this.feetMargin(dir, box, now), this.feetMargin(dir, box, prev));
   }

   double feetMargin(Direction dir, Box box, Vec3d feet) {
      return switch (dir) {
         case UP -> feet.y + 1.62 - box.maxY;
         case DOWN -> box.minY - (feet.y + 0.4);
         case EAST -> feet.x - box.maxX;
         case WEST -> box.minX - feet.x;
         case SOUTH -> feet.z - box.maxZ;
         case NORTH -> box.minZ - feet.z;
         default -> throw new MatchException(null, null);
      };
   }

   private Box targetBox(BlockPos target) {
      VoxelShape shape = mc.world.getBlockState(target).getOutlineShape(mc.world, target);
      return shape.isEmpty() ? new Box(target) : shape.getBoundingBox().offset(target);
   }

   private int bestSlot(BlockState state, BlockPos target) {
      int best = mc.player.getInventory().getSelectedSlot();
      double bestDelta = InteractionUtil.getBreakDelta(mc.player.getInventory().getStack(best), state, target);

      for (int i = 0; i < 9; i++) {
         double delta = InteractionUtil.getBreakDelta(mc.player.getInventory().getStack(i), state, target);
         if (delta > bestDelta) {
            best = i;
            bestDelta = delta;
         }
      }

      return best;
   }

   private void sendAction(Action action, BlockPos target, Direction face) {
      if (action == Action.STOP_DESTROY_BLOCK) {
         this.lastStopMs = System.currentTimeMillis();
      }

      if (mc.getNetworkHandler() != null && target != null && face != null) {
         mc.getNetworkHandler().sendPacket(new PlayerActionC2SPacket(action, target, face));
      }
   }

   private void clearMine() {
      this.pos = null;
      this.direction = null;
      this.ticks = 0;
      this.progress = 0.0;
      this.started = false;
      this.finished = false;
   }

   private void fireFinish(BlockPos pos) {
      if (pos != null) {
         for (SpeedMineModule.MineFinishListener listener : this.finishListeners) {
            listener.onMineFinish(pos);
         }
      }
   }

   @Override
   public boolean silentBreakBlock(BlockPos target, double priority) {
      return this.requestBreak(target);
   }

   @Override
   public boolean silentBreakBlock(BlockPos target, Direction dir, double priority) {
      if (!this.isAvailable()) {
         return false;
      } else if (this.isMining(target)) {
         return true;
      } else if (!this.inMineRange(target)) {
         return false;
      } else {
         this.startMine(target, dir);
         return true;
      }
   }

   @Override
   public boolean alreadyBreaking(BlockPos target) {
      return this.isMining(target);
   }

   @Override
   public boolean inBreakRange(BlockPos target) {
      return this.inMineRange(target);
   }

   @Override
   public BlockPos getDelayedDestroyBlockPos() {
      return this.pos != null && this.started && !this.finished ? this.pos : null;
   }

   @Override
   public BlockPos getRebreakBlockPos() {
      return this.getRebreakPos();
   }

   public boolean canRebreakRebreakBlock() {
      return this.finished && this.rebreak.getValue() && this.pos != null;
   }

   public boolean hasDelayedDestroy() {
      return this.pos != null && this.started && !this.finished;
   }

   public boolean hasRebreakBlock() {
      return this.finished && this.rebreak.getValue() && this.pos != null;
   }

   public void cancelBreak(BlockPos target) {
      if (target != null) {
         if (target.equals(this.pos)) {
            if (this.started && !this.finished) {
               this.abortBreak();
            }

            this.clearMine();
         } else if (target.equals(this.secondaryPos)) {
            this.clearSecondary();
         }
      }
   }

   public void holdRebreak(BlockPos target, int ticks) {
   }

   public void addFinishListener(SpeedMineModule.MineFinishListener listener) {
      this.finishListeners.addIfAbsent(listener);
   }

   public void removeFinishListener(SpeedMineModule.MineFinishListener listener) {
      this.finishListeners.remove(listener);
   }

   public boolean hasFailingBlock() {
      return false;
   }

   public String getDebugState() {
      return "pos=" + this.pos + ",sec=" + this.secondaryPos + ",started=" + this.started + ",finished=" + this.finished;
   }

   public static enum Animation {
      None,
      Out,
      In,
      InOut,
      OutIn;

      private Animation() {
      }
   }

   private static final class Fade {
      private Box box;
      private float alpha;
      private float prev;
      private float cur;

      private Fade() {
      }

      private void reset() {
         this.prev = 0.0F;
         this.cur = 0.0F;
      }

      private void push(float p) {
         this.prev = this.cur;
         this.cur = p;
      }
   }

   public interface MineFinishListener {
      void onMineFinish(BlockPos var1);
   }
}
