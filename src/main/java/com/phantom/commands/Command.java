package com.phantom.commands;

import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/**
 * Base class of a chat command (typed as {@code .name args}). Extend it, implement
 * {@link #execute(String[])}, then register it in {@link CommandManager}.
 */
public abstract class Command {
    protected final MinecraftClient mc = MinecraftClient.getInstance();

    private final String name;
    private final String description;
    private final String usage;
    private final String[] aliases;

    protected Command(String name, String description, String usage, String... aliases) {
        this.name = name;
        this.description = description;
        this.usage = usage;
        this.aliases = aliases;
    }

    /** @param args the words after the command name (quotes already removed). */
    public abstract void execute(String[] args);

    public boolean matches(String input) {
        if (name.equalsIgnoreCase(input)) return true;
        for (String alias : aliases) if (alias.equalsIgnoreCase(input)) return true;
        return false;
    }

    protected void info(String message) {
        CommandManager.print(Text.literal(message).formatted(Formatting.GRAY));
    }

    protected void success(String message) {
        CommandManager.print(Text.literal(message).formatted(Formatting.GREEN));
    }

    protected void error(String message) {
        CommandManager.print(Text.literal(message).formatted(Formatting.RED));
    }

    protected void printUsage() {
        error("Usage: " + CommandManager.PREFIX + usage);
    }

    public String getName() { return name; }
    public String getDescription() { return description; }
    public String getUsage() { return usage; }
}
