package com.phantom.gui;

import com.phantom.modules.impl.client.ClickGuiModule;
import com.phantom.settings.RegistrySetSetting;
import net.minecraft.block.Block;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.entity.EntityType;
import net.minecraft.item.SpawnEggItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Picks the entries of a list setting (Search / Xray blocks, ESP entities, NoRender...): left the whole registry
 * filtered by the search box, right what is selected. Click an entry to add / remove it.
 */
public class RegistryListScreen<E> extends Screen {
    private static final int ROW = 18;
    private static final int PANEL_BG = 0xC0101018;
    private final Screen parent;
    private final RegistrySetSetting<E> setting;
    private final List<E> all = new ArrayList<>();
    private List<E> filtered = new ArrayList<>();
    private TextFieldWidget search;
    private int leftScroll;
    private int rightScroll;

    public RegistryListScreen(Screen parent, RegistrySetSetting<E> setting) {
        super(Text.literal(setting.getName()));
        this.parent = parent;
        this.setting = setting;
        for (E entry : setting.getAvailableEntries()) {
            if (setting.formatEntry(entry) != null) all.add(entry);
        }
        all.sort(Comparator.comparing(this::label));
        filtered = new ArrayList<>(all);
    }

    private String label(E entry) {
        Identifier id = setting.getRegistry().getId(entry);
        if (id == null) return "?";
        String path = id.getPath().replace('_', ' ');
        return Character.toUpperCase(path.charAt(0)) + path.substring(1);
    }

    private ItemStack icon(E entry) {
        if (entry instanceof Block block) return new ItemStack(block.asItem());
        if (entry instanceof Item item) return new ItemStack(item);
        if (entry instanceof EntityType<?> type) {
            SpawnEggItem egg = SpawnEggItem.forEntity(type);
            return egg != null ? new ItemStack(egg) : new ItemStack(Items.NAME_TAG);
        }
        return ItemStack.EMPTY;
    }

    private int panelW() { return width / 2 - 24; }
    private int top() { return 46; }
    private int listH() { return height - top() - 36; }

    @Override
    protected void init() {
        search = addDrawableChild(new TextFieldWidget(textRenderer, 16, 22, panelW(), 18, Text.literal("Search")));
        search.setPlaceholder(Text.literal("Rechercher..."));
        search.setChangedListener(text -> {
            String q = text.toLowerCase(Locale.ROOT).trim();
            filtered = new ArrayList<>();
            for (E entry : all) {
                Identifier id = setting.getRegistry().getId(entry);
                if (q.isEmpty() || label(entry).toLowerCase(Locale.ROOT).contains(q) || (id != null && id.toString().contains(q))) filtered.add(entry);
            }
            leftScroll = 0;
        });
        setInitialFocus(search);
        addDrawableChild(ButtonWidget.builder(Text.literal("Tout retirer"), b -> {
            setting.getValue().clear();
            setting.runChangeCallback();
        }).dimensions(width / 2 + 8, 20, 90, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Défaut"), b -> setting.reset()).dimensions(width / 2 + 102, 20, 60, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Retour"), b -> close()).dimensions(width - 116, height - 28, 100, 20).build());
    }

    private static int accent() {
        ClickGuiModule gui = ClickGuiModule.getInstance();
        Color c = gui != null ? gui.getBaseColor() : new Color(130, 60, 220);
        return c.getRGB() | 0xFF000000;
    }

    private List<E> selected() {
        List<E> out = new ArrayList<>(setting.getValue());
        out.removeIf(e -> setting.formatEntry(e) == null);
        out.sort(Comparator.comparing(this::label));
        return out;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        int accent = accent();
        context.drawCenteredTextWithShadow(textRenderer, setting.getName() + " (" + setting.getValue().size() + ")", width / 2, 8, -1);
        drawList(context, 16, filtered, leftScroll, mouseX, mouseY, accent, true);
        drawList(context, width / 2 + 8, selected(), rightScroll, mouseX, mouseY, accent, false);
        super.render(context, mouseX, mouseY, delta);
    }

    private void drawList(DrawContext context, int x, List<E> list, int scroll, int mouseX, int mouseY, int accent, boolean markSelected) {
        int y0 = top();
        int w = panelW();
        int h = listH();
        context.fill(x, y0 - 2, x + w, y0 + h, PANEL_BG);
        context.fill(x, y0 - 2, x + 2, y0 + h, accent);
        context.enableScissor(x, y0, x + w, y0 + h);
        int visible = h / ROW + 1;
        for (int i = scroll; i < list.size() && i < scroll + visible; i++) {
            E entry = list.get(i);
            int ry = y0 + (i - scroll) * ROW;
            boolean on = setting.containsEntry(entry);
            boolean hover = mouseX >= x && mouseX < x + w && mouseY >= ry && mouseY < ry + ROW && mouseY < y0 + h;
            if (markSelected && on) context.fill(x + 2, ry, x + w, ry + ROW, (accent & 0x00FFFFFF) | 0x60000000);
            else if (hover) context.fill(x + 2, ry, x + w, ry + ROW, 0x30FFFFFF);
            context.drawItem(icon(entry), x + 5, ry + 1);
            context.drawTextWithShadow(textRenderer, label(entry), x + 25, ry + 5, on ? -1 : 0xFFAAAAAA);
        }
        context.disableScissor();
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (click.button() == 0) {
            E hit = entryAt(click.x(), click.y(), 16, filtered, leftScroll);
            if (hit == null) hit = entryAt(click.x(), click.y(), width / 2 + 8, selected(), rightScroll);
            if (hit != null) {
                setting.toggleEntry(hit);
                return true;
            }
        }
        return super.mouseClicked(click, doubled);
    }

    private E entryAt(double mx, double my, int x, List<E> list, int scroll) {
        int y0 = top();
        if (mx < x || mx >= x + panelW() || my < y0 || my >= y0 + listH()) return null;
        int index = scroll + (int) ((my - y0) / ROW);
        return index >= 0 && index < list.size() ? list.get(index) : null;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        int step = (int) Math.signum(verticalAmount) * 3;
        int visible = listH() / ROW;
        if (mouseX < width / 2.0) leftScroll = Math.max(0, Math.min(leftScroll - step, Math.max(0, filtered.size() - visible)));
        else rightScroll = Math.max(0, Math.min(rightScroll - step, Math.max(0, setting.getValue().size() - visible)));
        return true;
    }

    @Override
    public void close() {
        if (client != null) client.setScreen(parent);
    }
}
