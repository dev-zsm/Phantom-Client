package com.phantom.modules.impl.combat;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ButtonBlock;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.EnderChestBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.LeverBlock;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.consume.UseAction;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import com.phantom.event.impl.entity.player.PreTickEvent;
import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import com.phantom.util.inventory.InventoryUtil;

public class OffhandModule extends Module {
   private final Setting<Boolean> antiGhost = this.bool("AntiGhost", true);
   private final Setting<Boolean> noPearlWhileEating = this.bool("NoPearlWhileEating", true);
   private final Setting<Boolean> offhandGap = this.bool("OffhandGap", true);
   private final Setting<Boolean> lowHpMainhandGap = this.bool("Low HP Mainhand Gap", true).setVisibility(v -> this.offhandGap.getValue());
   private final Setting<Float> lowHpHearts = this.num("Low HP Hearts", Float.valueOf(3.5F), Float.valueOf(0.5F), Float.valueOf(10.0F))
      .setVisibility(v -> this.lowHpMainhandGap.getValue() && this.offhandGap.getValue());
   private boolean managingGapple = false;
   private int gappleSlot = -1;
   private boolean managingMainhandGapple = false;
   private boolean managingMainhandTotem = false;
   private int mainhandOriginalSlot = -1;
   private int mainhandMovedFromSlot = -1;
   private ItemStack mainhandPrev = ItemStack.EMPTY;
   private boolean eatingGappleLatch = false;
   private int eatGraceTicks = 0;
   private static final int EAT_LATCH_GRACE = 3;
   private boolean eatingLatch = false;
   private int eatingGraceTicks = 0;
   private static final int EATING_LATCH_GRACE = 4;
   private static final int MAX_REFILL_ATTEMPTS = 3;

   public OffhandModule() {
      super("Offhand", "Keeps a totem in your offhand and swaps the offhand to a gapple on right-click.", Module.Category.COMBAT);
   }

   @Override
   public void onDisable() {
      if (!nullCheck() && this.managingGapple) {
         this.restoreGapple();
      }

      if (!nullCheck() && this.managingMainhandTotem) {
         this.restoreMainhandTotem();
      }

      if (!nullCheck() && this.managingMainhandGapple) {
         this.restoreMainhandGapple();
      }

      this.managingGapple = false;
      this.gappleSlot = -1;
      this.eatingGappleLatch = false;
      this.eatGraceTicks = 0;
      this.eatingLatch = false;
      this.eatingGraceTicks = 0;
   }

