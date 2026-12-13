package com.phantom.settings;

/** A foldable header: hide the settings under it with {@code .visibleWhen(category::isOpen)}. */
public class CategorySetting extends Setting<Boolean> {
    public CategorySetting(String tag, String description) {
        super(tag, description, false);
    }

    public boolean isOpen() { return value; }
    public void setOpen(boolean open) { value = open; }
}
