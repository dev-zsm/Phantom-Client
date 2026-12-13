package com.phantom.gui.setting;

import com.phantom.gui.CategoryFrame;
import com.phantom.gui.GuiScreen;
import com.phantom.gui.ModuleButton;
import com.phantom.settings.NumberSetting;
import net.minecraft.client.gui.DrawContext;
import org.lwjgl.glfw.GLFW;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Number row: hold left click to slide, right click to type a value (Hachimi SliderButton). */
@SuppressWarnings({"rawtypes", "unchecked"})
public class SliderButton extends ConfigButton<Number> {
    private final NumberSetting number;
    private final int scale;
    private final boolean integer;
    private final com.phantom.gui.TypingCursor cursor = new com.phantom.gui.TypingCursor();
    private String buffer = "";
    private boolean typing;

    public SliderButton(CategoryFrame frame, ModuleButton moduleButton, NumberSetting setting, float x, float y) {
        super(frame, moduleButton, setting, x, y);
        this.number = setting;
        this.integer = setting.getType() == NumberSetting.Type.INTEGER || setting.getType() == NumberSetting.Type.LONG;
        // decimals shown / kept = those of the smallest of default, min and max (at least 1, at most 3)
        int decimals = 1;
        for (Object n : new Object[]{setting.getDefaultValue(), setting.getMin(), setting.getMax()}) {
            String s = BigDecimal.valueOf(((Number) n).doubleValue()).stripTrailingZeros().toPlainString();
            int dot = s.indexOf('.');
            if (dot >= 0) decimals = Math.max(decimals, s.length() - dot - 1);
        }
        this.scale = Math.min(3, decimals);
    }

    private String format(Number value) {
        if (integer) return String.valueOf(value.longValue());
        return BigDecimal.valueOf(value.doubleValue()).setScale(scale, RoundingMode.HALF_UP).toPlainString();
    }

    @Override
    public void render(DrawContext context, float ix, float iy, float mouseX, float mouseY, float delta) {
        setHeight(rowHeight());
        x = ix;
        y = iy;
        int hoverAlpha = updateHover(mouseX, mouseY);
        double min = number.getMin().doubleValue();
        double max = number.getMax().doubleValue();
        if (isWithin(mouseX, mouseY) && GuiScreen.MOUSE_LEFT_HOLD && !typing) {
            double fill = (mouseX - ix) / (width * s());
            double value = min + fill * (max - min);
            float lower = (float) Math.ceil(x + s());
            float upper = (float) Math.floor(x + width * s() - s());
            if (mouseX < lower) value = min;
            else if (mouseX >= upper) value = max;
            if (!integer) value = BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP).doubleValue();
            number.setValue(value);
        }
        if (!typing) {
            double fill = max == min ? 0.0 : (number.getValue().doubleValue() - min) / (max - min);
            fill(context, ix, iy, fill * width * s(), height * s(), gui().getColor(100 + hoverAlpha));
        }
        String name = config.getName();
        drawStringScaled(context, typing ? buffer + cursor.get(true) : name, ix + 2.0f * s(), textY(iy), -1);
        if (!typing) {
            String shown = number.shouldDisplayBoundaryLabel() ? number.getBoundaryLabel() : format(number.getValue()) + number.getUnit();
            drawStringScaled(context, " " + shown, ix + 2.0f * s() + textWidth(name) * s(), textY(iy), 0xFFAAAAAA);
        }
    }

    private void commit() {
        try {
            number.setValue(Double.parseDouble(buffer));
        } catch (NumberFormatException ignored) {
            // keep the old value
        }
        typing = false;
    }

    @Override
    public void mouseClicked(double mouseX, double mouseY, int button) {
        if (isWithin(mouseX, mouseY)) {
            if (button == 1) {
                if (typing) {
                    commit();
                } else {
                    typing = true;
                    buffer = format(number.getValue());
                }
            }
            gui().playClick();
        } else {
            typing = false;
        }
    }

    @Override
    public void keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!typing) return;
        switch (keyCode) {
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> commit();
            case GLFW.GLFW_KEY_BACKSPACE -> {
                if (!buffer.isEmpty()) buffer = buffer.substring(0, buffer.length() - 1);
            }
            case GLFW.GLFW_KEY_ESCAPE -> typing = false;
            default -> {
            }
        }
    }

    @Override
    public void charTyped(char character, int modifiers) {
        if (typing && (Character.isDigit(character) || character == '.' || character == '-' && buffer.isEmpty())) buffer += character;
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
