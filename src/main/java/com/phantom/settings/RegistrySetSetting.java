package com.phantom.settings;

import net.minecraft.registry.Registry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.Identifier;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Entries of a Minecraft registry (blocks, entity types, items...) picked in the GUI list editor. */
public class RegistrySetSetting<E> extends SetSetting<E> {
    private final Registry<E> registry;

    @SafeVarargs
    public RegistrySetSetting(String name, Registry<E> registry, E... defaultEntries) {
        super(name, defaultEntries);
        this.registry = registry;
    }

    @SafeVarargs
    public RegistrySetSetting(String name, Registry<E> registry, Predicate<? super Set<E>> visibility, E... defaultEntries) {
        super(name, visibility, defaultEntries);
        this.registry = registry;
    }

    @Override
    public E parseEntry(String text) {
        Identifier id = Identifier.tryParse(text);
        if (id == null) return null;
        Optional<RegistryEntry.Reference<E>> entry = registry.getEntry(id);
        return entry.map(RegistryEntry.Reference::value).orElse(null);
    }

    @Override
    public Collection<E> getAvailableEntries() {
        return registry.stream().toList();
    }

    @Override
    public String formatEntry(E entry) {
        Identifier id = registry.getId(entry);
        return id == null ? null : id.toShortTranslationKey();
    }

    /** Full id ("minecraft:stone"), used by the config. */
    public String idOf(E entry) {
        Identifier id = registry.getId(entry);
        return id == null ? null : id.toString();
    }

    public void modifyEntries(Consumer<Set<E>> editor) {
        editor.accept(getValue());
        runChangeCallback();
    }

    public Registry<E> getRegistry() {
        return registry;
    }
}
