package com.phantom.settings;

/** A key (or mouse button) picker. 0 = none, > 0 = GLFW key, < 0 = mouse button (-button - 1). */
public class BindSetting extends Setting<Integer> {
    public BindSetting(String tag, String description, int value) {
        super(tag, description, value);
    }
}
