package com.phantom.modules.impl.combat;

import com.google.gson.JsonElement;
import java.util.EnumSet;
import java.util.function.Predicate;
import net.minecraft.client.network.PendingUpdateManager;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerInteractItemC2SPacket;
import net.minecraft.potion.Potions;
import com.phantom.Phantom;
import com.phantom.event.impl.input.KeyInputEvent;
import com.phantom.event.impl.input.MouseInputEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.Module;
import com.phantom.settings.Bind;
import com.phantom.settings.Setting;
import com.phantom.manager.RotationRequest;
import com.phantom.manager.SwapRequest;
import com.phantom.mixin.client.ClientLevelAccessor;
import com.phantom.util.inventory.InventoryUtil;
import com.phantom.util.inventory.Result;
import com.phantom.util.inventory.ResultType;

public class KeyPotionModule extends Module {
   private static final int SWAP_PRIORITY = 90;
   private static final int ROTATION_PRIORITY = 120;
   private final Setting<Boolean> turtle = this.bool("Turtle", false);
   private final Setting<Bind> turtleBind = this.key("TurtleBind", Bind.none()).setVisibility(v -> this.turtle.getValue());
   private final Setting<Boolean> strength = this.bool("Strength", false);
   private final Setting<Bind> strengthBind = this.key("StrengthBind", Bind.none()).setVisibility(v -> this.strength.getValue());

   public KeyPotionModule() {
      super("KeyPotion", "Throws Turtle Master or Strength potions from a bind.", Module.Category.COMBAT);
   }

   @Override
   public void onLoad() {
      if (!this.isEnabled()) {
         this.enable();
      }
   }

   @Override
   public void toggle() {
      if (!this.isEnabled()) {
         this.enable();
      }
   }

   @Override
   public void disable() {
      if (!this.isEnabled()) {
         this.enable();
      }
   }

   /** Always on (the potions are thrown from TurtleBind / StrengthBind), so it has no module bind. */
   @Override
   public void setBind(int key) {
   }

   @Override
   public boolean isBindable() {
      return false;
   }

   @Subscribe
   private void onKeyInput(KeyInputEvent event) {
      if (event.getAction() == 1 && mc.currentScreen == null) {
         this.handleBind(event.getKey());
      }
   }

   @Subscribe
   private void onMouseInput(MouseInputEvent event) {
      if (event.getAction() == 1 && mc.currentScreen == null) {
         this.handleBind(1000 + event.getButton());
      }
   }

   private void handleBind(int key) {
      if (!nullCheck()) {
         if (this.turtle.getValue() && this.turtleBind.getValue().getKey() == key) {
            this.throwPotion(KeyPotionModule::isTurtlePotion, "KeyPotion.Turtle");
         } else if (this.strength.getValue() && this.strengthBind.getValue().getKey() == key) {
            this.throwPotion(KeyPotionModule::isStrengthPotion, "KeyPotion.Strength");
         }
      }
   }

   private void throwPotion(Predicate<ItemStack> potionCheck, String id) {
      if (Phantom.ROTATION_MANAGER != null && Phantom.SWAP_MANAGER != null && mc.getNetworkHandler() != null && mc.interactionManager != null) {
         Result potion = InventoryUtil.find(potionCheck, EnumSet.of(ResultType.INVENTORY));
         if (!potion.found()) {
            potion = InventoryUtil.find(potionCheck, EnumSet.of(ResultType.HOTBAR));
         }

         if (potion.found()) {
            Phantom.SWAP_MANAGER.submit(new SwapRequest(id, 90, potion, result -> {
               float yaw = mc.player.getYaw();
               Phantom.ROTATION_MANAGER.submit(new RotationRequest(id, 120, yaw, 90.0F, RotationRequest.Mode.SILENT));
               float throwYaw = Phantom.ROTATION_MANAGER.getServerYaw();
               float throwPitch = Phantom.ROTATION_MANAGER.getServerPitch();
               PendingUpdateManager handler = ((ClientLevelAccessor)mc.world).phantom$getBlockStatePredictionHandler().incrementSequence();

               try {
                  mc.getNetworkHandler().sendPacket(new PlayerInteractItemC2SPacket(result.hand(), handler.getSequence(), throwYaw, throwPitch));
               } catch (Throwable var9) {
                  if (handler != null) {
                     try {
                        handler.close();
                     } catch (Throwable var8) {
                        var9.addSuppressed(var8);
                     }
                  }

                  throw var9;
               }

               if (handler != null) {
                  handler.close();
               }
            }, true));
         }
      }
   }

   private static boolean isThrowablePotion(ItemStack stack) {
      return stack.isOf(Items.SPLASH_POTION) || stack.isOf(Items.LINGERING_POTION);
   }

   private static boolean isTurtlePotion(ItemStack stack) {
      if (!isThrowablePotion(stack)) {
         return false;
      } else {
         PotionContentsComponent contents = (PotionContentsComponent)stack.get(DataComponentTypes.POTION_CONTENTS);
         return contents != null
            && (contents.matches(Potions.TURTLE_MASTER) || contents.matches(Potions.LONG_TURTLE_MASTER) || contents.matches(Potions.STRONG_TURTLE_MASTER));
      }
   }

   private static boolean isStrengthPotion(ItemStack stack) {
      if (!isThrowablePotion(stack)) {
         return false;
      } else {
         PotionContentsComponent contents = (PotionContentsComponent)stack.get(DataComponentTypes.POTION_CONTENTS);
         return contents != null
            && (contents.matches(Potions.STRENGTH) || contents.matches(Potions.LONG_STRENGTH) || contents.matches(Potions.STRONG_STRENGTH));
      }
   }
}
