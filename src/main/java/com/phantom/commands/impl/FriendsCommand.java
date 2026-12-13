package com.phantom.commands.impl;

import com.phantom.Phantom;
import com.phantom.commands.Command;
import com.phantom.friends.FriendManager;

import java.util.List;

public class FriendsCommand extends Command {
    private static final String FRIEND_MESSAGE = "I just added you on Phantom Client !";

    public FriendsCommand() {
        super("friends", "Manages your friends.", "friends <add|remove|list|clear> [name]", "friend", "f");
    }

    @Override
    public void execute(String[] args) {
        if (args.length == 0) {
            printUsage();
            return;
        }

        FriendManager friends = Phantom.FRIEND_MANAGER;
        switch (args[0].toLowerCase()) {
            case "add" -> {
                if (args.length < 2 || args[1].isEmpty()) {
                    error("Usage: .friends add \"name\"");
                    return;
                }
                if (friends.add(args[1])) {
                    success(args[1] + " added to your friends.");
                    // let the new friend know by private message
                    if (mc.getNetworkHandler() != null && !args[1].contains(" ")) {
                        mc.getNetworkHandler().sendChatCommand("msg " + args[1] + " " + FRIEND_MESSAGE);
                    }
                } else {
                    error(args[1] + " is already your friend.");
                }
            }
            case "remove", "del", "delete" -> {
                if (args.length < 2 || args[1].isEmpty()) {
                    error("Usage: .friends remove \"name\"");
                    return;
                }
                if (friends.remove(args[1])) success(args[1] + " removed from your friends.");
                else error(args[1] + " is not your friend.");
            }
            case "list" -> {
                List<String> names = friends.getFriends();
                if (names.isEmpty()) info("You have no friends yet.");
                else info("Friends (" + names.size() + "): " + String.join(", ", names));
            }
            case "clear" -> {
                friends.clear();
                success("Friend list cleared.");
            }
            default -> printUsage();
        }
    }
}
