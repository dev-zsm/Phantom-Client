package com.phantom.settings;

import java.util.List;

/** A setting whose value is picked from a list (drawn by the GUI dropdown). */
public interface ChoiceSetting {
    List<Object> getChoices();

    String format(Object choice);

    void choose(Object choice);
}
