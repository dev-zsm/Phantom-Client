package com.phantom.settings;

import java.util.Objects;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Base of every setting shown in the ClickGUI under a module.
 * <p>
 * Also carries the Zio/Mio setting API (groups, "expanded" dependencies, value predicates, change callbacks) used by
 * the visuals ported from Zio, so those modules create plain Phantom settings the GUI and the config already handle.
 */
public abstract class Setting<T> implements ValueProvider<T> {
    private final String tag;
    private final String description;
    private T defaultValue;
    protected T value;
    private Supplier<Boolean> visibility = () -> true;
    private String page;
    private CategorySetting pageHeader;

    // ---- Zio API
    /** Group header / dependency opened in the GUI (right click on a dependency checkbox, click on a group). */
    public boolean expanded;
    /** Other settings only show while this one is expanded. */
    public boolean visibilityDependency;
    /** A pure header: drawn as a foldable title, not saved. */
    public boolean groupOnly;
    public boolean opaqueColor;
    private Predicate<? super T> valuePredicate;
    private Runnable changeCallback;
    private String configName;
    private boolean excludedFromConfig;
    private String boundaryLabel = "";
    private SettingLabelCondition boundaryLabelCondition;

    protected Setting(String tag, String description, T value) {
        this.tag = tag;
        this.description = description;
        this.defaultValue = value;
        this.value = value;
    }

    /** Zio style: name + value. */
    protected Setting(String tag, T value, Predicate<? super T> visibility) {
        this(tag, "", value);
        this.valuePredicate = visibility;
    }

    @Override
    public T getValue() { return value; }

    public void setValue(T value) {
        T old = this.value;
        this.value = value;
        if (!Objects.equals(old, value)) runChangeCallback();
    }

    /** Same as {@link #setValue}: kept for modules ported from Pagon. */
    public void setValueNoEvent(T value) { setValue(value); }
    public T getDefaultValue() { return defaultValue; }
    public void setDefaultValue(T defaultValue) { this.defaultValue = defaultValue; }
    /** Moves an enum setting to its next value (no-op for other settings). */
    public void increaseEnum() { if (this instanceof EnumSetting<?> enumSetting) enumSetting.cycle(1); }
    public void reset() { setValue(defaultValue); }

    /** Shows the setting only while the condition is true, e.g. {@code .visibleWhen(() -> mode.is("Custom"))}. */
    @SuppressWarnings("unchecked")
    public <S extends Setting<?>> S visibleWhen(Supplier<Boolean> condition) {
        this.visibility = condition;
        return (S) this;
    }

    /** Pagon-style visibility: the predicate gets this setting's value. */
    public Setting<T> setVisibility(Predicate<T> condition) {
        this.visibility = () -> condition.test(getValue());
        return this;
    }

    /** Groups the setting under a foldable header with this name (headers are built by ModuleManager.register). */
    public Setting<T> setPage(String page) {
        this.page = page;
        return this;
    }

    public String getPage() { return page; }
    public void setPageHeader(CategorySetting header) { this.pageHeader = header; }

    public boolean isVisible() {
        if (pageHeader != null && !pageHeader.isOpen()) return false;
        if (!visibility.get()) return false;
        return valuePredicate == null || valuePredicate.test(getValue());
    }

    public String getTag() { return tag; }
    public String getName() { return tag; }
    public String getDescription() { return description; }

    // ------------------------------------------------------------------ Zio API
    public Setting<T> markVisibilityDependency() {
        this.visibilityDependency = true;
        return this;
    }

    public Setting<T> markAsGroup() {
        this.groupOnly = true;
        markVisibilityDependency();
        return this;
    }

    public boolean isGroupOnly() { return groupOnly; }

    /** True while the settings depending on this one are shown. */
    public boolean isExpanded() { return expanded && visibilityDependency; }

    public void setExpanded(boolean expanded) { this.expanded = expanded; }

    @SafeVarargs
    public final Setting<T> dependsOn(Setting<?>... dependencies) {
        addVisibilityPredicate(ignored -> {
            for (Setting<?> dependency : dependencies) {
                if (dependency.groupOnly || dependency.visibilityDependency) {
                    if (!dependency.isExpanded() || !dependency.isVisible()) return false;
                } else if (!Boolean.TRUE.equals(dependency.getValue())) {
                    return false;
                }
            }
            return true;
        });
        return this;
    }

    public void addVisibilityPredicate(Predicate<? super T> predicate) {
        if (valuePredicate == null) {
            valuePredicate = predicate;
        } else {
            Predicate<? super T> previous = valuePredicate;
            valuePredicate = v -> previous.test(v) && predicate.test(v);
        }
    }

    public void setChangeCallback(Runnable callback) { this.changeCallback = callback; }

    public void runChangeCallback() {
        if (changeCallback == null) return;
        try {
            changeCallback.run();
        } catch (Throwable ignored) {
        }
    }

    public Setting<T> forceOpaqueColor() {
        this.opaqueColor = true;
        return this;
    }

    public final Setting<T> setBoundaryLabel(String label, SettingLabelCondition condition) {
        this.boundaryLabel = label;
        this.boundaryLabelCondition = condition;
        return this;
    }

    /** Text shown instead of the number at the min / max (e.g. "Off", "Infinite"). */
    public boolean shouldDisplayBoundaryLabel() {
        return !boundaryLabel.isEmpty() && boundaryLabelCondition != null && boundaryLabelCondition.matches(this);
    }

    public String getBoundaryLabel() { return boundaryLabel; }

    public boolean isAtMinimum() { return getMinimumValue() != null && getMinimumValue().equals(getValue()); }
    public boolean isAtMaximum() { return getMaximumValue() != null && getMaximumValue().equals(getValue()); }

    public T getMinimumValue() { return null; }
    public T getMaximumValue() { return null; }

    public String getConfigName() { return configName == null ? tag : configName; }
    public void setConfigName(String configName) { this.configName = configName; }
    public boolean isExcludedFromConfig() { return excludedFromConfig || groupOnly; }
    public void setExcludedFromConfig(boolean excluded) { this.excludedFromConfig = excluded; }

    /** Parses a value typed as text (commands); overridden by the typed settings. */
    public void parseValue(String text) {}

    public boolean hasNumericValue() { return value instanceof Number; }
    public boolean hasEnumValue() { return value instanceof Enum; }
}
