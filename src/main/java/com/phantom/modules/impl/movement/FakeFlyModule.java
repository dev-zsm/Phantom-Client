package com.phantom.modules.impl.movement;

import java.util.Locale;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket.Mode;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec2f;
import net.minecraft.util.math.Vec3d;
import com.phantom.Phantom;
import com.phantom.api.FakeFlyApi;
import com.phantom.event.impl.entity.player.PreTickEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import com.phantom.manager.RotationRequest;
import com.phantom.util.inventory.InventoryUtil;
import com.phantom.util.inventory.Result;
import com.phantom.util.inventory.ResultType;

public class FakeFlyModule extends Module implements FakeFlyApi {
   private static final int CHEST_MENU_SLOT = 6;
   private static final int OFFHAND_MENU_SLOT = 45;
   private static final double JUMP_VELOCITY = 0.42;
   private static final int FIREWORK_INTERVAL = 2;
   private static final int STUCK_LIMIT = 2;
   private final Setting<Boolean> pitch = this.bool("Pitch", true);
   private final Setting<Double> pitchDegree = this.num("PitchDegree", Double.valueOf(0.0), Double.valueOf(-89.0), Double.valueOf(89.0))
      .setVisibility(v -> this.pitch.getValue());
   private final Setting<Boolean> firework = this.bool("Firework", true);
   private final Setting<FakeFlyModule.AntiCheat> antiCheat = this.mode("AntiCheat", FakeFlyModule.AntiCheat.Auto);
   private int stuckCtr;
   private int fwCooldown;
   private boolean cancelTravel;
   private long nextClickGroupNanos;

   public FakeFlyModule() {
      super("FakeFly", "Fake elytra flight.", Module.Category.MOVEMENT);
   }

   @Override
   public void onEnable() {
      this.stuckCtr = 0;
      this.fwCooldown = 0;
      this.cancelTravel = false;
   }

   @Override
   public void onDisable() {
      this.cancelTravel = false;
   }

   @Override
   public boolean shouldCancelTravel() {
      return this.cancelTravel;
   }

   @Override
   public boolean shouldCancelJump() {
      return true;
   }

   @Subscribe
   private void onPreTick(PreTickEvent event) {
      if (!nullCheck()) {
         boolean elytraOn = mc.player.getEquippedStack(EquipmentSlot.CHEST).isOf(Items.ELYTRA);
         boolean fallFlying = mc.player.isGliding();
         boolean onGround = mc.player.isOnGround();
         Vec2f move = mc.player.input.getMovementInput();
         boolean moving = Math.abs(move.x) > 1.0E-4F || Math.abs(move.y) > 1.0E-4F;
         boolean jump = mc.options.jumpKey.isPressed();
         boolean sneak = mc.options.sneakKey.isPressed();
         int elytraSlot = this.elytraInventorySlot();
         long now = System.nanoTime();
         boolean disarmedThisTick = false;
         if (elytraOn && !fallFlying) {
            if (++this.stuckCtr >= 2) {
               int empty = this.firstEmptyInventorySlot();
               if (empty == -1) {
                  this.stuckCtr = 0;
               } else {
                  int emptyContainerSlot = this.containerSlotOf(empty);
                  int clicks = this.chestSwapClickCount(emptyContainerSlot);
                  if (now >= this.nextClickGroupNanos && InventoryUtil.hasClickCapacity(clicks)) {
                     this.swapChestArmorWith(emptyContainerSlot);
                     this.nextClickGroupNanos = now + InventoryUtil.clickGroupDelayNanos(clicks);
                     disarmedThisTick = true;
                     this.stuckCtr = 0;
                  }
               }
            }
         } else {
            this.stuckCtr = 0;
         }

         this.rotate();
         if (!elytraOn && elytraSlot == -1) {
            this.cancelTravel = false;
         } else {
            boolean cond2 = jump && !sneak;
            boolean cond3 = sneak && !jump;
            this.cancelTravel = !moving && !cond2 && !cond3;
            if (!this.cancelTravel) {
               if (!fallFlying && !disarmedThisTick) {
                  boolean swapped = !elytraOn && elytraSlot != -1;
                  int elytraContainerSlot = swapped ? this.containerSlotOf(elytraSlot) : -1;
                  // Strict (2b2fr): the first airborne tick - just left the ground, not gliding yet.
                  // A plain ground hop isn't enough to get the glide to stick, so we fire a rocket
                  // the instant we take off to give immediate thrust instead of waiting the interval.
                  boolean strict = this.useStrict();
                  boolean strictBoost = strict && !onGround && !fallFlying;
                  boolean fireworkDue = this.firework.getValue() && !onGround && (strictBoost || this.fwCooldown + 1 >= FIREWORK_INTERVAL);
                  Result rocket = fireworkDue ? InventoryUtil.find(Items.FIREWORK_ROCKET, InventoryUtil.FULL_SCOPE) : null;
                  int clicks = (swapped ? 2 * this.chestSwapClickCount(elytraContainerSlot) : 0) + (fireworkDue ? this.fireworkClickCount(rocket) : 0);
                  long cycleNow = System.nanoTime();
                  boolean clickGroupReady = clicks == 0 || cycleNow >= this.nextClickGroupNanos && InventoryUtil.hasClickCapacity(clicks);
                  if (clickGroupReady) {
                     if (clicks > 0) {
                        this.nextClickGroupNanos = cycleNow + InventoryUtil.clickGroupDelayNanos(clicks);
                     }

                     if (swapped) {
                        this.swapChestArmorWith(elytraContainerSlot);
                     }

                     // Grim (2b2t) tolerates starting the glide while still on the ground - the
                     // original behaviour. Strict servers (e.g. 2b2fr) reject an on-ground fall-fly
                     // start and keep resetting us, so there we jump first (below) and only start the
                     // glide once airborne. Auto picks between them from the server address.
                     if (!strict || !onGround) {
                        this.startFlying();
                     }

                     if (this.firework.getValue() && !onGround && (strictBoost || ++this.fwCooldown >= FIREWORK_INTERVAL)) {
                        this.stopUsingItem();
                        this.fireRocket(rocket);
                        this.fwCooldown = 0;
                     }

                     if (swapped) {
                        this.swapChestArmorWith(elytraContainerSlot);
                     }
                  }
               }

               if (onGround) {
                  this.clientJump();
               }
            }
         }
      }
   }

