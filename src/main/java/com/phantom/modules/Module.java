package com.phantom.modules;

import com.phantom.event.impl.render.Render2DEvent;
import com.phantom.event.impl.render.Render3DEvent;
import com.phantom.settings.Bind;
import com.phantom.settings.ModuleBindSetting;
import com.phantom.settings.BooleanSetting;
import com.phantom.settings.ColorSetting;
import com.phantom.settings.EnumSetting;
import com.phantom.settings.KeySetting;
import com.phantom.settings.NumberSetting;
import com.phantom.settings.Setting;
import com.phantom.settings.StringSetting;
import com.phantom.util.traits.Util;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/**
 * Base class of every module. Extend it, add settings in the field initialisers or with
 * {@link #addSettings(Setting...)}, override {@link #onEnable()}, {@link #onDisable()} and {@link #onTick()},
 * then register it in {@link ModuleManager}.
 * <p>
 * While a module is enabled it is registered on {@link Util#EVENT_BUS}, so its {@code @Subscribe} methods run.
 */
public abstract class Module implements Util {

    /** The columns of the ClickGUI. Add / rename categories here. */
    public enum Category {
        COMBAT, MOVEMENT, PLAYER, RENDER, WORLD, MISC, CLIENT;

        public String getDisplayName() {
            String lower = name().toLowerCase();
            return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
        }

        public String getName() { return getDisplayName(); }
    }

    private final String name;
    private final String description;
    private final Category category;
    private final List<Setting<?>> settings = new ArrayList<>();

    private boolean toggled;
    private boolean expanded;
    /** 0 = none, > 0 = GLFW key, < 0 = mouse button (-button - 1). */
    private int bind;

    protected Module(String name, String description, Category category) {
        this.name = name;
        this.description = description;
        this.category = category;
        if (isBindable()) register(new ModuleBindSetting(this));
    }

    /** False for always-on modules that have no toggle key (they handle their own keys). */
    public boolean isBindable() { return true; }

    protected void addSettings(Setting<?>... toAdd) {
        for (Setting<?> setting : toAdd) settings.add(setting);
    }

    public <T extends Setting<?>> T register(T setting) {
        settings.add(setting);
        return setting;
    }

    // setting factories (same names as Pagon's, so ported modules compile unchanged)
    protected Setting<Boolean> bool(String name, boolean value) {
        return register(new BooleanSetting(name, "", value));
    }

    protected <T extends Number> Setting<T> num(String name, T value, T min, T max) {
        return register(new NumberSetting<>(name, "", value, min, max));
    }

    protected Setting<String> str(String name, String value) {
        return register(new StringSetting(name, "", value));
    }

    protected <T extends Enum<?>> Setting<T> mode(String name, T value) {
        return register(new EnumSetting<>(name, "", value));
    }

    protected Setting<Bind> key(String name, Bind value) {
        return register(new KeySetting(name, "", value));
    }

    protected Setting<Color> color(String name, Color value) {
        return register(new ColorSetting(name, "", value));
    }

    protected Setting<Color> color(String name, int r, int g, int b, int a) {
        return color(name, new Color(r, g, b, a));
    }

    // same factories with a description (shown in the GUI when descriptions are on)
    protected Setting<Boolean> bool(String name, String description, boolean value) {
        return register(new BooleanSetting(name, description, value));
    }

    protected <T extends Number> Setting<T> num(String name, String description, T value, T min, T max) {
        return register(new NumberSetting<>(name, description, value, min, max));
    }

    protected <T extends Enum<?>> Setting<T> mode(String name, String description, T value) {
        return register(new EnumSetting<>(name, description, value));
    }

    protected ColorSetting color(String name, String description, Color value) {
        return register(new ColorSetting(name, description, value));
    }

    // lifecycle (override these)
    public void onEnable() {}
    public void onDisable() {}
    public void onToggle() {}
    /** Called once after every module is registered. */
    public void onLoad() {}
    /** Called every client tick while the module is enabled and a world is loaded. */
    public void onTick() {}
    public void onRender2D(Render2DEvent event) {}
    public void onRender3D(Render3DEvent event) {}

    public void toggle() {
        setToggled(!toggled);
    }

    public void setToggled(boolean toggled) {
        if (this.toggled == toggled) return;
        this.toggled = toggled;
        if (toggled) EVENT_BUS.register(this);
        else EVENT_BUS.unregister(this);
        com.phantom.modules.impl.client.NotifierModule.notifyModuleToggle(this, toggled);
        onToggle();
        if (toggled) onEnable();
        else onDisable();
    }

    public void enable() { setToggled(true); }
    public void disable() { setToggled(false); }
    public boolean isEnabled() { return toggled; }
    public boolean isDisabled() { return !toggled; }

    public static boolean nullCheck() {
        return mc.player == null || mc.world == null;
    }

    /** Short status text shown after the module name (target, mode...), or null. */
    public String getDisplayInfo() { return null; }

    /** Text shown after the module name by a future arraylist (damage, mode...). */
    public String getMetaData() {
        String info = getDisplayInfo();
        return info == null ? "" : info;
    }

    public String getName() { return name; }
    public String getDisplayName() { return name; }
    public String getDescription() { return description; }
    public Category getCategory() { return category; }
    public List<Setting<?>> getSettings() { return settings; }
    public boolean isToggled() { return toggled; }
    public boolean isExpanded() { return expanded; }
    public void setExpanded(boolean expanded) { this.expanded = expanded; }
    public int getBind() { return bind; }
    public void setBind(int bind) {
        this.bind = bind;
        if (com.phantom.Phantom.MODULE_MANAGER != null) com.phantom.Phantom.MODULE_MANAGER.saveBinds();
    }

    /** Used when loading the saved binds: sets the key without saving again. */
    public void setBindSilently(int bind) { this.bind = bind; }
}
