package com.phantom.gui;

/** The blinking "_" Hachimi shows after text being typed. */
public final class TypingCursor {
    private long last = System.currentTimeMillis();
    private boolean shown;

    public String get(boolean typing) {
        long now = System.currentTimeMillis();
        if (now - last >= 250L) {
            shown = !shown;
            last = now;
        }
        return typing && shown ? "_" : "";
    }
}
