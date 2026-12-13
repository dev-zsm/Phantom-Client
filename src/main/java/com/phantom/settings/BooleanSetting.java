package com.phantom.settings;

import java.util.function.Predicate;

public class BooleanSetting extends Setting<Boolean> {
    public BooleanSetting(String tag, String description, boolean value) {
        super(tag, description, value);
    }

    /** Zio style. */
    public BooleanSetting(String tag, Boolean value) {
        super(tag, "", value);
    }

    /** Zio style, shown while the predicate (given this value) is true. */
    public BooleanSetting(String tag, Boolean value, Predicate<? super Boolean> visibility) {
        super(tag, value, visibility);
    }

    public void toggle() { setValue(!value); }

    @Override
    public BooleanSetting markVisibilityDependency() {
        super.markVisibilityDependency();
        return this;
    }

    @Override
    public BooleanSetting markAsGroup() {
        super.markAsGroup();
        return this;
    }

    @Override
    public void parseValue(String text) {
        if ("toggle".equalsIgnoreCase(text)) setValue(!value);
        else if (text.equals("0") || text.equalsIgnoreCase("false")) setValue(false);
        else if (text.equals("1") || text.equalsIgnoreCase("true")) setValue(true);
    }
}
