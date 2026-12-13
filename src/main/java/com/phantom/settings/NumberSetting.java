package com.phantom.settings;

import java.util.function.Predicate;

public class NumberSetting<N extends Number> extends Setting<N> {
    public enum Type { INTEGER, LONG, FLOAT, DOUBLE }

    private final Type type;
    private final N minimum;
    private final N maximum;
    /** Unit shown after the value (Zio "withUnit"), e.g. "m", "ms", "%". */
    private String unit = "";

    public NumberSetting(String tag, String description, N value, N minimum, N maximum) {
        super(tag, description, value);
        this.type = value instanceof Integer ? Type.INTEGER
                : value instanceof Long ? Type.LONG
                : value instanceof Float ? Type.FLOAT
                : Type.DOUBLE;
        this.minimum = minimum;
        this.maximum = maximum;
    }

    /** Zio style. */
    public NumberSetting(String tag, N value, N minimum, N maximum) {
        this(tag, "", value, minimum, maximum);
    }

    /** Zio style, shown while the predicate (given this value) is true. */
    public NumberSetting(String tag, N value, N minimum, N maximum, Predicate<? super N> visibility) {
        this(tag, "", value, minimum, maximum);
        addVisibilityPredicate(visibility);
    }

    @Override
    public N getValue() { return value; }
    public Type getType() { return type; }
    public N getMinimum() { return minimum; }
    public N getMaximum() { return maximum; }
    public N getMin() { return minimum; }
    public N getMax() { return maximum; }
    @Override
    public N getMinimumValue() { return minimum; }
    @Override
    public N getMaximumValue() { return maximum; }

    public int intValue() { return value.intValue(); }
    public float floatValue() { return value.floatValue(); }
    public double doubleValue() { return value.doubleValue(); }

    public NumberSetting<N> withUnit(String unit) {
        this.unit = unit == null ? "" : unit;
        return this;
    }

    public String getUnit() { return unit; }

    /** Clamps to [minimum, maximum] and converts to this setting's type. */
    @Override
    @SuppressWarnings("unchecked")
    public void setValue(N newValue) {
        double clamped = Math.max(minimum.doubleValue(), Math.min(maximum.doubleValue(), newValue.doubleValue()));
        Number converted = switch (type) {
            case INTEGER -> (int) Math.round(clamped);
            case LONG -> Math.round(clamped);
            case FLOAT -> (float) clamped;
            case DOUBLE -> clamped;
        };
        super.setValue((N) converted);
    }

    /** Sets any number, converted to this setting's type (Zio API). */
    @SuppressWarnings("unchecked")
    public void setNumber(Number number) {
        setValue((N) number);
    }

    @Override
    public void parseValue(String text) {
        try {
            setNumber(Double.parseDouble(text.trim()));
        } catch (NumberFormatException ignored) {
        }
    }
}
