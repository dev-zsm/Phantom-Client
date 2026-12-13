package com.phantom.modules.impl.render;

/** How a model / box is drawn (Hachimi ShapeMode). */
public enum ShapeMode {
    Both, Sides, Lines, None;

    public boolean sides() {
        return this == Both || this == Sides;
    }

    public boolean lines() {
        return this == Both || this == Lines;
    }
}
