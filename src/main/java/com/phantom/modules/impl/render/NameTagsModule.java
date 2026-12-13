package com.phantom.modules.impl.render;

import com.phantom.Phantom;
import com.phantom.event.impl.render.Render2DEvent;
import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import com.phantom.util.render.WorldText;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.block.BlockState;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** NameTags (Mio): detailed nametags for players (health, ping, pops, gear, enchants, durability). */
public class NameTagsModule extends Module {
    public static NameTagsModule INSTANCE;

    public enum Durability { SHOW, ONLY, HIDE }

    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private final Setting<Integer> range = num("Range", 128, 8, 512);
    private final Setting<Float> scale = num("Scale", 1.0f, 0.3f, 3.0f);
    private final Setting<Boolean> dead = bool("Dead", false);
    private final Setting<Boolean> name = bool("Name", true).setPage("Info");
    private final Setting<Boolean> ping = bool("Ping", true).setPage("Info");
    private final Setting<Boolean> health = bool("Health", true).setPage("Info");
    private final Setting<Boolean> healthColor = bool("HealthColor", true).setPage("Info");
    private final Setting<Boolean> gamemode = bool("Gamemode", false).setPage("Info");
    private final Setting<Boolean> totemPops = bool("TotemPops", true).setPage("Info");
    private final Setting<Boolean> itemName = bool("ItemName", false).setPage("Items");
    private final Setting<Boolean> armor = bool("Armor", true).setPage("Items");
    private final Setting<Durability> durability = mode("Durability", Durability.SHOW).setPage("Items");
    private final Setting<Boolean> items = bool("Items", true).setPage("Items");
    private final Setting<Boolean> showEating = bool("ShowEating", true).setPage("Items");
    private final Setting<Boolean> enchants = bool("Enchants", true).setPage("Items");
    private final Setting<Boolean> hideMax = bool("HideMax", false).setPage("Items");
    private final Setting<Boolean> friend = bool("Friend", true).setPage("Colors");
    private final Setting<Color> friendColor = color("FriendColor", 85, 255, 255, 255).setPage("Colors");
    private final Setting<Color> fill = color("Fill", 0, 0, 0, 110).setPage("Colors");
    private final Setting<Color> outline = color("Outline", 0, 0, 0, 0).setPage("Colors");
    private final Setting<Boolean> smart = bool("Smart", false).setPage("Colors");
    private final Setting<Color> hole = color("Hole", 0, 255, 0, 255).setPage("Colors");
    private final Setting<Color> phase = color("Phase", 255, 170, 0, 255).setPage("Colors");
    private final Setting<Color> text = color("Text", 255, 255, 255, 255).setPage("Colors");
    private final Setting<Color> invisibles = color("Invisibles", 255, 85, 85, 255).setPage("Colors");
    private final Setting<Color> sneak = color("Sneak", 255, 170, 0, 255).setPage("Colors");
    private final Setting<Color> eating = color("Eating", 255, 255, 85, 255).setPage("Colors");

    public NameTagsModule() {
        super("NameTags", "Draws advanced nametags for players.", Category.RENDER);
        INSTANCE = this;
    }

    /** Vanilla player name tags are hidden while this is on (MixinEntityRenderer). */
    public boolean hidesVanillaTags() {
        return isEnabled();
    }

    @Override
    public void onRender2D(Render2DEvent event) {
        float delta = event.getDelta();
        Vec3d cam = mc.gameRenderer.getCamera().getCameraPos();
        List<PlayerEntity> players = new ArrayList<>(mc.world.getPlayers());
        // far tags first so near ones are drawn on top
        players.sort(Comparator.comparingDouble(p -> -cam.squaredDistanceTo(p.getEntityPos())));
        for (PlayerEntity player : players) {
            if (player == mc.player && mc.options.getPerspective().isFirstPerson()) continue;
            if (player.isDead() && !dead.getValue()) continue;
            if (cam.distanceTo(player.getEntityPos()) > range.getValue()) continue;
            float[] screen = WorldText.project(player.getLerpedPos(delta).add(0.0, player.getHeight() + 0.5, 0.0));
            if (screen == null) continue;
            drawTag(event.getContext(), player, screen[0], screen[1]);
        }
    }

