package com.phantom.settings;

import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** A set of entries picked from a list (Zio SetSetting): blocks, entities, items... */
public abstract class SetSetting<E> extends Setting<Set<E>> {
    private E lastChangedEntry;

    @SafeVarargs
    protected SetSetting(String name, E... defaultEntries) {
        super(name, "", new ObjectOpenHashSet<>(List.of(defaultEntries)));
        value = new ObjectOpenHashSet<>(List.of(defaultEntries));
    }

    @SafeVarargs
    protected SetSetting(String name, Predicate<? super Set<E>> visibility, E... defaultEntries) {
        this(name, defaultEntries);
        addVisibilityPredicate(visibility);
    }

    @Override
    public void reset() {
        value.clear();
        value.addAll(getDefaultValue());
        runChangeCallback();
    }

    public abstract E parseEntry(String text);

    public abstract Collection<E> getAvailableEntries();

    public abstract String formatEntry(E entry);

    public Set<String> getFormattedValues() {
        Set<String> out = new ObjectOpenHashSet<>();
        for (E entry : value) out.add(formatEntry(entry));
        return out;
    }

    public Collection<String> getFormattedAvailableEntries() {
        Set<String> out = new HashSet<>();
        for (E entry : getAvailableEntries()) out.add(formatEntry(entry));
        return out;
    }

    public boolean containsEntry(Object entry) {
        return entry != null && value.contains(entry);
    }

    public boolean containsParsedEntry(String text) {
        return text != null && containsEntry(parseEntry(text));
    }

    public void addEntry(E entry) {
        if (entry == null) return;
        value.add(entry);
        lastChangedEntry = entry;
        runChangeCallback();
    }

    public void removeEntry(E entry) {
        if (entry == null) return;
        value.remove(entry);
        lastChangedEntry = entry;
        runChangeCallback();
    }

    public void addParsedEntry(String text) {
        if (text != null) addEntry(parseEntry(text));
    }

    public void removeParsedEntry(String text) {
        if (text != null) removeEntry(parseEntry(text));
    }

    /** Adds the entry, or removes it if it is already in. */
    public void toggleEntry(E entry) {
        if (containsEntry(entry)) removeEntry(entry);
        else addEntry(entry);
    }

    @Override
    public void parseValue(String text) {
        E entry = parseEntry(text);
        if (entry != null) toggleEntry(entry);
    }

    public E getLastChangedEntry() {
        return lastChangedEntry;
    }
}
