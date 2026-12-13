package com.phantom.settings;

import com.phantom.modules.impl.client.ClickGuiModule;

import java.awt.Color;
import java.util.function.Predicate;

public class ColorSetting extends Setting<Color> {
    private boolean rainbow;
    /** Follows the client color (ClickGui color), keeping its own alpha. */
    private boolean synced;

    public ColorSetting(String tag, String description, Color color) {
        super(tag, description, color);
    }

    public ColorSetting(String tag, Color color) {
        this(tag, "", color);
    }

    public ColorSetting(String tag, Color color, Predicate<? super Color> visibility) {
        this(tag, "", color);
        addVisibilityPredicate(visibility);
    }

    /** The color to use: the picked one, the client color when synced, or a moving rainbow (alpha is kept). */
    @Override
    public Color getValue() {
        return getColor();
    }

    public Color getColor() {
        if (synced) {
            ClickGuiModule gui = ClickGuiModule.getInstance();
            if (gui != null) {
                Color client = gui.getBaseColor();
                return new Color(client.getRed(), client.getGreen(), client.getBlue(), value.getAlpha());
            }
        }
        if (!rainbow) return value;
        float hue = (System.currentTimeMillis() % 4000L) / 4000.0f;
        float[] hsb = Color.RGBtoHSB(value.getRed(), value.getGreen(), value.getBlue(), null);
        Color rgb = Color.getHSBColor(hue, hsb[1] > 0.05f ? hsb[1] : 0.85f, hsb[2] > 0.05f ? hsb[2] : 1.0f);
        return new Color(rgb.getRed(), rgb.getGreen(), rgb.getBlue(), value.getAlpha());
    }

    /** The picked color, ignoring rainbow / sync (this is what the sliders edit). */
    public Color getBaseColor() { return value; }

    public void setColor(Color color) {
        synced = false; // a color picked by hand stops following the client color
        super.setValue(opaqueColor ? new Color(color.getRGB(), false) : color);
    }

    @Override
    public void setValue(Color color) {
        setColor(color);
    }

    public boolean isRainbow() { return rainbow; }
    public void setRainbow(boolean rainbow) { this.rainbow = rainbow; }
    public boolean isSynced() { return synced; }
    public void setSynced(boolean synced) { this.synced = synced; }

    /** Starts synced to the client color (the user can still pick a color in the GUI). */
    public ColorSetting synced() {
        this.synced = true;
        return this;
    }

    @Override
    public void parseValue(String text) {
        try {
            String hex = text.startsWith("#") ? text.substring(1) : text;
            long argb = Long.parseLong(hex, 16);
            setColor(new Color((int) argb, hex.length() > 6));
        } catch (NumberFormatException ignored) {
        }
    }
}