   private void rotate() {
      float yaw = this.moveYaw();
      float p = this.pitch.getValue() ? this.pitchDegree.getValue().floatValue() : mc.player.getPitch();
      RotationRequest req = new RotationRequest("FakeFly", 40, yaw, p, RotationRequest.Mode.SILENT);
      req.syncPacket = false; // steering every tick; don't send an extra move packet (packet-kick fix)
      Phantom.ROTATION_MANAGER.submit(req);
   }

   private float moveYaw() {
      Vec2f mv = mc.player.input.getMovementInput();
      float yaw = mc.player.getYaw();
      return Math.abs(mv.x) < 1.0E-4F && Math.abs(mv.y) < 1.0E-4F
         ? yaw
         : yaw + (float)Math.toDegrees(Math.atan2((double)(-mv.x), (double)mv.y));
   }

   private void startFlying() {
      mc.getNetworkHandler().sendPacket(new ClientCommandC2SPacket(mc.player, Mode.START_FALL_FLYING));
      mc.player.startGliding();
   }

   private void clientJump() {
      Vec3d v = mc.player.getVelocity();
      mc.player.setVelocity(v.x, 0.42, v.z);
   }

   private void stopUsingItem() {
      if (mc.player.isUsingItem()) {
         mc.player.clearActiveItem();
      }
   }

   private void fireRocket(Result rocket) {
      if (rocket != null && rocket.found()) {
         if (rocket.type() == ResultType.HOTBAR && rocket.slot() == InventoryUtil.selected()) {
            mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
         } else {
            int containerSlot = this.containerSlotOf(rocket.type() == ResultType.OFFHAND ? -1 : rocket.slot());
            if (rocket.type() == ResultType.OFFHAND) {
               containerSlot = 45;
            }

            int sel = InventoryUtil.selected();
            InventoryUtil.click(containerSlot, sel, SlotActionType.SWAP);

            try {
               mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
            } finally {
               InventoryUtil.click(containerSlot, sel, SlotActionType.SWAP);
            }
         }
      }
   }

   private int elytraInventorySlot() {
      Result r = InventoryUtil.find(Items.ELYTRA, InventoryUtil.FULL_SCOPE);
      return r.found() && r.type() != ResultType.OFFHAND ? r.slot() : -1;
   }

   private int firstEmptyInventorySlot() {
      for (int i = 9; i < 36; i++) {
         if (mc.player.getInventory().getStack(i).isEmpty()) {
            return i;
         }
      }

      for (int ix = 0; ix < 9; ix++) {
         if (mc.player.getInventory().getStack(ix).isEmpty()) {
            return 36 + ix;
         }
      }

      return -1;
   }

   private int containerSlotOf(int inventorySlot) {
      return inventorySlot < 9 ? inventorySlot + 36 : inventorySlot;
   }

   private void swapChestArmorWith(int itemContainerSlot) {
      if (itemContainerSlot >= 36 && itemContainerSlot <= 44) {
         InventoryUtil.click(6, itemContainerSlot - 36, SlotActionType.SWAP);
      } else {
         InventoryUtil.click(itemContainerSlot, 0, SlotActionType.PICKUP);
         InventoryUtil.click(6, 0, SlotActionType.PICKUP);
         InventoryUtil.click(itemContainerSlot, 0, SlotActionType.PICKUP);
      }
   }

   private int chestSwapClickCount(int itemContainerSlot) {
      return itemContainerSlot >= 36 && itemContainerSlot <= 44 ? 1 : 3;
   }

   private int fireworkClickCount(Result rocket) {
      if (rocket != null && rocket.found()) {
         return rocket.type() == ResultType.HOTBAR && rocket.slot() == InventoryUtil.selected() ? 0 : 2;
      } else {
         return 0;
      }
   }

   @Override
   public String getDisplayInfo() {
      return mc.player != null && mc.player.isGliding() ? "flying" : "arming";
   }

   /**
    * Whether to use the strict (jump-first, airborne-only) takeoff. In Auto we pick it from the
    * server address: strict for 2b2fr-style anticheat, the lenient Grim/2b2t takeoff otherwise.
    */
   private boolean useStrict() {
      switch (this.antiCheat.getValue()) {
         case Strict:
            return true;
         case Grim:
            return false;
         default:
            return serverIsStrict();
      }
   }

   private static boolean serverIsStrict() {
      ServerInfo server = mc.getCurrentServerEntry();
      if (server == null) {
         return false;
      }

      String id = ((server.address == null ? "" : server.address) + " " + (server.name == null ? "" : server.name)).toLowerCase(Locale.ROOT);
      return id.contains("2b2fr") || id.contains("2bfr");
   }

   public static enum AntiCheat {
      Auto,
      Grim,
      Strict;

      private AntiCheat() {
      }
   }
}
