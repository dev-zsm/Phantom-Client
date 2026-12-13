package com.phantom.util;

import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Turns a text setting like "ender_chest, minecraft:spawner" into a set of registry entries
 * (Phantom has no list setting, so block / entity / particle lists are typed as text).
 */
public final class RegistryLists {
    private RegistryLists() {
    }

    public static <T> Set<T> parse(String text, Registry<T> registry) {
        Set<T> out = new HashSet<>();
        for (String part : text.split(",")) {
            Identifier id = Identifier.tryParse(part.trim().toLowerCase(Locale.ROOT));
            if (id != null && registry.containsId(id)) out.add(registry.get(id));
        }
        return out;
    }

    /** Re-parses only when the text changed since the last call. */
    public static final class Cached<T> {
        private final Registry<T> registry;
        private String source;
        private Set<T> values = Set.of();

        public Cached(Registry<T> registry) {
            this.registry = registry;
        }

        public Set<T> get(String text) {
            if (!text.equals(source)) {
                source = text;
                values = parse(text, registry);
            }
            return values;
        }

        /** True when the text changed since the last get (and remembers the new text). */
        public boolean changed(String text) {
            if (text.equals(source)) return false;
            get(text);
            return true;
        }
    }
}
