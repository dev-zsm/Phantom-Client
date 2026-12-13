package com.phantom.modules.impl.misc;

import com.phantom.Phantom;
import com.phantom.event.impl.entity.player.PreTickEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.manager.KitManager;
import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import com.phantom.util.models.Timer;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Identifier;

import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * ChestStealer (ported from Hachimi): takes items out of open containers. KitMode refills the slots of the kit
 * loaded with .kit; otherwise it shift-clicks out everything on the Items list.
 */
public class ChestStealerModule extends Module {
    private final Setting<Boolean> kitMode = bool("KitMode", true);
    private final Setting<String> items = str("Items", "shulker_box");
    private final Setting<Float> delay = num("Delay", 0.0f, 0.0f, 2.0f);
    private final Setting<Integer> shift = num("Shift", 27, 1, 54);

    private final Timer stealTimer = new Timer();
    private String parsedFrom;
    private final Set<Item> itemList = new HashSet<>();

    public ChestStealerModule() {
        super("ChestStealer", "Steals items from chests. KitMode refills the kit saved with .kit save.", Category.MISC);
    }

    @Override
    public void onEnable() {
        stealTimer.reset();
    }

    @Subscribe
    private void onPreTick(PreTickEvent event) {
        if (nullCheck()) return;
        ScreenHandler handler = mc.player.currentScreenHandler;
        Inventory container = findContainerInventory(handler);
        if (container == null) return;
        if (!stealTimer.passedMs((long) (delay.getValue() * 1000.0f))) return;

        KitManager kit = Phantom.KIT_MANAGER;
        // without a loaded kit there is nothing to refill: fall back to the Items list
        if (kitMode.getValue() && kit.hasKitLoaded()) tickKitMode(handler, container.size(), kit.getKitItems());
        else tickNormalMode(handler, container.size());
    }

    private Inventory findContainerInventory(ScreenHandler handler) {
        if (handler == null) return null;
        for (Slot slot : handler.slots) {
            if (slot.inventory != null && !(slot.inventory instanceof PlayerInventory)) return slot.inventory;
        }
        return null;
    }

    /** Puts each missing kit item into its exact inventory slot, moving whatever is there into the chest. */
    private void tickKitMode(ScreenHandler handler, int chestSize, Map<Integer, Item> kitItems) {
        int processed = 0;
        int limit = shift.getValue();
        for (Map.Entry<Integer, Item> entry : kitItems.entrySet()) {
            if (processed >= limit) break;
            int invSlot = entry.getKey();
            Item kitItem = entry.getValue();
            Item current = mc.player.getInventory().getStack(invSlot).getItem();
            if (kitItem == Items.AIR || current == kitItem) continue;
            int chestSlot = findInChest(handler, chestSize, kitItem);
            if (chestSlot == -1) continue;

            int handlerInvSlot = invSlotToHandlerSlot(invSlot, chestSize);
            if (current != Items.AIR) {
                int emptyChestSlot = findEmptyInChest(handler, chestSize);
                if (emptyChestSlot == -1) continue;
                click(handler, handlerInvSlot, SlotActionType.PICKUP);
                click(handler, emptyChestSlot, SlotActionType.PICKUP);
            }
            click(handler, chestSlot, SlotActionType.PICKUP);
            click(handler, handlerInvSlot, SlotActionType.PICKUP);
            stealTimer.reset();
            processed++;
        }
    }

    private void tickNormalMode(ScreenHandler handler, int chestSize) {
        Set<Item> wanted = parseItems();
        int limit = shift.getValue();
        for (int i = 0, checked = 0; i < chestSize && checked < limit; i++, checked++) {
            Slot slot = handler.getSlot(i);
            if (!slot.hasStack() || !wanted.contains(slot.getStack().getItem())) continue;
            click(handler, slot.id, SlotActionType.QUICK_MOVE);
            stealTimer.reset();
        }
    }

    /** The Items setting: comma separated item ids ("shulker_box, minecraft:totem_of_undying"). */
    private Set<Item> parseItems() {
        String value = items.getValue();
        if (!value.equals(parsedFrom)) {
            parsedFrom = value;
            itemList.clear();
            for (String part : value.split(",")) {
                Identifier id = Identifier.tryParse(part.trim().toLowerCase(Locale.ROOT));
                if (id == null || !Registries.ITEM.containsId(id)) continue;
                itemList.add(Registries.ITEM.get(id));
            }
        }
        return itemList;
    }

    private void click(ScreenHandler handler, int slot, SlotActionType type) {
        mc.interactionManager.clickSlot(handler.syncId, slot, 0, type, mc.player);
    }

    /** Container screens list the chest slots first, then the 27 main slots, then the hotbar. */
    private static int invSlotToHandlerSlot(int invSlot, int chestSize) {
        return invSlot < 9 ? chestSize + 27 + invSlot : chestSize + (invSlot - 9);
    }

    private static int findInChest(ScreenHandler handler, int chestSize, Item item) {
        for (int i = 0; i < chestSize; i++) {
            ItemStack stack = handler.getSlot(i).getStack();
            if (!stack.isEmpty() && stack.getItem() == item) return i;
        }
        return -1;
    }

    private static int findEmptyInChest(ScreenHandler handler, int chestSize) {
        for (int i = 0; i < chestSize; i++) {
            if (!handler.getSlot(i).hasStack()) return i;
        }
        return -1;
    }
}
