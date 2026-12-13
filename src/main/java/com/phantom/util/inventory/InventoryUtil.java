package com.phantom.util.inventory;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.FireworksComponent;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.SlotActionType;
import com.phantom.util.inventory.strategy.HoldingStrategy;
import com.phantom.util.inventory.strategy.HotbarStrategy;
import com.phantom.util.inventory.strategy.InventoryStrategy;
import com.phantom.util.inventory.strategy.SwapStrategy;
import com.phantom.util.traits.Util;

public final class InventoryUtil implements Util {
   static final Result NONE = new Result(-1, ItemStack.EMPTY, ResultType.NONE);
   private static final int CLICK_WINDOW_BUDGET = 76;
   private static final long CLICK_WINDOW_NANOS = 4000000000L;
   private static final Deque<Long> RECENT_CLICK_TIMES = new ArrayDeque<>();
   public static final int OFFHAND_SWAP_BUTTON = 40;
   public static final EnumSet<ResultType> HOTBAR_SCOPE = EnumSet.of(ResultType.OFFHAND, ResultType.HOTBAR);
   public static final EnumSet<ResultType> INVENTORY_SCOPE = EnumSet.of(ResultType.OFFHAND, ResultType.INVENTORY);
   public static final EnumSet<ResultType> FULL_SCOPE = EnumSet.of(ResultType.OFFHAND, ResultType.HOTBAR, ResultType.INVENTORY);
   public static final EnumSet<ResultType> PLACE_SCOPE = EnumSet.of(ResultType.HOTBAR, ResultType.INVENTORY);
   private static final List<SwapStrategy> STRATEGIES = List.of(HoldingStrategy.INSTANCE, HotbarStrategy.INSTANCE, InventoryStrategy.INSTANCE);

   private InventoryUtil() {
      throw new AssertionError();
   }

   public static ItemStack cursor() {
      return mc.player.currentScreenHandler.getCursorStack();
   }

   public static void recoverStrandedCursor() {
      if (mc.player != null && !cursor().isEmpty()) {
         if (mc.currentScreen == null && mc.player.currentScreenHandler.syncId == 0) {
            PlayerInventory inv = mc.player.getInventory();

            for (int i = 0; i < 36; i++) {
               if (inv.getStack(i).isEmpty()) {
                  click(i < 9 ? i + 36 : i, 0, SlotActionType.PICKUP);
                  return;
               }
            }

            ItemStack held = cursor();

            for (int ix = 0; ix < 36; ix++) {
               ItemStack s = inv.getStack(ix);
               if (!s.isEmpty() && ItemStack.areItemsAndComponentsEqual(s, held) && s.getCount() < s.getMaxCount()) {
                  click(ix < 9 ? ix + 36 : ix, 0, SlotActionType.PICKUP);
                  return;
               }
            }
         }
      }
   }

   public static int selected() {
      return mc.player.getInventory().getSelectedSlot();
   }

   public static int fireworkRefireTicks(ItemStack stack) {
      FireworksComponent fireworks = (FireworksComponent)stack.get(DataComponentTypes.FIREWORKS);
      int flight = fireworks != null ? fireworks.flightDuration() : 1;
      return 10 * (1 + flight) - 1;
   }

   public static void click(int slot, int button, SlotActionType type) {
      int id = mc.player.currentScreenHandler.syncId;
      mc.interactionManager.clickSlot(id, slot, button, type, mc.player);
   }

   public static synchronized boolean hasClickCapacity(int clickCount) {
      if (clickCount <= 0) {
         return true;
      } else {
         pruneRecentClicks(System.nanoTime());
         return RECENT_CLICK_TIMES.size() + clickCount <= 76;
      }
   }

   public static long clickGroupDelayNanos(int clickCount) {
      return clickCount <= 0 ? 0L : (4000000000L * (long)clickCount + 76L - 1L) / 76L;
   }

