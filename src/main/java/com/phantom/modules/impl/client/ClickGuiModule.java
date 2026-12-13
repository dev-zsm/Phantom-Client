package com.phantom.modules.impl.client;

import com.phantom.Phantom;
import com.phantom.gui.GuiScreen;
import com.phantom.modules.Module;
import com.phantom.settings.BooleanSetting;
import com.phantom.settings.ColorSetting;
import com.phantom.settings.NumberSetting;
import com.phantom.util.ClientSounds;
import com.phantom.util.models.EasingAnimation;

import java.awt.Color;

/**
 * Settings of the ClickGUI (Hachimi's ClickGui + Colors modules). Clicking it in the GUI closes the GUI;
 * the GUI itself opens with the Phantom key (Right Shift by default, Options > Controls).
 */
public class ClickGuiModule extends Module {
    private static ClickGuiModule INSTANCE;
    /** The scale the open GUI was built with (Hachimi's CLICK_GUI_SCALE). */
    public static float SCALE = 1.0f;

    private final ColorSetting colorConfig = register(new ColorSetting("Color", "The primary client color", new Color(130, 60, 220)));
    private final NumberSetting<Float> scaleConfig = register(new NumberSetting<>("Scale", "The gui scale", 1.0f, 0.5f, 3.0f));
    private final NumberSetting<Integer> scrollSpeedConfig = register(new NumberSetting<>("ScrollSpeed", "The speed of GUI scrolling", 30, 5, 100));
    private final BooleanSetting soundsConfig = register(new BooleanSetting("Sounds", "Click sounds", true));
    private final BooleanSetting descriptionsConfig = register(new BooleanSetting("Descriptions", "Shows feature descriptions", true));

    private final EasingAnimation openCloseAnimation = new EasingAnimation(false, 400.0f, EasingAnimation.Easing.BACK_OUT);
    private final EasingAnimation transparencyAnimation = new EasingAnimation(false, 300.0f, EasingAnimation.Easing.CUBIC_IN_OUT);

    public ClickGuiModule() {
        super("ClickGui", "Opens the clickgui screen", Category.CLIENT);
        INSTANCE = this;
    }

    public static ClickGuiModule getInstance() {
        return INSTANCE;
    }

    @Override
    public boolean isBindable() {
        return false;
    }

    /** Never "on": toggling opens the GUI, or closes it when it is already open. */
    @Override
    public void toggle() {
        if (mc.currentScreen instanceof GuiScreen) mc.currentScreen.close();
        else openGui();
    }

    public void openGui() {
        openGui(null);
    }

    /** Opens the GUI. With a parent screen (the title screen) it works without a world and returns to that screen. */
    public void openGui(net.minecraft.client.gui.screen.Screen parent) {
        if (parent == null && (mc.player == null || mc.world == null)) return;
        SCALE = scaleConfig.getValue();
        openCloseAnimation.setState(true);
        transparencyAnimation.setState(true);
        openCloseAnimation.reset();
        transparencyAnimation.reset();
        GuiScreen screen = GuiScreen.get(SCALE);
        screen.setParent(parent);
        mc.setScreen(screen);
    }

    public void onGuiClosed() {
        openCloseAnimation.setState(false);
        transparencyAnimation.setState(false);
        Phantom.saveAll();
    }

    // ------------------------------------------------------------------ colors (Hachimi ClickGuiModule / ColorsModule)
    public Color getBaseColor() {
        return colorConfig.getValue();
    }

    public int getColor(int alpha) {
        Color c = getBaseColor();
        int a = (int) Math.max(0, Math.min(255, alpha * openCloseAnimation.getFactor()));
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), a).getRGB();
    }

    public int getColor(float alpha) {
        return getColor((int) (100.0f * alpha));
    }

    public int getColor(int alpha, float multiplier) {
        return getColor((int) (alpha * multiplier));
    }

    public int fixTransparency(int color) {
        float alpha = getAlpha();
        if (alpha >= 1.0f) return color;
        float colorAlpha = color >>> 24 & 0xFF;
        alpha = Math.max(0.0f, Math.min(1.0f, alpha));
        int colorAlphaInt = Math.max(10, (int) (colorAlpha * alpha));
        return colorAlphaInt << 24 | color & 0xFFFFFF;
    }

    public float getAlpha() {
        return (float) transparencyAnimation.getFactor();
    }

    public float getScaleFactor() {
        return (float) openCloseAnimation.getFactor();
    }

    public int getScrollSpeed() {
        return scrollSpeedConfig.getValue();
    }

    public boolean getDescriptions() {
        return descriptionsConfig.getValue();
    }

    public void playClick() {
        if (soundsConfig.getValue()) ClientSounds.play(ClientSounds.Sound.CLICK, 0.5f);
    }
}
