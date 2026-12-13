package com.phantom.gui.setting;

import com.phantom.gui.CategoryFrame;
import com.phantom.gui.ModuleButton;
import com.phantom.settings.ChoiceSetting;
import com.phantom.settings.EnumSetting;
import com.phantom.settings.NamedEntry;
import com.phantom.settings.ModeSetting;
import com.phantom.settings.Setting;
import net.minecraft.client.gui.DrawContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Enum / mode row (Hachimi DropdownButton): left click = next value, right click = open the list,
 * left click in the list = pick.
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public class DropdownButton extends ConfigButton<Object> {
    private final List<Object> values = new ArrayList<>();
    private boolean open;

    public DropdownButton(CategoryFrame frame, ModuleButton moduleButton, Setting setting, float x, float y) {
        super(frame, moduleButton, setting, x, y);
        if (setting instanceof EnumSetting<?> enumSetting) {
            for (Object constant : ((Enum<?>) enumSetting.getValue()).getDeclaringClass().getEnumConstants()) values.add(constant);
        } else if (setting instanceof ChoiceSetting choice) {
            values.addAll(choice.getChoices());
        } else if (setting instanceof ModeSetting mode) {
            values.addAll(mode.getModes());
        }
    }

    /** Hachimi's EnumFormatter: SILENT_ALT -> SilentAlt, keeps custom toString names. */
    public static String format(Object value) {
        if (value == null) return "";
        if (value instanceof NamedEntry named) return named.getName();
        if (!(value instanceof Enum<?> e)) return value.toString();
        if (!e.toString().equals(e.name())) return e.toString();
        StringBuilder out = new StringBuilder();
        for (String part : e.name().split("_")) {
            if (part.isEmpty()) continue;
            out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1).toLowerCase());
        }
        return out.toString();
    }

    /** Text of a value: the setting's own names for choice lists (sounds), else {@link #format}. */
    private String label(Object value) {
        return config instanceof ChoiceSetting choice ? choice.format(value) : format(value);
    }

    private int index() {
        int i = values.indexOf(config.getValue());
        return Math.max(0, i);
    }

    @Override
    public void render(DrawContext context, float ix, float iy, float mouseX, float mouseY, float delta) {
        float base = rowHeight();
        setHeight(open ? base + values.size() * base : base);
        x = ix;
        y = iy;
        boolean over = isMouseOver(mouseX, mouseY, ix, iy, width * s(), base * s());
        if (over != hoverAnimation.getState()) hoverAnimation.setState(over);
        int hoverAlpha = (int) (80.0 * Math.max(0.0, Math.min(1.0, hoverAnimation.getFactor())));

        fill(context, ix, iy, width * s(), base * s(), gui().getColor(100 + hoverAlpha));
        String name = config.getName();
        String value = label(config.getValue());
        drawStringScaled(context, name, ix + 2.0f * s(), textY(iy), -1);
        drawStringScaled(context, " " + value, ix + 2.0f * s() + textWidth(name) * s(), textY(iy), gui().getColor(255));
        drawStringScaled(context, open ? " ▲" : " ▼", ix + 2.0f * s() + textWidth(name + " " + value) * s(), textY(iy), 0xFFAAAAAA);
        if (!open) return;
        int selected = index();
        for (int i = 0; i < values.size(); ++i) {
            float rowY = iy + base * s() + i * base * s();
            boolean rowOver = isMouseOver(mouseX, mouseY, ix, rowY, width * s(), base * s());
            int bg = i == selected ? gui().getColor(160) : rowOver ? gui().getColor(120) : gui().getColor(70);
            fill(context, ix, rowY, width * s(), base * s(), bg);
            drawStringScaled(context, " " + label(values.get(i)), ix + 2.0f * s(), rowY + 3.0f * s(), i == selected ? -1 : 0xFFCCCCCC);
        }
    }

    @Override
    public void mouseClicked(double mouseX, double mouseY, int button) {
        float base = rowHeight();
        boolean overHeader = isMouseOver(mouseX, mouseY, x, y, width * s(), base * s());
        boolean overList = open && isMouseOver(mouseX, mouseY, x, y + base * s(), width * s(), values.size() * base * s());
        if (!overHeader && !overList) {
            open = false;
            return;
        }
        if (values.isEmpty()) return;
        if (button == 1) {
            if (overHeader) {
                if (!open && config instanceof ChoiceSetting choice) {
                    values.clear();
                    values.addAll(choice.getChoices());
                }
                open = !open;
                gui().playClick();
            }
            return;
        }
        if (button != 0) return;
        if (open) {
            for (int i = 0; i < values.size(); ++i) {
                float rowY = y + base * s() + i * base * s();
                if (isMouseOver(mouseX, mouseY, x, rowY, width * s(), base * s())) {
                    config.setValue(values.get(i));
                    open = false;
                    gui().playClick();
                    return;
                }
            }
            open = false;
            gui().playClick();
        } else {
            config.setValue(values.get((index() + 1) % values.size()));
            gui().playClick();
        }
    }

    @Override
    public void endTyping() {
        open = false;
    }
}
