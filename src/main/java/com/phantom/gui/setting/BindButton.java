package com.phantom.gui.setting;

import com.phantom.gui.CategoryFrame;
import com.phantom.gui.ModuleButton;
import com.phantom.settings.Bind;
import com.phantom.settings.BindSetting;
import com.phantom.settings.KeySetting;
import com.phantom.settings.Setting;
import com.phantom.utils.KeyboardUtils;
import net.minecraft.client.gui.DrawContext;
import org.lwjgl.glfw.GLFW;

/**
 * Keybind row (Hachimi BindButton): left click = listen, then press a key or a mouse button (not left / right);
 * right click = clear; Esc / Backspace while listening = clear.
 * Works for the module "Bind" row (BindSetting, mouse = -button-1) and for KeySetting (Bind, mouse = 1000+button).
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public class BindButton extends ConfigButton<Object> {
    private boolean listening;

    public BindButton(CategoryFrame frame, ModuleButton moduleButton, Setting setting, float x, float y) {
        super(frame, moduleButton, setting, x, y);
    }

    private Setting raw() {
        return config;
    }

    private String keyName() {
        if (raw() instanceof KeySetting key) return key.getValue().toString();
        return KeyboardUtils.getKeyName(((BindSetting) raw()).getValue());
    }

    private void clear() {
        if (raw() instanceof KeySetting key) key.setValue(Bind.none());
        else ((BindSetting) raw()).setValue(0);
    }

    private void setKey(int keyCode) {
        if (raw() instanceof KeySetting key) key.setValue(new Bind(keyCode));
        else ((BindSetting) raw()).setValue(keyCode);
    }

    private void setMouse(int button) {
        if (raw() instanceof KeySetting key) key.setValue(Bind.fromMouseButton(button));
        else ((BindSetting) raw()).setValue(-button - 1);
    }

    @Override
    public void render(DrawContext context, float ix, float iy, float mouseX, float mouseY, float delta) {
        setHeight(rowHeight());
        x = ix;
        y = iy;
        rect(context, hoverFill(updateHover(mouseX, mouseY)));
        String name = config.getName();
        drawStringScaled(context, name, ix + 2.0f * s(), textY(iy), -1);
        drawStringScaled(context, " " + (listening ? "..." : keyName()), ix + 2.0f * s() + textWidth(name) * s(), textY(iy), 0xFFAAAAAA);
    }

    @Override
    public void mouseClicked(double mouseX, double mouseY, int button) {
        if (!isWithin(mouseX, mouseY)) return;
        if (button == 0) {
            listening = !listening;
        } else if (button == 1 && !listening) {
            clear();
        } else if (listening) {
            if (button != 1) setMouse(button);
            listening = false;
        }
        gui().playClick();
    }

    @Override
    public void keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!listening) return;
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_BACKSPACE || keyCode == GLFW.GLFW_KEY_DELETE) clear();
        else setKey(keyCode);
        listening = false;
    }

    @Override
    public boolean isCapturingKeys() {
        return listening;
    }

    @Override
    public void endTyping() {
        listening = false;
    }
}
