package com.phantom.modules.impl.misc;

import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import com.phantom.util.inventory.InventoryUtil;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.EquippableComponent;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;

/**
 * ChestSwap (ported from Hachimi): one press swaps the chest slot between a chestplate and an elytra,
 * optionally starting to glide and firing a rocket when it puts the elytra on mid-air.
 */
public class ChestSwapModule extends Module {
    public enum Priority { NETHERITE, DIAMOND }

    /** Chest armor slot in the player inventory screen. */
    private static final int CHEST_SLOT = 6;

    private final Setting<Priority> priority = mode("Priority", Priority.NETHERITE);
    private final Setting<Boolean> autoFirework = bool("AutoFirework", false);

    public ChestSwapModule() {
        super("ChestSwap", "Automatically swaps chestplate", Category.MISC);
    }

    @Override
    public void onEnable() {
        if (nullCheck()) {
            disable();
            return;
        }

        if (isChestplate(mc.player.getEquippedStack(EquipmentSlot.CHEST))) {
            int elytraSlot = getElytraSlot();
            if (elytraSlot != -1) {
                swapIntoChest(elytraSlot);
                if (autoFirework.getValue() && !mc.player.isOnGround()) {
                    mc.getNetworkHandler().sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.START_FALL_FLYING));
                    mc.player.startGliding();
                    useFirework();
                }
            }
        } else {
            int chestplateSlot = getChestplateSlot();
            if (chestplateSlot != -1) swapIntoChest(chestplateSlot);
        }
        disable();
    }

    private void swapIntoChest(int invSlot) {
        int screenSlot = screenSlot(invSlot);
        click(screenSlot);
        click(CHEST_SLOT);
        click(screenSlot);
    }

    private void useFirework() {
        int slot = -1;
        for (int i = 0; i < 36; i++) {
            if (mc.player.getInventory().getStack(i).isOf(Items.FIREWORK_ROCKET)) {
                slot = i;
                break;
            }
        }
        if (slot == -1) return;

        if (slot < 9) {
            int last = InventoryUtil.selected();
            InventoryUtil.swap(slot);
            mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
            InventoryUtil.swap(last);
        } else {
            // bring the rocket into the held slot, fire it, put everything back
            int held = InventoryUtil.selected() + 36;
            click(slot);
            click(held);
            click(slot);
            mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
            click(slot);
            click(held);
            click(slot);
        }
    }

    /** A Priority-material chestplate if there is one, else the last chestplate found. */
    private int getChestplateSlot() {
        int slot = -1;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = mc.player.getInventory().getStack(i);
            if (!isChestplate(stack)) continue;
            if (priority.getValue() == Priority.NETHERITE && stack.isOf(Items.NETHERITE_CHESTPLATE)) return i;
            if (priority.getValue() == Priority.DIAMOND && stack.isOf(Items.DIAMOND_CHESTPLATE)) return i;
            slot = i;
        }
        return slot;
    }

    private int getElytraSlot() {
        for (int i = 0; i < 36; i++) {
            if (mc.player.getInventory().getStack(i).contains(DataComponentTypes.GLIDER)) return i;
        }
        return -1;
    }

    /** Worn in the chest slot and not a glider (so not an elytra). */
    private static boolean isChestplate(ItemStack stack) {
        EquippableComponent equippable = stack.get(DataComponentTypes.EQUIPPABLE);
        return equippable != null && equippable.slot() == EquipmentSlot.CHEST && !stack.contains(DataComponentTypes.GLIDER);
    }

    private static int screenSlot(int invSlot) {
        return invSlot < 9 ? invSlot + 36 : invSlot;
    }

    private void click(int slot) {
        mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, slot, 0, SlotActionType.PICKUP, mc.player);
    }
}
