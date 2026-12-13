package com.phantom.settings;

import com.google.gson.JsonElement;

/** Something saved as JSON by the Zio code (block color presets...). */
public interface JsonConfigurable {
    void fromJson(JsonElement json);

    JsonElement toJson();

    default String getConfigName() {
        return "";
    }
}
