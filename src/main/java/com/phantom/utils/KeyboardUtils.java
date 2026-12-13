package com.phantom.utils;

import org.lwjgl.glfw.GLFW;

import java.util.Locale;

public final class KeyboardUtils {
    private KeyboardUtils() {}

    /** Readable name of a bind value: key (> 0) or mouse button (< 0 : -button - 1). */
    public static String getKeyName(int key) {
        if (key == 0) return "None";
        if (key < 0) return "Mouse " + (-key);

        switch (key) {
            case GLFW.GLFW_KEY_SPACE: return "Space";
            case GLFW.GLFW_KEY_ENTER: return "Enter";
            case GLFW.GLFW_KEY_TAB: return "Tab";
            case GLFW.GLFW_KEY_LEFT_SHIFT: return "LShift";
            case GLFW.GLFW_KEY_RIGHT_SHIFT: return "RShift";
            case GLFW.GLFW_KEY_LEFT_CONTROL: return "LCtrl";
            case GLFW.GLFW_KEY_RIGHT_CONTROL: return "RCtrl";
            case GLFW.GLFW_KEY_LEFT_ALT: return "LAlt";
            case GLFW.GLFW_KEY_RIGHT_ALT: return "RAlt";
            case GLFW.GLFW_KEY_UP: return "Up";
            case GLFW.GLFW_KEY_DOWN: return "Down";
            case GLFW.GLFW_KEY_LEFT: return "Left";
            case GLFW.GLFW_KEY_RIGHT: return "Right";
            case GLFW.GLFW_KEY_INSERT: return "Insert";
            case GLFW.GLFW_KEY_HOME: return "Home";
            case GLFW.GLFW_KEY_END: return "End";
            case GLFW.GLFW_KEY_PAGE_UP: return "PageUp";
            case GLFW.GLFW_KEY_PAGE_DOWN: return "PageDown";
            default: break;
        }

        if (key >= GLFW.GLFW_KEY_F1 && key <= GLFW.GLFW_KEY_F25) return "F" + (key - GLFW.GLFW_KEY_F1 + 1);

        String name = GLFW.glfwGetKeyName(key, 0);
        return name != null ? name.toUpperCase(Locale.ROOT) : "Key " + key;
    }

    /**
     * Reads a key typed by the user: a letter, a digit, F1-F25, a name (RSHIFT, SPACE, TAB, INSERT...) or
     * MOUSE1..MOUSE8 (MOUSE3 = middle click). Returns 0 for "none" / "unbind" and Integer.MIN_VALUE when unknown.
     */
    public static int parseKey(String input) {
        if (input == null) return Integer.MIN_VALUE;
        String k = input.trim().toUpperCase(Locale.ROOT);
        if (k.isEmpty()) return Integer.MIN_VALUE;

        switch (k) {
            case "NONE": case "UNBIND": case "CLEAR": case "NULL": return 0;
            case "SPACE": return GLFW.GLFW_KEY_SPACE;
            case "ENTER": return GLFW.GLFW_KEY_ENTER;
            case "TAB": return GLFW.GLFW_KEY_TAB;
            case "LSHIFT": return GLFW.GLFW_KEY_LEFT_SHIFT;
            case "RSHIFT": return GLFW.GLFW_KEY_RIGHT_SHIFT;
            case "LCTRL": case "LCONTROL": return GLFW.GLFW_KEY_LEFT_CONTROL;
            case "RCTRL": case "RCONTROL": return GLFW.GLFW_KEY_RIGHT_CONTROL;
            case "LALT": return GLFW.GLFW_KEY_LEFT_ALT;
            case "RALT": return GLFW.GLFW_KEY_RIGHT_ALT;
            case "UP": return GLFW.GLFW_KEY_UP;
            case "DOWN": return GLFW.GLFW_KEY_DOWN;
            case "LEFT": return GLFW.GLFW_KEY_LEFT;
            case "RIGHT": return GLFW.GLFW_KEY_RIGHT;
            case "INSERT": return GLFW.GLFW_KEY_INSERT;
            case "HOME": return GLFW.GLFW_KEY_HOME;
            case "END": return GLFW.GLFW_KEY_END;
            case "PAGEUP": return GLFW.GLFW_KEY_PAGE_UP;
            case "PAGEDOWN": return GLFW.GLFW_KEY_PAGE_DOWN;
            default: break;
        }

        // mouse buttons: MOUSE1 = left ... stored as -button - 1 (MOUSE1 = -1)
        if (k.startsWith("MOUSE") && k.length() > 5) {
            try {
                int n = Integer.parseInt(k.substring(5));
                if (n >= 1 && n <= 8) return -n;
            } catch (NumberFormatException ignored) {
                return Integer.MIN_VALUE;
            }
        }

        // F1 - F25
        if (k.length() >= 2 && k.charAt(0) == 'F') {
            try {
                int n = Integer.parseInt(k.substring(1));
                if (n >= 1 && n <= 25) return GLFW.GLFW_KEY_F1 + n - 1;
            } catch (NumberFormatException ignored) {
                // not an F key
            }
        }

        // one letter or digit: the GLFW codes are the upper case ASCII codes
        if (k.length() == 1) {
            char c = k.charAt(0);
            if ((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) return c;
        }

        return Integer.MIN_VALUE;
    }
}
