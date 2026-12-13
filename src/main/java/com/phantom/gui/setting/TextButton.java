package com.phantom.gui.setting;

import com.phantom.gui.CategoryFrame;
import com.phantom.gui.ModuleButton;
import com.phantom.gui.TypingCursor;
import com.phantom.settings.Setting;
import net.minecraft.client.gui.DrawContext;
import org.lwjgl.glfw.GLFW;

/** Text row: left click to type, Enter to apply, Esc to cancel (Hachimi TextButton). */
public class TextButton extends ConfigButton<String> {
    private final TypingCursor cursor = new TypingCursor();
    private String buffer;
    private boolean typing;

    public TextButton(CategoryFrame frame, ModuleButton moduleButton, Setting<String> config, float x, float y) {
        super(frame, moduleButton, config, x, y);
        buffer = config.getValue();
    }

    @Override
    public void render(DrawContext context, float ix, float iy, float mouseX, float mouseY, float delta) {
        setHeight(rowHeight());
        x = ix;
        y = iy;
        if (!typing) buffer = config.getValue();
        rect(context, hoverFill(updateHover(mouseX, mouseY)));
        if (typing) {
            drawStringScaled(context, buffer + cursor.get(true), ix + 2.0f * s(), textY(iy), -1);
        } else {
            String name = config.getName();
            drawStringScaled(context, name, ix + 2.0f * s(), textY(iy), -1);
            drawStringScaled(context, " " + buffer, ix + 2.0f * s() + textWidth(name) * s(), textY(iy), 0xFFAAAAAA);
        }
    }

    @Override
    public void mouseClicked(double mouseX, double mouseY, int button) {
        if (isWithin(mouseX, mouseY)) {
            if (button == 0) {
                if (typing) {
                    config.setValue(buffer);
                    typing = false;
                } else {
                    typing = true;
                }
                gui().playClick();
            }
        } else {
            endTyping();
        }
    }

    @Override
    public void keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!typing) return;
        switch (keyCode) {
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                config.setValue(buffer);
                typing = false;
            }
            case GLFW.GLFW_KEY_BACKSPACE -> {
                if (!buffer.isEmpty()) buffer = buffer.substring(0, buffer.length() - 1);
            }
            case GLFW.GLFW_KEY_ESCAPE -> {
                buffer = config.getValue();
                typing = false;
            }
            default -> {
            }
        }
    }

    @Override
    public void charTyped(char character, int modifiers) {
        if (typing) buffer += character;
    }

    @Override
    public boolean isCapturingKeys() {
        return typing;
    }

    @Override
    public void endTyping() {
        typing = false;
    }
}