    private void drawTag(DrawContext context, PlayerEntity player, float x, float y) {
        String label = label(player);
        int width = mc.textRenderer.getWidth(label);
        int height = mc.textRenderer.fontHeight;
        context.getMatrices().pushMatrix();
        context.getMatrices().translate(x, y);
        context.getMatrices().scale(scale.getValue(), scale.getValue());

        int left = -width / 2;
        context.fill(left - 2, -height - 2, left + width + 2, 1, fill.getValue().getRGB());
        Color border = borderColor(player);
        if (border.getAlpha() > 0) {
            int c = border.getRGB();
            context.fill(left - 3, -height - 3, left + width + 3, -height - 2, c);
            context.fill(left - 3, 1, left + width + 3, 2, c);
            context.fill(left - 3, -height - 2, left - 2, 1, c);
            context.fill(left + width + 2, -height - 2, left + width + 3, 1, c);
        }
        context.drawTextWithShadow(mc.textRenderer, label, left, -height, textColor(player).getRGB());
        drawItems(context, player, -height - 4);
        context.getMatrices().popMatrix();
    }

    /** The gear row above the name, with durability, enchants, eating bar and held item name. */
    private void drawItems(DrawContext context, PlayerEntity player, int bottom) {
        List<ItemStack> stacks = new ArrayList<>();
        if (items.getValue() && !player.getMainHandStack().isEmpty()) stacks.add(player.getMainHandStack());
        if (armor.getValue()) {
            for (EquipmentSlot slot : ARMOR) {
                ItemStack stack = player.getEquippedStack(slot);
                if (!stack.isEmpty()) stacks.add(stack);
            }
        }
        if (items.getValue() && !player.getOffHandStack().isEmpty()) stacks.add(player.getOffHandStack());

        int top = bottom;
        if (!stacks.isEmpty()) {
            int maxEnchants = 0;
            for (ItemStack stack : stacks) maxEnchants = Math.max(maxEnchants, enchantLines(stack).size());
            int itemTop = bottom - 16;
            int startX = -stacks.size() * 16 / 2;
            for (int i = 0; i < stacks.size(); i++) {
                ItemStack stack = stacks.get(i);
                int ix = startX + i * 16;
                boolean armorPiece = stack.contains(DataComponentTypes.EQUIPPABLE) && !stack.isOf(Items.SHIELD);
                boolean drawItem = durability.getValue() != Durability.ONLY || !armorPiece;
                if (drawItem) {
                    context.drawItem(stack, ix, itemTop);
                    context.drawStackOverlay(mc.textRenderer, stack, ix, itemTop);
                }
                int textY = itemTop - 2;
                if (stack.isDamageable() && durability.getValue() != Durability.HIDE) {
                    int percent = Math.round(100.0F * (stack.getMaxDamage() - stack.getDamage()) / stack.getMaxDamage());
                    smallText(context, percent + "%", ix + 8, textY, stack.getItemBarColor() | 0xFF000000);
                    textY -= 5;
                }
                if (enchants.getValue() && durability.getValue() != Durability.ONLY) {
                    for (String line : enchantLines(stack)) {
                        smallText(context, line, ix + 8, textY, line.equals("God") || line.equals("Max") ? 0xFFFF5555 : -1);
                        textY -= 5;
                    }
                }
            }
            if (showEating.getValue() && player.isUsingItem() && player.getActiveItem().contains(DataComponentTypes.FOOD)) {
                ItemStack food = player.getActiveItem();
                float progress = MathHelper.clamp(player.getItemUseTime() / (float) Math.max(1, food.getMaxUseTime(player)), 0.0F, 1.0F);
                int barLeft = startX;
                int barRight = startX + stacks.size() * 16;
                context.fill(barLeft, bottom - 1, barRight, bottom + 1, 0x80000000);
                context.fill(barLeft, bottom - 1, barLeft + Math.round((barRight - barLeft) * progress), bottom + 1, eating.getValue().getRGB());
            }
            top = itemTop - 4 - (maxEnchants + 1) * 5;
        }
        if (itemName.getValue() && !player.getMainHandStack().isEmpty()) {
            String held = Formatting.strip(player.getMainHandStack().getName().getString());
            smallText(context, held, 0, top, -1);
        }
    }

