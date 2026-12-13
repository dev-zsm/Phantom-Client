package com.phantom.gui.setting;

import com.phantom.gui.CategoryFrame;
import com.phantom.gui.GuiScreen;
import com.phantom.gui.ModuleButton;
import com.phantom.gui.TypingCursor;
import com.phantom.settings.ColorSetting;
import com.phantom.util.models.EasingAnimation;
import com.phantom.util.render.RenderUtil;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.awt.Color;

/**
 * Color row (Hachimi ColorButton): right click opens the picker (saturation / brightness square, hue bar,
 * alpha bar, hex field). The small box next to the hex field toggles rainbow (Hachimi's "sync" button).
 */
public class ColorButton extends ConfigButton<Color> {
    private final ColorSetting color;
    private final EasingAnimation pickerAnimation = new EasingAnimation(false, 200.0f);
    private final TypingCursor cursor = new TypingCursor();
    /** hue, saturation, 1 - brightness, alpha */
    private float[] selectedColor;
    private int lastRgb;
    private String buffer;
    private boolean open;
    private boolean typing;

    public ColorButton(CategoryFrame frame, ModuleButton moduleButton, ColorSetting setting, float x, float y) {
        super(frame, moduleButton, setting, x, y);
        this.color = setting;
        syncFromSetting();
    }

    private void syncFromSetting() {
        Color base = color.getBaseColor();
        float[] hsb = Color.RGBtoHSB(base.getRed(), base.getGreen(), base.getBlue(), null);
        selectedColor = new float[]{hsb[0], hsb[1], 1.0f - hsb[2], base.getAlpha() / 255.0f};
        lastRgb = base.getRGB();
        buffer = String.format("%08x", lastRgb);
    }

    private static Color parseColor(String hex) {
        long value = Long.parseLong(hex, 16);
        if (hex.length() <= 6) value |= 0xFF000000L;
        return new Color((int) value, true);
    }

