package com.phantom.gui.setting;

import com.phantom.gui.CategoryFrame;
import com.phantom.gui.ModuleButton;
import com.phantom.settings.CategorySetting;
import net.minecraft.client.gui.DrawContext;

/** Foldable page header of Phantom modules (setPage): click to show / hide the settings under it. */
public class PageButton extends ConfigButton<Boolean> {
    private final CategorySetting category;

    public PageButton(CategoryFrame frame, ModuleButton moduleButton, CategorySetting category, float x, float y) {
        super(frame, moduleButton, category, x, y);
        this.category = category;
    }

    @Override
    public void render(DrawContext context, float ix, float iy, float mouseX, float mouseY, float delta) {
        setHeight(rowHeight());
        x = ix;
        y = iy;
        int hoverAlpha = updateHover(mouseX, mouseY);
        rect(context, category.isOpen() ? gui().getColor(45 + hoverAlpha / 2) : hoverFill(hoverAlpha));
        String name = category.getName();
        drawStringScaled(context, name, ix + 2.0f * s(), textY(iy), -1);
        drawStringScaled(context, category.isOpen() ? " ▲" : " ▼", ix + 2.0f * s() + textWidth(name) * s(), textY(iy), 0xFFAAAAAA);
    }

    @Override
    public void mouseClicked(double mouseX, double mouseY, int button) {
        if (isWithin(mouseX, mouseY) && (button == 0 || button == 1)) {
            category.setOpen(!category.isOpen());
            gui().playClick();
        }
    }
}
