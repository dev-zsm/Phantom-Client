package com.phantom.modules.impl.client;

import com.phantom.Phantom;
import com.phantom.event.impl.render.Render2DEvent;
import com.phantom.hud.HudLayout;
import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.math.Direction;

import java.awt.Color;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Client HUD: watermark, animated array list, item counters, target HUD, information lines (coords, FPS, ping, TPS,
 * speed...), armor durability and potion effects. Everything is configurable (colors, gradient / rainbow, scale).
 */
public class HUDModule extends Module {
    /** "v2.5": read from fabric.mod.json, which takes it from mod_version in gradle.properties. */
    private static final String VERSION = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(Phantom.MOD_ID)
            .map(mod -> "v" + mod.getMetadata().getVersion().getFriendlyString()).orElse("v?");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");
    private static final int GRAY = 0xFFAAAAAA;
    private static final int GREEN = 0xFF64DC8C;
    private static final int YELLOW = 0xFFFFC355;
    private static final int RED = 0xFFF56969;

    public enum Side { Right, Left }

    public enum Sort { Length, Alphabetical }

    public enum ColorMode { Static, Gradient, Rainbow }

    private record Seg(String text, int color) {
    }

    // ---- Elements
    private final Setting<Boolean> watermark = bool("Watermark", true).setPage("Elements");
    private final Setting<Boolean> arrayList = bool("ArrayList", true).setPage("Elements");
    private final Setting<Boolean> counters = bool("Counters", true).setPage("Elements");
    private final Setting<Boolean> targetHud = bool("TargetHUD", true).setPage("Elements");
    private final Setting<Boolean> armor = bool("Armor", true).setPage("Elements");
    private final Setting<Boolean> effects = bool("Effects", true).setPage("Elements");

    // ---- Watermark
    private final Setting<Boolean> showUser = bool("Username", false).setPage("Watermark");
    private final Setting<Boolean> showServer = bool("Server", false).setPage("Watermark");

    // ---- Information (bottom left)
    private final Setting<Boolean> coordinates = bool("Coordinates", true).setPage("Information");
    private final Setting<Boolean> netherCoords = bool("NetherCoords", true).setPage("Information");
    private final Setting<Boolean> fps = bool("FPS", true).setPage("Information");
    private final Setting<Boolean> ping = bool("Ping", true).setPage("Information");
    private final Setting<Boolean> tps = bool("TPS", true).setPage("Information");
    private final Setting<Boolean> speed = bool("Speed", true).setPage("Information");
    private final Setting<Boolean> direction = bool("Direction", false).setPage("Information");
    private final Setting<Boolean> time = bool("Time", false).setPage("Information");

    // ---- ArrayList
    private final Setting<Side> side = mode("Side", Side.Right).setPage("ArrayList");
    private final Setting<Sort> sort = mode("Sort", Sort.Length).setPage("ArrayList");
    private final Setting<Boolean> moduleInfo = bool("ModuleInfo", true).setPage("ArrayList");
    private final Setting<Boolean> hideRender = bool("HideRender", false).setPage("ArrayList");
    private final Setting<Boolean> animation = bool("Animation", true).setPage("ArrayList");

    // ---- Counters
    private final Setting<Boolean> totems = bool("Totems", true).setPage("Counters");
    private final Setting<Boolean> crystals = bool("Crystals", true).setPage("Counters");
    private final Setting<Boolean> gapples = bool("Gapples", true).setPage("Counters");
    private final Setting<Boolean> xp = bool("XP", true).setPage("Counters");

    // ---- Style
    private final Setting<ColorMode> colorMode = mode("ColorMode", ColorMode.Gradient).setPage("Style");
    private final Setting<Color> accent = color("Accent", 105, 175, 255, 255).setPage("Style");
    private final Setting<Color> accent2 = color("Accent2", 170, 100, 255, 255).setPage("Style");
    private final Setting<Color> textColor = color("TextColor", 245, 247, 250, 255).setPage("Style");
    private final Setting<Boolean> background = bool("Background", true).setPage("Style");
    private final Setting<Integer> backgroundAlpha = num("BackgroundAlpha", 165, 0, 255).setPage("Style");
    private final Setting<Boolean> accentBar = bool("AccentBar", true).setPage("Style");
    private final Setting<Boolean> shadow = bool("Shadow", true).setPage("Style");
    private final Setting<Boolean> coloredValues = bool("ColoredValues", true).setPage("Style");
    private final Setting<Float> padding = num("Padding", 4.0f, 1.0f, 10.0f).setPage("Style");
    private final Setting<Float> spacing = num("Spacing", 2.0f, 0.0f, 8.0f).setPage("Style");
    private final Setting<Float> scale = num("Scale", 1.0f, 0.5f, 2.0f).setPage("Style");

