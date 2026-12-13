package com.phantom.features;

import com.phantom.util.traits.Util;

/** Base of the managers ported from Pagon: gives them {@code mc}, {@code EVENT_BUS} and {@link #nullCheck()}. */
public class Feature implements Util {
    public static boolean nullCheck() {
        return mc.player == null || mc.world == null;
    }
}
