package com.phantom.settings;

/** A key picker holding a Pagon-style {@link Bind} (-1 = none, >= 1000 = mouse button). */
public class KeySetting extends Setting<Bind> {
    public KeySetting(String tag, String description, Bind value) {
        super(tag, description, value);
    }
}
