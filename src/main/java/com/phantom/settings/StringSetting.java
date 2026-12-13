package com.phantom.settings;

import java.util.function.Predicate;

public class StringSetting extends Setting<String> {
    public StringSetting(String tag, String description, String value) {
        super(tag, description, value);
    }

    /** Zio style. */
    public StringSetting(String tag, String value) {
        this(tag, "", value);
    }

    /** Zio style, shown while the predicate (given this value) is true. */
    public StringSetting(String tag, String value, Predicate<? super String> visibility) {
        this(tag, "", value);
        addVisibilityPredicate(visibility);
    }

    @Override
    public void parseValue(String text) {
        setValue(text);
    }
}
