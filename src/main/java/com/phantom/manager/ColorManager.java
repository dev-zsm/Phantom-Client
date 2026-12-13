package com.phantom.manager;

import com.phantom.gui.GuiRenderer;
import com.phantom.modules.impl.client.ClickGuiModule;
import com.phantom.settings.Setting;
import com.phantom.util.ColorUtil;

import java.awt.Color;

/** Colors for the ported modules: a color setting left on its default follows the GUI accent. */
public class ColorManager {
    public Color get(String name) {
        return accent();
    }

    public Color getAccentOrCustom(Setting<Color> setting, Color... previousDefaults) {
        Color value = setting.getValue();
        if (sameRgb(value, setting.getDefaultValue())) return withAlpha(accent(), value.getAlpha());
        if (previousDefaults != null) {
            for (Color previous : previousDefaults) {
                if (previous != null && sameRgb(value, previous)) return withAlpha(accent(), value.getAlpha());
            }
        }
        return value;
    }

    public int getAsInt(String name) {
        return ColorUtil.toRGBA(get(name));
    }

    /** The ClickGui color (Hachimi's global client color). */
    private static Color accent() {
        ClickGuiModule gui = ClickGuiModule.getInstance();
        return gui != null ? gui.getBaseColor() : new Color(GuiRenderer.ACCENT, true);
    }

    private static boolean sameRgb(Color first, Color second) {
        return first != null && second != null
                && first.getRed() == second.getRed()
                && first.getGreen() == second.getGreen()
                && first.getBlue() == second.getBlue();
    }

    private static Color withAlpha(Color color, int alpha) {
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), alpha);
    }
}
