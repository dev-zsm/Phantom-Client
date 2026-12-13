package com.phantom.gui;

import net.minecraft.client.gui.DrawContext;
import org.lwjgl.glfw.GLFW;

/** "Search..." box at the top of the Client column: modules not matching are grayed out (Hachimi SearchButton). */
public class SearchButton extends Component {
    public static String SEARCH_TEXT = null;
    private final TypingCursor cursor = new TypingCursor();
    private String buffer = "";
    private boolean typing;

    public SearchButton(float x, float y) {
        this.x = x;
        this.y = y;
        this.width = 103.0f;
        this.height = 13.0f;
    }

    @Override
    public void render(DrawContext context, float mouseX, float mouseY, float delta) {
        render(context, x, y, mouseX, mouseY, delta);
    }

    public void render(DrawContext context, float ix, float iy, float mouseX, float mouseY, float delta) {
        setHeight(textHeight() + 4.0f);
        x = ix;
        y = iy;
        int outline = gui().getColor(1.7f);
        fill(context, ix + 1.0f, iy, 1.0, getHeight(), outline);
        fill(context, ix + getWidth() - 2.0f, iy, 1.0, getHeight(), outline);
        fill(context, ix + 1.0f, iy - 1.0f, getWidth() - 2.0f, 1.0, outline);
        fill(context, ix + 1.0f, iy + getHeight(), getWidth() - 2.0f, 1.0, outline);
        rect(context, gui().fixTransparency(0x33000000));
        drawStringScaled(context, typing ? buffer + cursor.get(true) : "Search...", ix + 5.0f * s(), iy + 3.0f * s(), -1);
    }

    private void clear() {
        typing = false;
        SEARCH_TEXT = null;
        buffer = "";
    }

    @Override
    public void mouseClicked(double mouseX, double mouseY, int button) {
        if (isWithin(mouseX, mouseY)) {
            if (button == 0) {
                typing = !typing;
                if (!typing) clear();
                gui().playClick();
            }
        } else {
            clear();
        }
    }

    @Override
    public void keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!typing) return;
        switch (keyCode) {
            case GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> clear();
            case GLFW.GLFW_KEY_BACKSPACE -> {
                if (!buffer.isEmpty()) buffer = buffer.substring(0, buffer.length() - 1);
                SEARCH_TEXT = buffer;
            }
            default -> {
            }
        }
    }

    @Override
    public void charTyped(char character, int modifiers) {
        if (typing) {
            buffer += character;
            SEARCH_TEXT = buffer;
        }
    }

    public boolean isTyping() {
        return typing;
    }
}
