package com.phantom.settings;

import java.util.function.Predicate;

/** A mode picker backed by an enum: left click = next value, right click = previous. */
public class EnumSetting<E extends Enum<?>> extends Setting<E> {
    private final E[] constants;

    @SuppressWarnings("unchecked")
    public EnumSetting(String tag, String description, E value) {
        super(tag, description, value);
        this.constants = (E[]) value.getDeclaringClass().getEnumConstants();
    }

    /** Zio style. */
    public EnumSetting(String tag, E value) {
        this(tag, "", value);
    }

    /** Zio style, shown while the predicate (given this value) is true. */
    public EnumSetting(String tag, E value, Predicate<? super E> visibility) {
        this(tag, "", value);
        addVisibilityPredicate(visibility);
    }

    public void cycle(int direction) {
        int index = (value.ordinal() + direction + constants.length) % constants.length;
        setValue(constants[index]);
    }

    public E[] getConstants() { return constants; }

    /** Display name: the Zio name (NamedEntry) when there is one, else the enum's toString. */
    public String getDisplayName() {
        return value instanceof NamedEntry named ? named.getName() : value.toString();
    }

    @Override
    public void parseValue(String text) {
        for (E constant : constants) {
            String name = constant instanceof NamedEntry named ? named.getName() : constant.name();
            if (name.equalsIgnoreCase(text) || constant.name().equalsIgnoreCase(text)) {
                setValue(constant);
                return;
            }
        }
    }
}
