package com.phantom.settings;

import java.util.Arrays;
import java.util.List;

public class ModeSetting extends Setting<String> {
    private final List<String> modes;

    public ModeSetting(String tag, String description, String value, String... modes) {
        super(tag, description, value);
        this.modes = Arrays.asList(modes);
    }

    public List<String> getModes() { return modes; }
    @Override
    public void setValue(String value) { if (modes.contains(value)) this.value = value; }
    public boolean is(String mode) { return value.equalsIgnoreCase(mode); }
}
