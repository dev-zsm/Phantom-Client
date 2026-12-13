package com.phantom.gui.setting;

import com.phantom.gui.CategoryFrame;
import com.phantom.gui.ModuleButton;
import com.phantom.settings.Setting;
import net.minecraft.client.gui.DrawContext;

/** Foldable group title of the Zio visuals (a setting marked as group): click shows / hides the settings under it. */
public class GroupButton extends ConfigButton<Object> {
    @SuppressWarnings("unchecked")
    public GroupButton(CategoryFrame frame, ModuleButton moduleButton, Setting<?> group, float x, float y) {
        super(frame, moduleButton, (Setting<Object>) group, x, y);
    }

    @Override
    public void render(DrawContext context, float ix, float iy, float mouseX, float mouseY, float delta) {
        setHeight(rowHeight());
        x = ix;
        y = iy;
        int hoverAlpha = updateHover(mouseX, mouseY);
        boolean open = config.isExpanded();
        rect(context, open ? gui().getColor(45 + hoverAlpha / 2) : hoverFill(hoverAlpha));
        String name = config.getName();
        drawStringScaled(context, name, ix + 2.0f * s(), textY(iy), -1);
        drawStringScaled(context, open ? " ▲" : " ▼", ix + 2.0f * s() + textWidth(name) * s(), textY(iy), 0xFFAAAAAA);
    }

    @Override
    public void mouseClicked(double mouseX, double mouseY, int button) {
        if (isWithin(mouseX, mouseY) && (button == 0 || button == 1)) {
            config.setExpanded(!config.expanded);
            gui().playClick();
        }
    }
}
