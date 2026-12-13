package com.phantom.gui;

import com.phantom.gui.setting.BindButton;
import com.phantom.gui.setting.CheckboxButton;
import com.phantom.gui.setting.ColorButton;
import com.phantom.gui.setting.ConfigButton;
import com.phantom.gui.setting.DropdownButton;
import com.phantom.gui.setting.GroupButton;
import com.phantom.gui.setting.RegistryListButton;
import com.phantom.gui.setting.PageButton;
import com.phantom.gui.setting.SliderButton;
import com.phantom.gui.setting.TextButton;
import com.phantom.modules.Module;
import com.phantom.modules.impl.client.ClickGuiModule;
import com.phantom.settings.BindSetting;
import com.phantom.settings.BooleanSetting;
import com.phantom.settings.CategorySetting;
import com.phantom.settings.ChoiceSetting;
import com.phantom.settings.RegistrySetSetting;
import com.phantom.settings.ColorSetting;
import com.phantom.settings.EnumSetting;
import com.phantom.settings.KeySetting;
import com.phantom.settings.ModeSetting;
import com.phantom.settings.NumberSetting;
import com.phantom.settings.Setting;
import com.phantom.settings.StringSetting;
import com.phantom.util.models.EasingAnimation;
import net.minecraft.client.gui.DrawContext;

import java.awt.Color;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** One module of a category (Hachimi ModuleButton): left click toggles, right click unfolds its settings. */
@SuppressWarnings({"rawtypes", "unchecked"})
public class ModuleButton extends Component {
    private final Module module;
    private final CategoryFrame frame;
    private final List<ConfigButton<?>> configComponents = new CopyOnWriteArrayList<>();
    private final EasingAnimation settingsAnimation = new EasingAnimation(false, 200.0f);
    private final EasingAnimation toggleAnimation;
    private float off;
    private boolean open;

    public ModuleButton(Module module, CategoryFrame frame, float x, float y) {
        this.module = module;
        this.frame = frame;
        this.x = x;
        this.y = y;
        this.width = 103.0f;
        this.height = 13.0f;
        this.toggleAnimation = new EasingAnimation(module.isEnabled(), 300.0f);
        for (Setting<?> setting : module.getSettings()) {
            ConfigButton<?> button = create(setting, x, y);
            if (button != null) configComponents.add(button);
        }
    }

    private ConfigButton<?> create(Setting setting, float x, float y) {
        if (setting instanceof CategorySetting category) return new PageButton(frame, this, category, x, y);
        if (setting.isGroupOnly()) return new GroupButton(frame, this, setting, x, y);
        if (setting instanceof RegistrySetSetting list) return new RegistryListButton(frame, this, list, x, y);
        if (setting instanceof ChoiceSetting) return new DropdownButton(frame, this, setting, x, y);
        if (setting instanceof BooleanSetting) return new CheckboxButton(frame, this, setting, x, y);
        if (setting instanceof NumberSetting number) return new SliderButton(frame, this, number, x, y);
        if (setting instanceof EnumSetting || setting instanceof ModeSetting) return new DropdownButton(frame, this, setting, x, y);
        if (setting instanceof StringSetting) return new TextButton(frame, this, setting, x, y);
        if (setting instanceof BindSetting || setting instanceof KeySetting) return new BindButton(frame, this, setting, x, y);
        if (setting instanceof ColorSetting color) return new ColorButton(frame, this, color, x, y);
        return null;
    }

    @Override
    public void render(DrawContext context, float mouseX, float mouseY, float delta) {
        render(context, x, y, mouseX, mouseY, delta);
    }

