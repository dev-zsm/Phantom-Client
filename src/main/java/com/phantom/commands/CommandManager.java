package com.phantom.commands;

import com.phantom.commands.impl.FriendsCommand;
import com.phantom.commands.impl.BindCommand;
import com.phantom.commands.impl.HelpCommand;
import com.phantom.commands.impl.KitCommand;
import com.phantom.commands.impl.WaypointCommand;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.List;

/** Catches chat messages starting with {@link #PREFIX} so they never reach the server, and runs the command. */
public class CommandManager {
    public static final String PREFIX = ".";

    private final List<Command> commands = new ArrayList<>();

    public CommandManager() {
        // ------------------------------------------------------------------
        // Register your commands here.
        // ------------------------------------------------------------------
        register(new HelpCommand());
        register(new FriendsCommand());
        register(new BindCommand());
        register(new WaypointCommand());
        register(new KitCommand());

        ClientSendMessageEvents.ALLOW_CHAT.register(message -> {
            if (!message.startsWith(PREFIX)) return true;
            run(message.substring(PREFIX.length()));
            return false;
        });
    }

    public void register(Command command) {
        commands.add(command);
    }

    public List<Command> getCommands() {
        return commands;
    }

    public void run(String input) {
        List<String> words = tokenize(input);
        if (words.isEmpty()) return;

        String name = words.remove(0);
        for (Command command : commands) {
            if (command.matches(name)) {
                try {
                    command.execute(words.toArray(new String[0]));
                } catch (Exception e) {
                    print(Text.literal("Error: " + e.getMessage()).formatted(Formatting.RED));
                }
                return;
            }
        }
        print(Text.literal("Unknown command. Type " + PREFIX + "help").formatted(Formatting.RED));
    }

    /** Splits on spaces, keeping "quoted words", 'quoted words' and « quoted words » together. */
    static List<String> tokenize(String input) {
        List<String> words = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        char closingQuote = 0;
        boolean quotedWord = false;

        for (char c : input.toCharArray()) {
            if (closingQuote != 0) {
                if (c == closingQuote) closingQuote = 0;
                else current.append(c);
            } else if (c == '"' || c == '\'') {
                closingQuote = c;
                quotedWord = true;
            } else if (c == '«') { // «
                closingQuote = '»'; // »
                quotedWord = true;
            } else if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                if (current.length() > 0 || quotedWord) words.add(current.toString());
                current.setLength(0);
                quotedWord = false;
            } else {
                current.append(c);
            }
        }
        if (current.length() > 0 || quotedWord) words.add(current.toString());

        // « name » usually has (non-breaking) spaces inside the quotes
        words.replaceAll(word -> word.replace(' ', ' ').replace(' ', ' ').trim());
        return words;
    }

    public static void print(Text message) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.inGameHud == null) return;
        MutableText prefix = Text.literal("[Phantom] ").formatted(Formatting.LIGHT_PURPLE);
        mc.inGameHud.getChatHud().addMessage(prefix.append(message));
    }
}