    private final Map<Module, Float> moduleAnim = new HashMap<>();
    private long lastFrame;
    private float dt = 0.016f;
    private double lastX;
    private double lastZ;
    private boolean hasLast;
    private double bps;
    private UUID shownTarget;
    private float shownHealth;

    private static HUDModule INSTANCE;

    /** The HUD scale (the HUD tab needs it to convert mouse moves). */
    public static float hudScale() {
        return INSTANCE == null ? 1.0f : INSTANCE.scale.getValue();
    }

    public HUDModule() {
        super("HUD", "Watermark, module list, counters, target HUD, information, armor and effects.", Category.CLIENT);
        INSTANCE = this;
    }

    // ------------------------------------------------------------------ tick (speed)
    @Override
    public void onTick() {
        if (mc.player == null) {
            hasLast = false;
            return;
        }
        double x = mc.player.getX();
        double z = mc.player.getZ();
        if (hasLast) {
            double now = Math.hypot(x - lastX, z - lastZ) * 20.0;
            if (now > 200.0) now = 0.0; // teleport / dimension change
            bps = bps * 0.6 + now * 0.4;
        }
        lastX = x;
        lastZ = z;
        hasLast = true;
    }

    // ------------------------------------------------------------------ render
    @Override
    public void onRender2D(Render2DEvent event) {
        if (mc.options.hudHidden || nullCheck()) return;

        long now = System.nanoTime();
        dt = lastFrame == 0L ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1.0e9f);
        lastFrame = now;

        DrawContext context = event.getContext();
        float sc = scale.getValue();
        int sw = Math.round(context.getScaledWindowWidth() / sc);
        int sh = Math.round(context.getScaledWindowHeight() / sc);
        context.getMatrices().pushMatrix();
        context.getMatrices().scale(sc, sc);

        int topLeftY = 6;
        if (watermark.getValue()) {
            HudLayout.begin(context, "Watermark", sc);
            topLeftY = drawWatermark(context, 6, topLeftY);
            HudLayout.end(context);
        }
        if (counters.getValue()) {
            HudLayout.begin(context, "Counters", sc);
            topLeftY = drawCounters(context, 6, topLeftY);
            HudLayout.end(context);
        }
        if (arrayList.getValue() && Phantom.MODULE_MANAGER != null) {
            HudLayout.begin(context, "ArrayList", sc);
            drawArrayList(context, sw, topLeftY);
            HudLayout.end(context);
        }
        if (targetHud.getValue()) {
            HudLayout.begin(context, "TargetHUD", sc);
            drawTarget(context, sw / 2 + 24, sh / 2 + 24);
            HudLayout.end(context);
        }

        int bottomRight = sh - 6;
        if (armor.getValue()) {
            HudLayout.begin(context, "Armor", sc);
            bottomRight = drawArmor(context, sw - 6, bottomRight);
            HudLayout.end(context);
        }
        if (effects.getValue()) {
            HudLayout.begin(context, "Effects", sc);
            drawEffects(context, sw - 6, bottomRight);
            HudLayout.end(context);
        }
        HudLayout.begin(context, "Information", sc);
        drawInformation(context, 6, sh - 6);
        HudLayout.end(context);