   public static synchronized void recordClickPacket() {
      long now = System.nanoTime();
      pruneRecentClicks(now);
      RECENT_CLICK_TIMES.addLast(now);
   }

   private static void pruneRecentClicks(long now) {
      while (!RECENT_CLICK_TIMES.isEmpty() && now - RECENT_CLICK_TIMES.peekFirst() >= 4000000000L) {
         RECENT_CLICK_TIMES.removeFirst();
      }
   }

   public static void withSwap(Result result, Runnable action) {
      withSwap(result, r -> action.run());
   }

   public static void withSwap(Result result, Consumer<Result> action) {
      int lastSlot = selected();
      if (swap(result)) {
         action.accept(result);
         swapBack(result, lastSlot);
      }
   }

   public static void swap(int to) {
      if (to >= 0 && to <= 8) {
         mc.player.getInventory().setSelectedSlot(to);
         mc.interactionManager.syncSelectedSlot();
      }
   }

   public static boolean swap(Result result) {
      for (SwapStrategy strategy : STRATEGIES) {
         if (strategy.swap(result)) {
            return true;
         }
      }

      return false;
   }

   public static boolean swapBack(Result result, int last) {
      for (SwapStrategy strategy : STRATEGIES) {
         if (strategy.swapBack(last, result)) {
            return true;
         }
      }

      return false;
   }

   public static boolean swapSilent(Result result) {
      if (result.holding()) {
         return true;
      } else if (result.type() != ResultType.HOTBAR && result.type() != ResultType.INVENTORY) {
         return false;
      } else {
         int containerSlot = result.type() == ResultType.HOTBAR ? result.slot() + 36 : result.slot();
         click(containerSlot, selected(), SlotActionType.SWAP);
         return true;
      }
   }

   public static boolean altSwapInto(Result result, int hotbarSlot) {
      if (hotbarSlot >= 0 && hotbarSlot <= 8 && result.found()) {
         if (result.type() == ResultType.OFFHAND) {
            return true;
         } else if (result.type() == ResultType.HOTBAR && result.slot() == hotbarSlot) {
            return true;
         } else if (result.type() != ResultType.HOTBAR && result.type() != ResultType.INVENTORY) {
            return false;
         } else {
            swapToHotbarSlot(result.slot(), hotbarSlot);
            return true;
         }
      } else {
         return false;
      }
   }

   public static boolean swapBackSilent(Result result) {
      return swapSilent(result);
   }

   public static Result find(Item target, EnumSet<ResultType> scopes) {
      return find((Predicate<ItemStack>)(stack -> stack.isOf(target)), scopes);
   }

   public static Result find(Predicate<ItemStack> predicate, EnumSet<ResultType> scopes) {
      return find((item, scope) -> scopes.contains(scope) && predicate.test(item));
   }

   public static void swapToOffhand(int inventorySlot) {
      int containerSlot = inventorySlot < 9 ? inventorySlot + 36 : inventorySlot;
      click(containerSlot, 40, SlotActionType.SWAP);
   }

   public static void swapToHotbarSlot(int inventorySlot, int hotbarSlot) {
      int containerSlot = inventorySlot < 9 ? inventorySlot + 36 : inventorySlot;
      click(containerSlot, hotbarSlot, SlotActionType.SWAP);
   }

   public static Result find(BiPredicate<ItemStack, ResultType> predicate) {
      ItemStack offhand = mc.player.getOffHandStack();
      if (predicate.test(offhand, ResultType.OFFHAND)) {
         return Result.fromOffhand(offhand);
      } else {
         for (int i = 0; i < 36; i++) {
            ItemStack item = mc.player.getInventory().getStack(i);
            ResultType type = i < 9 ? ResultType.HOTBAR : ResultType.INVENTORY;
            if (predicate.test(item, type)) {
               return new Result(i, item, type);
            }
         }

         return NONE;
      }
   }
}