    public void render(DrawContext context, float ix, float iy, float mouseX, float mouseY, float delta) {
        setHeight(textHeight() + 4.0f);
        x = ix;
        y = iy;
        float s = s();
        toggleAnimation.setState(module.isEnabled());
        float scaledTime = (float) toggleAnimation.getFactor();
        boolean fill = scaledTime > 0.01f;
        scaledTime *= 1.7f;
        if (module instanceof ClickGuiModule) {
            scaledTime = 1.7f;
            fill = true;
        }
        boolean hovered = isWithin(mouseX, mouseY);
        if (hovered != hoverAnimation.getState()) hoverAnimation.setState(hovered);
        double hover = Math.max(0.0, Math.min(1.0, hoverAnimation.getFactor()));

        boolean searching = SearchButton.SEARCH_TEXT != null && !SearchButton.SEARCH_TEXT.isEmpty();
        boolean filteredOut = searching && !module.getName().toLowerCase().contains(SearchButton.SEARCH_TEXT.toLowerCase());
        int hoverAlpha = (int) ((filteredOut ? 20 : 45) * hover);
        int hoverAlpha2 = (int) ((filteredOut ? 15 : 35) * hover);
        int unfilledColor = gui().fixTransparency(new Color(hoverAlpha, hoverAlpha, hoverAlpha + 10, 30 + hoverAlpha).getRGB());
        rect(context, fill ? GuiTheme.accent(frame.getCategory(), (filteredOut ? 35 : 80) + hoverAlpha2, scaledTime) : unfilledColor);
        if (fill && scaledTime > 0.99f) fill(context, ix, iy, s, height * s, GuiTheme.accent(frame.getCategory(), 220));

        int whiteText = -1;
        int grayText = 0xFFAAAAAA;
        int colorText = scaledTime > 0.99f ? whiteText : grayText;
        if (searching) colorText = filteredOut ? grayText : whiteText;
        drawStringScaled(context, module.getName(), ix + 2.0f * s, iy + 3.0f * s, colorText);

        if (settingsAnimation.getFactor() > 0.01) {
            off = y + height * s + s;
            float fheight = 0.0f;
            for (ConfigButton<?> configButton : configComponents) {
                if (!configButton.getConfig().isVisible()) continue;
                fheight += configButton.getHeight();
                if (configButton instanceof ColorButton picker && picker.getScaledTime() > 0.01f) {
                    fheight += picker.getPickerHeight() * picker.getScaledTime() * getScaledTime();
                }
            }
            boolean canScissor = gui().getScaleFactor() == 1.0f;
            if (canScissor) {
                enableScissor(context, x, off - s, x + width * s, off + 3.0f * s + fheight * settingsAnimation.getFactor());
            }
            for (ConfigButton<?> configButton : configComponents) {
                if (!configButton.getConfig().isVisible()) continue;
                configButton.render(context, ix + 2.0f * s, off, mouseX, mouseY, delta);
                frame.offset((float) (configButton.getHeight() * settingsAnimation.getFactor()));
                off += configButton.getHeight();
            }
            if (fill) {
                int lineColor = GuiTheme.accent(frame.getCategory(), 100 + hoverAlpha2, scaledTime);
                float top = y + height * s;
                fill(context, ix, top, s, off - top + s, lineColor);
                fill(context, ix + width * s - s, top, s, off - top + s, lineColor);
                fill(context, ix, off + s, width * s, s, lineColor);
            }
            if (canScissor) disableScissor(context);
            frame.offset((float) (3.0f * s * settingsAnimation.getFactor()));
        } else {
            for (ConfigButton<?> configButton : configComponents) configButton.endTyping();
        }
    }

    @Override
    public void mouseClicked(double mouseX, double mouseY, int button) {
        if (isWithin(mouseX, mouseY)) {
            if (button == 0) {
                module.toggle();
            } else if (button == 1) {
                open = !open;
                settingsAnimation.setState(open);
            }
            gui().playClick();
        }
        if (open) {
            for (ConfigButton<?> component : configComponents) {
                if (component.getConfig().isVisible()) component.mouseClicked(mouseX, mouseY, button);
            }
        }
    }

    @Override
    public void mouseReleased(double mouseX, double mouseY, int button) {
        if (!open) return;
        for (ConfigButton<?> component : configComponents) {
            if (component.getConfig().isVisible()) component.mouseReleased(mouseX, mouseY, button);
        }
    }

    @Override
    public void keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!open) return;
        for (ConfigButton<?> component : configComponents) {
            if (component.getConfig().isVisible()) component.keyPressed(keyCode, scanCode, modifiers);
        }
    }

    @Override
    public void charTyped(char character, int modifiers) {
        if (!open) return;
        for (ConfigButton<?> component : configComponents) {
            if (component.getConfig().isVisible()) component.charTyped(character, modifiers);
        }
    }

    public void offset(float in) {
        off += in;
    }

    public boolean isOpen() {
        return open;
    }

    public float getScaledTime() {
        return (float) settingsAnimation.getFactor();
    }

    public Module getModule() {
        return module;
    }

    public List<ConfigButton<?>> getConfigButtons() {
        return configComponents;
    }
}
