package com.phantom.commands.impl;

import com.phantom.Phantom;
import com.phantom.commands.Command;
import com.phantom.manager.KitManager;

import java.util.Locale;

public class KitCommand extends Command {
    public KitCommand() {
        super("kit", "Saves / loads the inventory kit ChestStealer refills.", "kit <save|load|clear> [name]");
    }

    @Override
    public void execute(String[] args) {
        if (args.length == 0) {
            printUsage();
            return;
        }

        KitManager kits = Phantom.KIT_MANAGER;
        String name = args.length >= 2 ? args[1] : "default";
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "save" -> {
                if (kits.save(name)) success("Kit " + name + " saved and loaded.");
                else error("Could not save kit " + name + ".");
            }
            case "load" -> {
                if (kits.load(name)) success("Kit " + name + " loaded (" + kits.getKitItems().size() + " slots).");
                else error("No kit named " + name + ".");
            }
            case "clear", "unload" -> {
                kits.unload();
                success("Kit unloaded.");
            }
            default -> printUsage();
        }
    }
}
