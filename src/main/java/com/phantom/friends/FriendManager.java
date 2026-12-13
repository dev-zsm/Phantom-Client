package com.phantom.friends;

import com.phantom.util.FileUtil;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.entity.player.PlayerEntity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Friend list, saved to config/phantom/friends.txt (one name per line). Names are case-insensitive. */
public class FriendManager {
    private final Path file = FabricLoader.getInstance().getConfigDir().resolve("phantom").resolve("friends.txt");
    private final List<String> friends = new ArrayList<>();

    public FriendManager() {
        load();
    }

    /** @return false if the name was already a friend. */
    public boolean add(String name) {
        if (isFriend(name)) return false;
        friends.add(name);
        save();
        return true;
    }

    /** @return false if the name was not a friend. */
    public boolean remove(String name) {
        boolean removed = friends.removeIf(friend -> friend.equalsIgnoreCase(name));
        if (removed) save();
        return removed;
    }

    public void clear() {
        friends.clear();
        save();
    }

    public boolean isFriend(String name) {
        for (String friend : friends) if (friend.equalsIgnoreCase(name)) return true;
        return false;
    }

    /** Use this in your modules, e.g. to skip friends in a KillAura. */
    public boolean isFriend(PlayerEntity player) {
        return player != null && isFriend(player.getGameProfile().name());
    }

    public List<String> getFriends() {
        return friends;
    }

    private void load() {
        if (!Files.exists(file)) return;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String name = line.trim();
                if (!name.isEmpty() && !isFriend(name)) friends.add(name);
            }
        } catch (IOException e) {
            System.err.println("[Phantom] Could not read " + file + ": " + e);
        }
    }

    private void save() {
        StringBuilder out = new StringBuilder();
        for (String friend : friends) out.append(friend).append('\n');
        try {
            FileUtil.writeAtomic(file, out.toString());
        } catch (IOException e) {
            System.err.println("[Phantom] Could not write " + file + ": " + e);
        }
    }
}
