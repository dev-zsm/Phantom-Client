package com.phantom.gui;

import com.phantom.util.CustomTextures;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.CharInput;
import net.minecraft.client.input.KeyInput;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** CustomTexture window: every item and block, searchable. Click one to redraw its texture. */
public class TextureBrowserScreen extends Screen {
    private static final int CELL = 22;
    private static List<Entry> all;

    private record Entry(Identifier id, ItemStack stack, boolean preferBlock) {
    }

    private final Ui ui = new Ui("browser");
    private final Ui.TextField search = new Ui.TextField();
    private final List<Entry> shown = new ArrayList<>();
    private String lastQuery = null;
    private float scroll;
    private boolean click, hold;
    private boolean confirmReset;

    public TextureBrowserScreen() {
        super(Text.literal("Custom textures"));
        search.focused = true;
        if (all == null) {
            all = new ArrayList<>();
            for (Item item : Registries.ITEM) {
                if (item == Items.AIR) continue;
                all.add(new Entry(Registries.ITEM.getId(item), new ItemStack(item), item instanceof BlockItem));
            }
            for (Block block : Registries.BLOCK) {
                if (block == Blocks.AIR || block.asItem() != Items.AIR) continue;
                all.add(new Entry(Registries.BLOCK.getId(block), null, true));
            }
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0xE6101018);
        float s = Component.s();
        String query = search.text.trim().toLowerCase(Locale.ROOT);
        if (!query.equals(lastQuery)) {
            lastQuery = query;
            shown.clear();
            for (Entry e : all) if (query.isEmpty() || e.id.toString().contains(query)) shown.add(e);
            scroll = 0;
        }

        float pw = Math.min(260 * s, width - 20);
        ui.begin(context, mouseX, mouseY, click, hold, 10, 8, pw);
        ui.field(search, "Search an item or a block...");
        int act = ui.buttons(confirmReset ? "Sure? Reset ALL" : "Reset all", "Close");
        if (act == 0) {
            if (confirmReset) {
                CustomTextures.removeAll();
                confirmReset = false;
            } else {
                confirmReset = true;
            }
        }
        if (act == 1) close();
        Component.drawText(context, shown.size() + " results - click one to redraw it (highlighted = customized)", 10, ui.y() + 1, 0xFFAAAAAA);

        int top = (int) (ui.y() + 14 * s);
        int cols = Math.max(1, (width - 20) / CELL);
        int rows = (shown.size() + cols - 1) / cols;
        float maxScroll = Math.max(0, rows * CELL - (height - top - 6));
        scroll = MathHelper.clamp(scroll, 0, maxScroll);

        Entry hovered = null;
        context.enableScissor(0, top, width, height - 4);
        int first = Math.max(0, (int) (scroll / CELL)) * cols;
        int last = Math.min(shown.size(), first + (((height - top) / CELL) + 2) * cols);
        for (int i = first; i < last; i++) {
            Entry e = shown.get(i);
            int x = 10 + (i % cols) * CELL;
            int y = top + (i / cols) * CELL - (int) scroll;
            boolean over = Component.isMouseOver(mouseX, mouseY, x, y, CELL - 1, CELL - 1) && mouseY >= top;
            boolean custom = CustomTextures.has(e.id);
            context.fill(x, y, x + CELL - 1, y + CELL - 1, over ? 0x66FFFFFF : 0x40000000);
            if (custom) GuiRenderer.drawBorder(context, x, y, CELL - 1, CELL - 1, GuiTheme.accent(null, 255));
            if (e.stack != null) context.drawItem(e.stack, x + 3, y + 3);
            else context.drawText(textRenderer, "blk", x + 2, y + 7, 0xFFAAAAAA, false);
            if (over) hovered = e;
        }
        context.disableScissor();

        if (hovered != null) {
            String label = hovered.id.toString() + (CustomTextures.has(hovered.id) ? "  [custom]" : "");
            int tw = (int) (Component.textWidth(label) * s);
            int tx = Math.min(mouseX + 10, width - tw - 8);
            context.fill(tx - 2, mouseY - 12, tx + tw + 3, mouseY, 0xEE000000);
            Component.drawText(context, label, tx, mouseY - 11, -1);
            if (click) openEditor(hovered);
        }
        click = false;
    }

    private void openEditor(Entry e) {
        CustomTextures.Target target = CustomTextures.resolve(e.id, e.preferBlock);
        if (target.w() * target.h() > 64 * 64 * 2) {
            com.phantom.commands.CommandManager.print(Text.literal("Texture too big to edit here (" + target.w() + "x" + target.h() + ")."));
            return;
        }
        MinecraftClient.getInstance().setScreen(new PixelEditorScreen(e.id.toString(), target.w(), target.h(), target.pixels(),
                image -> CustomTextures.save(target.id(), image),
                CustomTextures.has(e.id) ? () -> CustomTextures.remove(e.id) : null,
                () -> MinecraftClient.getInstance().setScreen(this)));
    }

    @Override
    public boolean mouseClicked(Click c, boolean doubled) {
        if (c.button() == 0) {
            click = true;
            hold = true;
        }
        return true;
    }

    @Override
    public boolean mouseReleased(Click c) {
        if (c.button() == 0) hold = false;
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        scroll -= (float) verticalAmount * CELL * 2;
        return true;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (search.focused) {
            if (input.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
                close();
                return true;
            }
            search.key(input.key(), input.modifiers());
            return true;
        }
        return super.keyPressed(input);
    }

    @Override
    public boolean charTyped(CharInput input) {
        String value = input.asString();
        for (int i = 0; i < value.length(); i++) search.typeChar(value.charAt(i));
        return true;
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
    }

    @Override
    public void close() {
        MinecraftClient.getInstance().setScreen(null);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
