package com.phantom.modules.impl.combat;

import net.minecraft.client.network.PendingUpdateManager;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import com.phantom.Phantom;
import com.phantom.event.impl.entity.player.TickEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import com.phantom.manager.RotationRequest;
import com.phantom.manager.SwapRequest;
import com.phantom.mixin.client.ClientLevelAccessor;
import com.phantom.util.inventory.InventoryUtil;
import com.phantom.util.inventory.Result;

public class PhaseModule extends Module {
   private static final double CORNER_THRESHOLD = 0.5;
   private static final double CORNER_OFFSET = 0.5;
   private static final int PRIORITY = 150;
   /** Read by PhaseGuard even while Phase is off (it turns itself off once the pearl is thrown). */
   private final Setting<Boolean> antiRubberband = this.bool("AntiRubberband", true);

   public PhaseModule() {
      super("Phase", "Phases into walls", Module.Category.COMBAT);
   }

   /** While phased and standing still: no push out of the block and no position packets that resend where you are. */
   public boolean antiRubberband() {
      return this.antiRubberband.getValue();
   }

   @Subscribe
   private void onTick(TickEvent event) {
      if (mc.player == null || mc.world == null) {
         this.disable();
      } else if (!Phantom.ROTATION_MANAGER.isSilentSyncRequiredAtLeast(150)) {
         Result pearl = InventoryUtil.find(Items.ENDER_PEARL, InventoryUtil.FULL_SCOPE);
         if (!pearl.found()) {
            this.disable();
         } else if (mc.player.getItemCooldownManager().isCoolingDown(new ItemStack(Items.ENDER_PEARL))) {
            this.disable();
         } else if (mc.player.isInSneakingPose()) {
            this.disable();
         } else {
            Vec3d target = this.calculateTargetPos();
            float yaw = this.calcYaw(target);
            float pitch = mc.player.getBlockY() > 4 ? 85.0F : 75.0F;
            Phantom.ROTATION_MANAGER.submit(new RotationRequest("phase", 150, yaw, pitch, RotationRequest.Mode.SILENT));
            mc.interactionManager.syncSelectedSlot();
            boolean thrown = Phantom.SWAP_MANAGER.submit(new SwapRequest("Phase", 80, pearl, r -> {
               PendingUpdateManager handler = ((ClientLevelAccessor)mc.world).phantom$getBlockStatePredictionHandler().incrementSequence();

               try {
                  mc.getNetworkHandler().sendPacket(new PlayerInteractItemC2SPacket(r.hand(), handler.getSequence(), yaw, pitch));
               } catch (Throwable var7) {
                  if (handler != null) {
                     try {
                        handler.close();
                     } catch (Throwable var6x) {
                        var7.addSuppressed(var6x);
                     }
                  }

                  throw var7;
               }

               if (handler != null) {
                  handler.close();
               }
            }, true));
            if (thrown) {
               this.disable();
            }
         }
      }
   }

   private Vec3d calculateTargetPos() {
      double playerX = mc.player.getX();
      double playerZ = mc.player.getZ();
      double nearestIntX = (double)Math.round(playerX);
      double nearestIntZ = (double)Math.round(playerZ);
      double dxCorner = nearestIntX - playerX;
      double dzCorner = nearestIntZ - playerZ;
      double threshold = 0.5;
      double offset = 0.5;
      if (Math.abs(dxCorner) <= threshold && Math.abs(dzCorner) <= threshold) {
         return new Vec3d(
            playerX + MathHelper.clamp(dxCorner, -offset, offset),
            mc.player.getY() - 0.5,
            playerZ + MathHelper.clamp(dzCorner, -offset, offset)
         );
      } else {
         double A = Math.PI / 13;
         double B = Math.PI / 4;
         double x = playerX
            + MathHelper.clamp(this.toClosest(playerX, Math.floor(playerX) + (Math.PI / 13), Math.floor(playerX) + (Math.PI / 4)) - playerX, -0.2, 0.2);
         double z = playerZ
            + MathHelper.clamp(this.toClosest(playerZ, Math.floor(playerZ) + (Math.PI / 13), Math.floor(playerZ) + (Math.PI / 4)) - playerZ, -0.2, 0.2);
         return new Vec3d(x, mc.player.getY() - 0.5, z);
      }
   }

   private double toClosest(double num, double min, double max) {
      return num - min > max - num ? max : min;
   }

   private float calcYaw(Vec3d target) {
      Vec3d eye = mc.player.getEyePos();
      Vec3d diff = target.subtract(eye);
      return (float)Math.toDegrees(Math.atan2(-diff.x, diff.z));
   }
}
