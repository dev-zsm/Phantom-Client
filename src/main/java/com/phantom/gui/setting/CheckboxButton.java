package com.phantom.gui.setting;

import com.phantom.gui.CategoryFrame;
import com.phantom.gui.ModuleButton;
import com.phantom.settings.Setting;
import com.phantom.util.models.EasingAnimation;
import net.minecraft.client.gui.DrawContext;

/**
 * Boolean row: filled with the client color when on (Hachimi CheckboxButton). When other settings depend on it
 * (Zio visuals), right click unfolds / folds them, shown by the arrow.
 */
public class CheckboxButton extends ConfigButton<Boolean> {
    private final EasingAnimation checkboxAnimation;

    public CheckboxButton(CategoryFrame frame, ModuleButton moduleButton, Setting<Boolean> config, float x, float y) {
        super(frame, moduleButton, config, x, y);
        checkboxAnimation = new EasingAnimation(config.getValue(), 200.0f);
    }

    @Override
    public void render(DrawContext context, float ix, float iy, float mouseX, float mouseY, float delta) {
        setHeight(rowHeight());
        x = ix;
        y = iy;
        checkboxAnimation.setState(config.getValue());
        int hoverAlpha = updateHover(mouseX, mouseY);
        double factor = checkboxAnimation.getFactor();
        rect(context, factor > 0.01 ? gui().getColor(100 + hoverAlpha, (float) factor) : hoverFill(hoverAlpha));
        String name = config.getName();
        drawStringScaled(context, name, ix + 2.0f * s(), textY(iy), -1);
        if (config.visibilityDependency) {
            String arrow = config.isExpanded() ? "-" : "+";
            drawStringScaled(context, arrow, ix + width * s() - (textWidth(arrow) + 3.0f) * s(), textY(iy), 0xFFAAAAAA);
        }
    }

    @Override
    public void mouseClicked(double mouseX, double mouseY, int button) {
        if (!isWithin(mouseX, mouseY)) return;
        if (button == 0) {
            config.setValue(!config.getValue());
            gui().playClick();
        } else if (button == 1 && config.visibilityDependency) {
            config.setExpanded(!config.expanded);
            gui().playClick();
        }
    }
}
