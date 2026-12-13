package com.phantom.gui;

import com.phantom.modules.Module;
import com.phantom.modules.impl.client.ClickGuiModule;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.MathHelper;

/** "GUI" tab: colors, corner radius, accent style and outline of the category frames, per category colors. */
public class ThemeTab {
    private static final String[] STYLES = {"Left", "Top", "Bottom", "None"};
    private final Ui ui = new Ui("theme");
    private float scroll;

    public void render(DrawContext ctx, int mx, int my, int sw, int sh, boolean click, boolean hold) {
        float s = Component.s();
        float top = GuiScreen.barHeight() + 8 * s;
        float pw = Math.min(260 * s, sw - 20);
        float px = (sw - pw) / 2.0f;
        GuiTheme.fillRound(ctx, px - 4 * s, top - 4 * s, pw + 8 * s, sh - top - 2 * s, 3, 0xCC0B0B12, true, true);
        boolean clip = ClickGuiModule.getInstance().getScaleFactor() == 1.0f;
        if (clip) ctx.enableScissor((int) (px - 4 * s), (int) (top - 4 * s), (int) (px + pw + 4 * s), sh - 4);

        float start = top - scroll;
        ui.begin(ctx, mx, my, click, hold, px, start, pw);
        ui.heading("Category frames");
        GuiTheme.radius = (int) ui.slider("Corner radius", GuiTheme.radius, 0, 8, 0);
        GuiTheme.headerPad = (int) ui.slider("Header height", GuiTheme.headerPad, 0, 8, 0);
        GuiTheme.accentStyle = GuiTheme.AccentStyle.values()[ui.cycle("Accent style", GuiTheme.accentStyle.ordinal(), STYLES)];
        GuiTheme.outline = ui.toggle("Outline", GuiTheme.outline);
        if (GuiTheme.outline) GuiTheme.outlineColor = 0xFF000000 | ui.color("outline", "Outline color", GuiTheme.outlineColor, false);
        GuiTheme.headerColor = ui.color("header", "Header color", GuiTheme.headerColor, true);
        GuiTheme.bodyColor = ui.color("body", "Body color", GuiTheme.bodyColor, true);
        GuiTheme.dimColor = ui.color("dim", "Screen dim", GuiTheme.dimColor, true);
        GuiTheme.textColor = 0xFF000000 | ui.color("text", "Title text color", GuiTheme.textColor, false);

        ui.space(3);
        ui.heading("Accent");
        boolean custom = GuiTheme.accentColor != 0;
        boolean now = ui.toggle("Custom accent", custom);
        if (now && !custom) GuiTheme.accentColor = 0xFF000000 | ClickGuiModule.getInstance().getBaseColor().getRGB();
        if (!now) GuiTheme.accentColor = 0;
        if (GuiTheme.accentColor != 0) GuiTheme.accentColor = 0xFF000000 | ui.color("accent", "Accent color", GuiTheme.accentColor, false);
        else ui.text("Follows the ClickGui color setting", 0xFF888888);

        ui.space(3);
        ui.heading("Per category colors");
        for (Module.Category category : Module.Category.values()) {
            int current = GuiTheme.CATEGORY_COLORS.getOrDefault(category, 0xFF000000 | GuiTheme.baseRgb(null));
            int picked = 0xFF000000 | ui.color("cat." + category.name(), category.getDisplayName(), current, false);
            if (picked != current) GuiTheme.CATEGORY_COLORS.put(category, picked);
        }
        int act = ui.buttons("Clear category colors", "Reset theme");
        if (act == 0) GuiTheme.CATEGORY_COLORS.clear();
        if (act == 1) GuiTheme.reset();

        float content = ui.y() - start;
        float view = sh - top - 8 * s;
        scroll = MathHelper.clamp(scroll, 0, Math.max(0, content - view));
        if (clip) ctx.disableScissor();
    }

    public void scrolled(double amount) {
        scroll -= (float) amount * 30;
        if (scroll < 0) scroll = 0;
    }
}
