package com.phantom.commands.impl;

import com.phantom.Phantom;
import com.phantom.commands.Command;
import com.phantom.commands.CommandManager;

public class HelpCommand extends Command {
    public HelpCommand() {
        super("help", "Lists the commands.", "help", "commands");
    }

    @Override
    public void execute(String[] args) {
        for (Command command : Phantom.COMMAND_MANAGER.getCommands()) {
            info(CommandManager.PREFIX + command.getUsage() + " - " + command.getDescription());
        }
    }
}