   // run before AutoMace/MaceSpoof/FakeFly so the totem is topped up before their mace and
   // firework swaps use up the tick's inventory-click budget (fixes the totem sometimes not refilling)
   @Subscribe(priority = 200)
   private void onTick(PreTickEvent event) {
      if (nullCheck()) {
         this.eatingGappleLatch = false;
         this.eatGraceTicks = 0;
         this.eatingLatch = false;
         this.eatingGraceTicks = 0;
      } else {
         this.updateEatingGappleLatch();
         this.updateEatingLatch();
         if (mc.currentScreen == null && mc.player.currentScreenHandler.syncId == 0) {
            if (!InventoryUtil.cursor().isEmpty()) {
               InventoryUtil.recoverStrandedCursor();
            } else {
               if (!this.managingGapple && !mc.player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)) {
                  this.refillOffhandTotem();
               }

               this.handleGapple();
            }
         }
      }
   }

   private void handleGapple() {
      boolean rmb = mc.options.useKey.isPressed();
      boolean onInteractable = rmb && this.isInteractableBlock();
      if (!this.managingGapple && !this.managingMainhandGapple) {
         if (rmb && !onInteractable) {
            if (!mc.player.isUsingItem()) {
               if (this.mainhandQualifiesForGap()) {
                  boolean triggeredBySwordOrPickaxe = this.isSwordMainhand() || this.isPickaxeMainhand();
                  int slot = this.findGapple();
                  if (slot != -1) {
                     if (this.lowHpMainhandGap.getValue() && triggeredBySwordOrPickaxe && this.isLowHp()) {
                        this.swapGappleIntoMainhand(slot);
                        this.managingMainhandGapple = true;
                     } else {
                        this.gappleSlot = slot;
                        InventoryUtil.swapToOffhand(slot);
                        this.managingGapple = true;
                        if (triggeredBySwordOrPickaxe) {
                           this.swapTotemIntoMainhand();
                        }
                     }
                  }
               }
            }
         }
      } else if (!rmb) {
         if (!this.isEatingGapple() && !this.eatingGappleLatch && (!this.managingMainhandGapple || !this.eatingLatch)) {
            this.restoreGapple();
            this.restoreMainhandTotem();
            this.restoreMainhandGapple();
         }
      }
   }

   private boolean isLowHp() {
      return mc.player.getHealth() <= this.lowHpHearts.getValue() * 2.0F;
   }

   private void swapTotemIntoMainhand() {
      int totemSlot = this.gappleSlot >= 0
            && this.gappleSlot < 9
            && mc.player.getInventory().getStack(this.gappleSlot).isOf(Items.TOTEM_OF_UNDYING)
         ? this.gappleSlot
         : this.findTotem();
      if (totemSlot != -1) {
         this.swapItemIntoMainhand(totemSlot);
         this.managingMainhandTotem = true;
      }
   }

   private void swapGappleIntoMainhand(int slot) {
      this.swapItemIntoMainhand(slot);
   }

   private void swapItemIntoMainhand(int itemSlot) {
      this.mainhandOriginalSlot = InventoryUtil.selected();
      this.mainhandPrev = mc.player.getMainHandStack().copy();
      if (itemSlot < 9) {
         this.mainhandMovedFromSlot = -1;
         InventoryUtil.swap(itemSlot);
      } else {
         this.mainhandMovedFromSlot = itemSlot;
         InventoryUtil.swapToHotbarSlot(itemSlot, this.mainhandOriginalSlot);
      }
   }

   private void restoreMainhandItem() {
      if (this.mainhandMovedFromSlot != -1) {
         InventoryUtil.swapToHotbarSlot(this.mainhandMovedFromSlot, this.mainhandOriginalSlot);
      } else if (this.mainhandOriginalSlot != -1) {
         InventoryUtil.swap(this.mainhandOriginalSlot);
      }

      // Safety net: if the item we swapped out never made it back to its slot (something moved
      // the slots mid-cycle - e.g. the main-hand totem popped, or a refill shuffled things), find
      // it anywhere in the inventory and put it back, so the previous item is never left behind.
      if (!this.mainhandPrev.isEmpty() && this.mainhandOriginalSlot >= 0 && this.mainhandOriginalSlot < 9) {
         if (!ItemStack.areItemsAndComponentsEqual(mc.player.getInventory().getStack(this.mainhandOriginalSlot), this.mainhandPrev)) {
            int found = this.findStack(this.mainhandPrev);
            if (found != -1) {
               InventoryUtil.swapToHotbarSlot(found, this.mainhandOriginalSlot);
            }
         }

         InventoryUtil.swap(this.mainhandOriginalSlot);
      }

      this.mainhandOriginalSlot = -1;
      this.mainhandMovedFromSlot = -1;
      this.mainhandPrev = ItemStack.EMPTY;
   }

   private int findStack(ItemStack want) {
      for (int i = 0; i < 36; i++) {
         if (i != this.mainhandOriginalSlot && ItemStack.areItemsAndComponentsEqual(mc.player.getInventory().getStack(i), want)) {
            return i;
         }
      }

      return -1;
   }

   private void restoreMainhandTotem() {
      if (this.managingMainhandTotem) {
         this.restoreMainhandItem();
         this.managingMainhandTotem = false;
      }
   }

   private void restoreMainhandGapple() {
      if (this.managingMainhandGapple) {
         this.restoreMainhandItem();
         this.managingMainhandGapple = false;
      }
   }

   private void restoreGapple() {
      if (this.gappleSlot != -1) {
         InventoryUtil.swapToOffhand(this.gappleSlot);
      }

      this.managingGapple = false;
      this.gappleSlot = -1;
   }

   private boolean refillOffhandTotem() {
      if (mc.player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)) {
         return true;
      } else if (mc.player.currentScreenHandler.syncId != 0) {
         return false;
      } else if (!InventoryUtil.cursor().isEmpty()) {
         return false;
      } else {
         for (int attempt = 0; attempt < 3; attempt++) {
            int slot = this.findTotem();
            if (slot == -1) {
               return false;
            }

            if (mc.player.getInventory().getStack(slot).isOf(Items.TOTEM_OF_UNDYING)) {
               InventoryUtil.swapToOffhand(slot);
               if (mc.player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)) {
                  return true;
               }
            }
         }

         return false;
      }
   }

   @Subscribe(
      priority = 1
   )
   private void onPacket(PacketEvent.Receive event) {
      if (!nullCheck() && this.antiGhost.getValue()) {
         if (event.getPacket() instanceof EntityStatusS2CPacket pkt) {
            if (pkt.getStatus() != 35 || pkt.getEntity(mc.world) != mc.player) {
               return;
            }

            if (mc.player.currentScreenHandler.syncId != 0) {
               return;
            }

            mc.player.equipStack(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            this.refillOffhandTotem();
         }
      }
   }

   private int findTotem() {
      for (int i = 35; i >= 9; i--) {
         if (mc.player.getInventory().getStack(i).isOf(Items.TOTEM_OF_UNDYING)) {
            return i;
         }
      }

      for (int ix = 8; ix >= 0; ix--) {
         if (mc.player.getInventory().getStack(ix).isOf(Items.TOTEM_OF_UNDYING)) {
            return ix;
         }
      }

      return -1;
   }

   private int findGapple() {
      for (int i = 0; i < 36; i++) {
         if (mc.player.getInventory().getStack(i).isOf(Items.ENCHANTED_GOLDEN_APPLE)) {
            return i;
         }
      }

      return -1;
   }

   @Override
   public String getDisplayInfo() {
      if (nullCheck()) {
         return null;
      } else {
         int count = 0;

         for (int i = 0; i < 36; i++) {
            ItemStack s = mc.player.getInventory().getStack(i);
            if (s.isOf(Items.TOTEM_OF_UNDYING)) {
               count += s.getCount();
            }
         }

         return String.valueOf(count);
      }
   }

   private boolean mainhandQualifiesForGap() {
      return !this.offhandGap.getValue() ? false : this.isSwordMainhand() || this.isTotemMainhand() || this.isPickaxeMainhand();
   }

   private boolean isSwordMainhand() {
      return mc.player.getMainHandStack().isIn(ItemTags.SWORDS);
   }

   private boolean isTotemMainhand() {
      return mc.player.getMainHandStack().isOf(Items.TOTEM_OF_UNDYING);
   }

   private boolean isPickaxeMainhand() {
      return mc.player.getMainHandStack().isIn(ItemTags.PICKAXES);
   }

   private boolean isInteractableBlock() {
      if (mc.crosshairTarget instanceof BlockHitResult bhr) {
         BlockState state = mc.world.getBlockState(bhr.getBlockPos());
         if (state.createScreenHandlerFactory(mc.world, bhr.getBlockPos()) != null) {
            return true;
         }

         Block block = state.getBlock();
         if (block instanceof DoorBlock
            || block instanceof TrapdoorBlock
            || block instanceof FenceGateBlock
            || block instanceof ButtonBlock
            || block instanceof LeverBlock
            || block instanceof ShulkerBoxBlock
            || block instanceof EnderChestBlock) {
            return true;
         }
      }

      return false;
   }

   public boolean isEatingGapple() {
      return !nullCheck() && mc.player.isUsingItem() ? mc.player.getActiveItem().isOf(Items.ENCHANTED_GOLDEN_APPLE) : false;
   }

   public boolean isManagingGapple() {
      return this.managingGapple || this.eatingGappleLatch;
   }

   public boolean shouldDeferForEat() {
      return this.isManagingGapple() || this.managingMainhandGapple || this.intendingToEat() || this.eatingLatch;
   }

   public boolean isMainhandEatActive() {
      return this.intendingToEat() || this.eatingLatch;
   }

   public boolean shouldBlockOffhandPearl() {
      return this.isEnabled() && this.noPearlWhileEating.getValue() && this.isMainhandEatActive();
   }

   public boolean intendingToEat() {
      return !nullCheck() && mc.options.useKey.isPressed() ? this.isConsumable(mc.player.getMainHandStack()) : false;
   }

   private boolean isConsumable(ItemStack stack) {
      if (stack.isEmpty()) {
         return false;
      } else if (stack.contains(DataComponentTypes.FOOD)) {
         return true;
      } else {
         UseAction anim = stack.getUseAction();
         return anim == UseAction.EAT || anim == UseAction.DRINK;
      }
   }

   private void updateEatingGappleLatch() {
      boolean eatingNow = mc.player.isUsingItem()
         && mc.player.getActiveHand() == Hand.OFF_HAND
         && mc.player.getActiveItem().isOf(Items.ENCHANTED_GOLDEN_APPLE);
      if (eatingNow) {
         this.eatingGappleLatch = true;
         this.eatGraceTicks = 3;
      } else if (this.eatingGappleLatch && --this.eatGraceTicks <= 0) {
         this.eatingGappleLatch = false;
      }
   }

   private void updateEatingLatch() {
      boolean eatingNow = mc.player.isUsingItem() && mc.player.getActiveHand() == Hand.MAIN_HAND && this.isConsumable(mc.player.getActiveItem());
      if (eatingNow) {
         this.eatingLatch = true;
         this.eatingGraceTicks = 4;
      } else if (this.eatingLatch && --this.eatingGraceTicks <= 0) {
         this.eatingLatch = false;
      }
   }
}