    /** Short enchant names ("Pr4", "Men"), "God" for enchanted golden apples, "Max" if HideMax and fully maxed. */
    private List<String> enchantLines(ItemStack stack) {
        List<String> lines = new ArrayList<>();
        if (!enchants.getValue()) return lines;
        if (stack.isOf(Items.ENCHANTED_GOLDEN_APPLE)) {
            lines.add("God");
            return lines;
        }
        var entries = stack.getEnchantments().getEnchantmentEntries();
        if (entries.isEmpty()) return lines;
        if (hideMax.getValue()) {
            boolean maxed = true;
            for (Object2IntMap.Entry<RegistryEntry<Enchantment>> entry : entries) {
                if (entry.getIntValue() < entry.getKey().value().getMaxLevel()) maxed = false;
            }
            if (maxed) {
                lines.add("Max");
                return lines;
            }
        }
        for (Object2IntMap.Entry<RegistryEntry<Enchantment>> entry : entries) {
            boolean single = entry.getKey().value().getMaxLevel() == 1;
            String full = Enchantment.getName(entry.getKey(), entry.getIntValue()).getString();
            String shortName = full.substring(0, Math.min(single ? 3 : 2, full.length()));
            if (shortName.equalsIgnoreCase("Cu")) continue; // curses
            lines.add(single ? shortName : shortName + entry.getIntValue());
        }
        return lines;
    }

    private void smallText(DrawContext context, String value, float centerX, float bottomY, int color) {
        context.getMatrices().pushMatrix();
        context.getMatrices().translate(centerX, bottomY);
        context.getMatrices().scale(0.5F, 0.5F);
        int w = mc.textRenderer.getWidth(value);
        context.drawTextWithShadow(mc.textRenderer, value, -w / 2, -mc.textRenderer.fontHeight, color);
        context.getMatrices().popMatrix();
    }

    private String label(PlayerEntity player) {
        StringBuilder sb = new StringBuilder();
        PlayerListEntry entry = mc.getNetworkHandler() == null ? null : mc.getNetworkHandler().getPlayerListEntry(player.getUuid());
        if (name.getValue()) sb.append(player.getGameProfile().name());
        if (gamemode.getValue()) sb.append(" [").append(entry == null ? "S" : shortGameMode(entry.getGameMode().asString())).append(']');
        if (ping.getValue()) sb.append(' ').append(entry == null ? 0 : entry.getLatency()).append("ms");
        if (health.getValue()) {
            float hp = player.getHealth() + player.getAbsorptionAmount();
            sb.append(' ');
            if (healthColor.getValue()) sb.append(healthFormatting(hp));
            sb.append(String.format(Locale.US, "%.1f", hp)).append(Formatting.RESET);
        }
        int pops = Phantom.POP_MANAGER.getPops(player);
        if (totemPops.getValue() && pops > 0) sb.append(' ').append(pops > 6 ? Formatting.DARK_RED : pops > 3 ? Formatting.GOLD : Formatting.YELLOW).append('-').append(pops);
        return sb.toString().trim();
    }

    private static Formatting healthFormatting(float hp) {
        if (hp >= 20.0F) return Formatting.GREEN;
        if (hp >= 16.0F) return Formatting.DARK_GREEN;
        if (hp >= 10.0F) return Formatting.GOLD;
        if (hp >= 4.0F) return Formatting.RED;
        return Formatting.DARK_RED;
    }

    private static String shortGameMode(String mode) {
        return switch (mode.toLowerCase(Locale.ROOT)) {
            case "creative" -> "C";
            case "adventure" -> "A";
            case "spectator" -> "SP";
            default -> "S";
        };
    }

    private Color textColor(PlayerEntity player) {
        if (friend.getValue() && Phantom.FRIEND_MANAGER.isFriend(player)) return friendColor.getValue();
        if (player.isInvisible()) return invisibles.getValue();
        if (player.isSneaking()) return sneak.getValue();
        return text.getValue();
    }

    private Color borderColor(PlayerEntity player) {
        if (smart.getValue()) {
            if (isPhased(player)) return phase.getValue();
            if (isInHole(player)) return hole.getValue();
        }
        return outline.getValue();
    }

    private boolean isPhased(PlayerEntity player) {
        float width = player.getWidth() * 0.8F;
        return BlockPos.stream(Box.of(player.getBoundingBox().getCenter(), width, player.getHeight() * 0.5F, width)).anyMatch(pos -> {
            BlockState state = mc.world.getBlockState(pos);
            return !state.isAir() && state.shouldSuffocate(mc.world, pos);
        });
    }

    private boolean isInHole(PlayerEntity player) {
        BlockPos feet = player.getBlockPos();
        for (Direction dir : Direction.Type.HORIZONTAL) {
            if (mc.world.getBlockState(feet.offset(dir)).getBlock().getBlastResistance() < 600.0F) return false;
        }
        return true;
    }
}