        context.getMatrices().popMatrix();
        HudLayout.renderImages(context);
    }

    // ------------------------------------------------------------------ watermark
    private int drawWatermark(DrawContext context, int x, int y) {
        int pad = pad();
        List<Seg> segs = new ArrayList<>();
        segs.add(new Seg("PHANTOM", themed(0.0f)));
        segs.add(new Seg(" " + VERSION, accent.getValue().getRGB()));
        if (showUser.getValue()) segs.add(new Seg("  " + mc.getSession().getUsername(), GRAY));
        if (showServer.getValue()) {
            String server = mc.isInSingleplayer() ? "singleplayer"
                    : mc.getCurrentServerEntry() != null ? mc.getCurrentServerEntry().address : "";
            if (!server.isEmpty()) segs.add(new Seg("  " + server, GRAY));
        }
        int width = pad * 2 + 2;
        for (Seg seg : segs) width += mc.textRenderer.getWidth(seg.text());
        int height = mc.textRenderer.fontHeight + pad * 2;
        panel(context, x, y, x + width, y + height, themed(0.0f), true, 1.0f);
        int tx = x + pad + 2;
        for (Seg seg : segs) {
            text(context, seg.text(), tx, y + pad, seg.color());
            tx += mc.textRenderer.getWidth(seg.text());
        }
        return y + height + gap();
    }

    // ------------------------------------------------------------------ counters (totems, crystals, gapples, xp)
    private int drawCounters(DrawContext context, int x, int y) {
        List<ItemStack> icons = new ArrayList<>();
        List<Integer> amounts = new ArrayList<>();
        if (totems.getValue()) {
            icons.add(new ItemStack(Items.TOTEM_OF_UNDYING));
            amounts.add(count(Items.TOTEM_OF_UNDYING, null));
        }
        if (crystals.getValue()) {
            icons.add(new ItemStack(Items.END_CRYSTAL));
            amounts.add(count(Items.END_CRYSTAL, null));
        }
        if (gapples.getValue()) {
            icons.add(new ItemStack(Items.ENCHANTED_GOLDEN_APPLE));
            amounts.add(count(Items.ENCHANTED_GOLDEN_APPLE, Items.GOLDEN_APPLE));
        }
        if (xp.getValue()) {
            icons.add(new ItemStack(Items.EXPERIENCE_BOTTLE));
            amounts.add(count(Items.EXPERIENCE_BOTTLE, null));
        }
        if (icons.isEmpty()) return y;

        int pad = pad();
        int slot = 22;
        int width = pad * 2 + slot * icons.size() - 4;
        int height = 16 + pad * 2;
        panel(context, x, y, x + width, y + height, themed(0.1f), true, 1.0f);
        for (int i = 0; i < icons.size(); i++) {
            int ix = x + pad + 2 + i * slot;
            context.drawItem(icons.get(i), ix, y + pad);
            String amount = String.valueOf(amounts.get(i));
            int color = amounts.get(i) == 0 ? RED : -1;
            text(context, amount, ix + 16 - mc.textRenderer.getWidth(amount), y + pad + 8, color);
        }
        return y + height + gap();
    }

    private int count(Item item, Item alternative) {
        int total = 0;
        var inventory = mc.player.getInventory();
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack stack = inventory.getStack(i);
            if (stack.isEmpty()) continue;
            if (stack.isOf(item) || (alternative != null && stack.isOf(alternative))) total += stack.getCount();
        }
        return total;
    }

    // ------------------------------------------------------------------ array list (animated)
    private void drawArrayList(DrawContext context, int screenWidth, int startY) {
        boolean animated = animation.getValue();
        List<Module> entries = new ArrayList<>();
        for (Module module : Phantom.MODULE_MANAGER.getModules()) {
            if (module == this) continue;
            if (hideRender.getValue() && module.getCategory() == Category.RENDER) continue;
            float target = module.isEnabled() ? 1.0f : 0.0f;
            float progress = moduleAnim.getOrDefault(module, 0.0f);
            if (!animated) progress = target;
            else {
                progress += (target - progress) * Math.min(1.0f, dt * 14.0f);
                if (Math.abs(target - progress) < 0.02f) progress = target;
            }
            if (progress <= 0.0f) {
                moduleAnim.remove(module);
                continue;
            }
            moduleAnim.put(module, progress);
            entries.add(module);
        }
        if (sort.getValue() == Sort.Length) entries.sort(Comparator.comparingInt(this::moduleWidth).reversed());
        else entries.sort(Comparator.comparing(Module::getName));

        int pad = pad();
        boolean right = side.getValue() == Side.Right;
        int height = mc.textRenderer.fontHeight + pad * 2;
        float y = right ? 6 : startY;
        int index = 0;
        for (Module module : entries) {
            float progress = moduleAnim.get(module);
            float ease = progress * progress * (3.0f - 2.0f * progress);
            String name = module.getName();
            String info = moduleInfo.getValue() ? module.getMetaData() : "";
            if (info == null) info = "";
            int width = mc.textRenderer.getWidth(name) + (info.isBlank() ? 0 : mc.textRenderer.getWidth(" " + info)) + pad * 2;
            int slide = Math.round((1.0f - ease) * (width + 8));
            int left = right ? screenWidth - 6 - width + slide : 6 - slide;
            int top = Math.round(y);
            int color = themed(index * 0.05f);
            panel(context, left, top, left + width, top + height, color, !right, ease);
            int tx = left + pad + (accentBar.getValue() && !right ? 2 : 0);
            text(context, name, tx, top + pad, fade(colorMode.getValue() == ColorMode.Static ? textColor.getValue().getRGB() : color, ease));
            if (!info.isBlank()) {
                text(context, " " + info, tx + mc.textRenderer.getWidth(name), top + pad, fade(GRAY, ease));
            }
            y += (height + gap()) * ease;
            index++;
        }
    }

    private int moduleWidth(Module module) {
        String info = moduleInfo.getValue() ? module.getMetaData() : "";
        return mc.textRenderer.getWidth(module.getName()) + (info == null || info.isBlank() ? 0 : mc.textRenderer.getWidth(" " + info));
    }

    // ------------------------------------------------------------------ target HUD (nearest non-friend player)
    private void drawTarget(DrawContext context, int x, int y) {
        PlayerEntity target = null;
        double best = 16.0;
        for (PlayerEntity player : mc.world.getPlayers()) {
            if (player == mc.player || !player.isAlive()) continue;
            if (Phantom.FRIEND_MANAGER != null && Phantom.FRIEND_MANAGER.isFriend(player)) continue;
            double distance = mc.player.distanceTo(player);
            if (distance < best) {
                best = distance;
                target = player;
            }
        }
        if (target == null) {
            shownTarget = null;
            return;
        }
        float health = target.getHealth() + target.getAbsorptionAmount();
        float maxHealth = Math.max(1.0f, target.getMaxHealth());
        if (!target.getUuid().equals(shownTarget)) {
            shownTarget = target.getUuid();
            shownHealth = health;
        }
        shownHealth += (health - shownHealth) * Math.min(1.0f, dt * 8.0f);

        int pad = pad();
        String name = target.getGameProfile().name();
        String distanceText = String.format(Locale.US, "%.1fm", best);
        String hpText = String.format(Locale.US, "%.1f HP  %d AR", health, target.getArmor());
        int width = Math.max(110, Math.max(mc.textRenderer.getWidth(name) + mc.textRenderer.getWidth(distanceText) + 12,
                mc.textRenderer.getWidth(hpText))) + pad * 2;
        int fh = mc.textRenderer.fontHeight;
        int height = fh * 2 + 6 + pad * 2 + 2;
        panel(context, x, y, x + width, y + height, themed(0.3f), true, 1.0f);
        text(context, name, x + pad + 2, y + pad, textColor.getValue().getRGB());
        text(context, distanceText, x + width - pad - mc.textRenderer.getWidth(distanceText), y + pad, GRAY);

        int barY = y + pad + fh + 2;
        int barW = width - pad * 2 - 2;
        int barX = x + pad + 2;
        context.fill(barX, barY, barX + barW, barY + 4, 0x66000000);
        float fraction = Math.max(0.0f, Math.min(1.0f, shownHealth / maxHealth));
        int barColor = Color.HSBtoRGB(fraction * 0.33f, 0.75f, 1.0f);
        context.fill(barX, barY, barX + Math.round(barW * fraction), barY + 4, barColor);
        if (target.getAbsorptionAmount() > 0.0f) {
            int gold = Math.round(barW * Math.min(1.0f, target.getAbsorptionAmount() / maxHealth));
            context.fill(barX, barY, barX + gold, barY + 1, YELLOW);
        }
        text(context, hpText, x + pad + 2, barY + 6, GRAY);
    }

    // ------------------------------------------------------------------ information (bottom left)
    private void drawInformation(DrawContext context, int x, int bottom) {
        List<Seg[]> lines = new ArrayList<>();
        boolean colored = coloredValues.getValue();
        int text = textColor.getValue().getRGB();

        if (coordinates.getValue()) {
            double px = mc.player.getX();
            double py = mc.player.getY();
            double pz = mc.player.getZ();
            String main = String.format(Locale.US, "%.1f, %.1f, %.1f", px, py, pz);
            String dimension = mc.world.getRegistryKey().getValue().getPath();
            String other = "";
            if (netherCoords.getValue()) {
                if (dimension.equals("overworld")) other = String.format(Locale.US, "  [%.0f, %.0f]", px / 8.0, pz / 8.0);
                else if (dimension.equals("the_nether")) other = String.format(Locale.US, "  [%.0f, %.0f]", px * 8.0, pz * 8.0);
            }
            lines.add(new Seg[]{new Seg("XYZ ", text), new Seg(main, colored ? accent.getValue().getRGB() : text), new Seg(other, GRAY)});
        }
        if (direction.getValue()) {
            Direction facing = mc.player.getHorizontalFacing();
            String label = switch (facing) {
                case NORTH -> "N (-Z)";
                case SOUTH -> "S (+Z)";
                case EAST -> "E (+X)";
                case WEST -> "W (-X)";
                default -> "?";
            };
            lines.add(new Seg[]{new Seg("Facing ", text), new Seg(label, colored ? accent.getValue().getRGB() : text)});
        }
        if (speed.getValue()) {
            lines.add(new Seg[]{new Seg("Speed ", text),
                    new Seg(String.format(Locale.US, "%.1f b/s", bps), colored ? accent.getValue().getRGB() : text)});
        }
        if (tps.getValue() && Phantom.TPS_COUNTER != null) {
            float value = Phantom.TPS_COUNTER.getAverageTPS();
            lines.add(new Seg[]{new Seg("TPS ", text),
                    new Seg(String.format(Locale.US, "%.1f", value), colored ? (value >= 19.0f ? GREEN : value >= 15.0f ? YELLOW : RED) : text)});
        }
        if (ping.getValue() && mc.getNetworkHandler() != null) {
            PlayerListEntry entry = mc.getNetworkHandler().getPlayerListEntry(mc.player.getUuid());
            int latency = entry == null ? 0 : entry.getLatency();
            lines.add(new Seg[]{new Seg("Ping ", text),
                    new Seg(latency + " ms", colored ? (latency < 60 ? GREEN : latency < 120 ? YELLOW : RED) : text)});
        }
        if (fps.getValue()) {
            int value = mc.getCurrentFps();
            lines.add(new Seg[]{new Seg("FPS ", text),
                    new Seg(String.valueOf(value), colored ? (value >= 100 ? GREEN : value >= 50 ? YELLOW : RED) : text)});
        }
        if (time.getValue()) {
            lines.add(new Seg[]{new Seg("Time ", text), new Seg(LocalTime.now().format(TIME_FORMAT), colored ? accent.getValue().getRGB() : text)});
        }

        int pad = pad();
        int height = mc.textRenderer.fontHeight + pad * 2;
        int y = bottom;
        for (int i = lines.size() - 1; i >= 0; i--) {
            Seg[] line = lines.get(i);
            int width = pad * 2 + 2;
            for (Seg seg : line) width += mc.textRenderer.getWidth(seg.text());
            y -= height;
            panel(context, x, y, x + width, y + height, themed(i * 0.08f), true, 1.0f);
            int tx = x + pad + 2;
            for (Seg seg : line) {
                text(context, seg.text(), tx, y + pad, seg.color());
                tx += mc.textRenderer.getWidth(seg.text());
            }
            y -= gap();
        }
    }

    // ------------------------------------------------------------------ armor durability (bottom right)
    private int drawArmor(DrawContext context, int right, int bottom) {
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        boolean any = false;
        for (EquipmentSlot slot : slots) if (!mc.player.getEquippedStack(slot).isEmpty()) any = true;
        if (!any) return bottom;

        int pad = pad();
        int slotWidth = 22;
        int width = pad * 2 + slotWidth * slots.length - 4;
        int height = 16 + mc.textRenderer.fontHeight + pad * 2 + 1;
        int left = right - width;
        int top = bottom - height;
        panel(context, left, top, right, top + height, themed(0.2f), false, 1.0f);
        for (int i = 0; i < slots.length; i++) {
            ItemStack stack = mc.player.getEquippedStack(slots[i]);
            if (stack.isEmpty()) continue;
            int ix = left + pad + i * slotWidth;
            context.drawItem(stack, ix, top + pad);
            if (stack.getMaxDamage() > 0) {
                int percent = Math.round((stack.getMaxDamage() - stack.getDamage()) * 100.0f / stack.getMaxDamage());
                String label = percent + "%";
                int color = Color.HSBtoRGB(Math.max(0, Math.min(100, percent)) / 100.0f * 0.33f, 0.8f, 1.0f);
                text(context, label, ix + 8 - mc.textRenderer.getWidth(label) / 2, top + pad + 17, color);
            }
        }
        return top - gap();
    }

    // ------------------------------------------------------------------ potion effects (bottom right, above armor)
    private void drawEffects(DrawContext context, int right, int bottom) {
        int pad = pad();
        int height = mc.textRenderer.fontHeight + pad * 2;
        int y = bottom;
        int index = 0;
        for (StatusEffectInstance effect : mc.player.getStatusEffects()) {
            String name = effect.getEffectType().value().getName().getString();
            if (effect.getAmplifier() > 0) name += " " + (effect.getAmplifier() + 1);
            String duration = effect.isInfinite() ? "inf" : formatDuration(effect.getDuration());
            int expiring = !effect.isInfinite() && effect.getDuration() < 200 ? RED : GRAY;
            int width = mc.textRenderer.getWidth(name) + mc.textRenderer.getWidth(" " + duration) + pad * 2;
            y -= height;
            int left = right - width;
            panel(context, left, y, right, y + height, themed(index * 0.1f), false, 1.0f);
            text(context, name, left + pad, y + pad, textColor.getValue().getRGB());
            text(context, " " + duration, left + pad + mc.textRenderer.getWidth(name), y + pad, expiring);
            y -= gap();
            index++;
        }
    }

    private static String formatDuration(int ticks) {
        int seconds = ticks / 20;
        return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60);
    }

    // ------------------------------------------------------------------ helpers
    private int pad() {
        return Math.round(padding.getValue());
    }

    private int gap() {
        return Math.round(spacing.getValue());
    }

    private int bgColor() {
        return (backgroundAlpha.getValue() << 24) | 0x0C0F16;
    }

    /** Panel background + colored bar on one side (barLeft = true for left aligned elements). */
    private void panel(DrawContext context, int x1, int y1, int x2, int y2, int barColor, boolean barLeft, float alpha) {
        HudLayout.expand(x1, y1, x2, y2);
        if (background.getValue()) context.fill(x1, y1, x2, y2, fade(bgColor(), alpha));
        if (accentBar.getValue()) {
            int bar = fade(barColor, alpha);
            if (barLeft) context.fill(x1, y1, x1 + 2, y2, bar);
            else context.fill(x2 - 2, y1, x2, y2, bar);
        }
    }

    private void text(DrawContext context, String text, int x, int y, int color) {
        if ((color >>> 24) < 8 || text.isEmpty()) return;
        context.drawText(mc.textRenderer, text, x, y, color, shadow.getValue());
    }

    private static int fade(int argb, float alpha) {
        int a = Math.round(((argb >>> 24) & 0xFF) * Math.max(0.0f, Math.min(1.0f, alpha)));
        return (a << 24) | (argb & 0xFFFFFF);
    }

    /** Accent color for the current ColorMode; offset moves along the gradient / rainbow. */
    private int themed(float offset) {
        long ms = System.currentTimeMillis();
        switch (colorMode.getValue()) {
            case Rainbow: {
                float hue = ((ms % 6000L) / 6000.0f + offset) % 1.0f;
                return Color.HSBtoRGB(hue, 0.55f, 1.0f);
            }
            case Gradient: {
                float t = (float) (Math.sin(ms / 900.0 + offset * 6.0) * 0.5 + 0.5);
                Color a = accent.getValue();
                Color b = accent2.getValue();
                int r = Math.round(a.getRed() + (b.getRed() - a.getRed()) * t);
                int g = Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t);
                int bl = Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t);
                return 0xFF000000 | (r << 16) | (g << 8) | bl;
            }
            default:
                return accent.getValue().getRGB();
        }
    }
}