    @Override
    public void render(DrawContext context, float ix, float iy, float mouseX, float mouseY, float delta) {
        setHeight(rowHeight());
        x = ix;
        y = iy;
        float s = s();
        if (!typing && color.getBaseColor().getRGB() != lastRgb) syncFromSetting(); // changed elsewhere (config load...)

        rect(context, hoverFill(updateHover(mouseX, mouseY)));
        fill(context, ix + width * s - 11.0f * s, iy + 2.0f * s, 10.0f * s, 9.0f * s, gui().fixTransparency(color.getValue().getRGB()));
        drawStringScaled(context, config.getName(), ix + 2.0f * s, textY(iy), -1);

        if (pickerAnimation.getFactor() <= 0.01) {
            typing = false;
            return;
        }
        float w = width * s;
        float top = y + height * s;
        float squareTop = top + 2.0f * s;
        float hueTop = top + 4.0f * s + w;
        float alphaTop = top + 15.0f * s + w;
        float hexTop = top + 26.0f * s + w;

        if (GuiScreen.MOUSE_LEFT_HOLD && !color.isRainbow()) {
            boolean changed = false;
            if (isMouseOver(mouseX, mouseY, x + s, squareTop, w - s, w)) {
                selectedColor[1] = MathHelper.clamp((mouseX - (x + s)) / (w - 2.0f * s), 0.001f, 0.999f);
                selectedColor[2] = MathHelper.clamp((mouseY - squareTop) / w, 0.001f, 0.999f);
                changed = true;
            }
            if (isMouseOver(mouseX, mouseY, x + s, hueTop, w - 2.0f * s, 8.0f * s)) {
                selectedColor[0] = MathHelper.clamp((mouseX - (x + s)) / (w - 2.0f * s), 0.001f, 0.999f);
                changed = true;
            }
            if (isMouseOver(mouseX, mouseY, x + s, alphaTop, w - 2.0f * s, 8.0f * s)) {
                selectedColor[3] = MathHelper.clamp((mouseX - (x + s)) / (w - 2.0f * s), 0.0f, 1.0f);
                changed = true;
            }
            if (changed) {
                Color rgb = Color.getHSBColor(selectedColor[0], selectedColor[1], 1.0f - selectedColor[2]);
                Color picked = new Color(rgb.getRed(), rgb.getGreen(), rgb.getBlue(), Math.round(selectedColor[3] * 255.0f));
                color.setColor(picked);
                lastRgb = picked.getRGB();
                buffer = String.format("%08x", lastRgb);
            }
        }

        boolean canScissor = gui().getScaleFactor() == 1.0f;
        if (canScissor) enableScissor(context, x, top, x + w, top + getPickerHeight() * getScaledTime());

        float[] hsb = selectedColor;
        int hueColor = Color.HSBtoRGB(hsb[0], 1.0f, 1.0f) | 0xFF000000;
        // saturation (white -> hue) then brightness (clear -> black)
        RenderUtil.horizontalGradient(context, x + s, squareTop, x + w - s, squareTop + w, Color.WHITE, new Color(hueColor, true));
        context.fillGradient(Math.round(x + s), Math.round(squareTop), Math.round(x + w - s), Math.round(squareTop + w), 0x00000000, 0xFF000000);
        fill(context, x + s + (w - 2.0f * s) * hsb[1] - s, squareTop + w * hsb[2] - s, 2.0f * s, 2.0f * s, -1);
        // hue bar
        for (float i = 0.0f; i < w - 2.0f * s; i += s) {
            float hue = i / (w - 2.0f * s);
            fill(context, x + s + i, hueTop, s, 8.0f * s, Color.getHSBColor(hue, 1.0f, 1.0f).getRGB());
        }
        fill(context, x + s + (w - 2.0f * s) * hsb[0], hueTop, s, 8.0f * s, -1);
        // alpha bar on a checkerboard
        boolean flip = false;
        for (float i = 0.0f; i < w - 2.0f * s; i += 4.0f * s) {
            float cell = Math.min(4.0f * s, w - 2.0f * s - i);
            fill(context, x + s + i, alphaTop, cell, 4.0f * s, flip ? -1 : 0xFF909090);
            fill(context, x + s + i, alphaTop + 4.0f * s, cell, 4.0f * s, flip ? 0xFF909090 : -1);
            flip = !flip;
        }
        RenderUtil.horizontalGradient(context, x + s, alphaTop, x + w - s, alphaTop + 8.0f * s,
                new Color(hueColor & 0xFFFFFF, true), new Color(hueColor, true));
        fill(context, x + s + (w - 2.0f * s) * hsb[3], alphaTop, s, 8.0f * s, -1);
        // hex field + rainbow toggle
        fill(context, x + s, hexTop, w - 17.0f * s, 12.0f * s, 0x30909090);
        drawStringScaled(context, "#" + buffer + cursor.get(typing), x + 3.0f * s, hexTop + 2.0f * s, -1);
        float boxX = x + s + w - 15.0f * s;
        fill(context, boxX, hexTop, 13.0f * s, 12.0f * s, color.isRainbow() ? gui().getColor(1.0f) : 0x30909090);
        drawStringScaled(context, "R", boxX + 4.0f * s, hexTop + 2.0f * s, color.isRainbow() ? -1 : 0xFFAAAAAA);

        moduleButton.offset((float) (getPickerHeight() * pickerAnimation.getFactor()));
        frame.offset((float) (getPickerHeight() * pickerAnimation.getFactor() * moduleButton.getScaledTime()));
        if (canScissor) disableScissor(context);
    }

    @Override
    public void mouseClicked(double mouseX, double mouseY, int button) {
        float s = s();
        float w = width * s;
        float hexTop = y + height * s + 26.0f * s + w;
        boolean overHex = open && isMouseOver(mouseX, mouseY, x + s, hexTop, w - 17.0f * s, 12.0f * s);
        if (!overHex && typing) typing = false;
        if (isWithin(mouseX, mouseY) && button == 1) {
            open = !open;
            pickerAnimation.setState(open);
            gui().playClick();
        }
        if (button != 0 || !open) return;
        if (overHex) {
            if (typing) commit();
            else typing = true;
            gui().playClick();
        }
        if (isMouseOver(mouseX, mouseY, x + s + w - 15.0f * s, hexTop, 13.0f * s, 12.0f * s)) {
            color.setRainbow(!color.isRainbow());
            gui().playClick();
        }
    }

    private void commit() {
        try {
            color.setColor(parseColor(buffer.trim()));
        } catch (NumberFormatException ignored) {
            // keep the old color
        }
        syncFromSetting();
        typing = false;
    }

    @Override
    public void keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!typing) return;
        switch (keyCode) {
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> commit();
            case GLFW.GLFW_KEY_BACKSPACE -> {
                if (!buffer.isEmpty()) buffer = buffer.substring(0, buffer.length() - 1);
            }
            case GLFW.GLFW_KEY_ESCAPE -> {
                syncFromSetting();
                typing = false;
            }
            default -> {
            }
        }
    }

    @Override
    public void charTyped(char character, int modifiers) {
        if (typing && buffer.length() < 8 && Character.digit(character, 16) >= 0) buffer += character;
    }

    public float getPickerHeight() {
        return 39.0f * s() + width * s();
    }

    public float getScaledTime() {
        return (float) pickerAnimation.getFactor();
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
