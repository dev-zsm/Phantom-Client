package com.phantom.manager;

import com.phantom.util.FileUtil;
import com.phantom.util.traits.Util;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/** Waypoints added with .waypoint, saved per server and dimension in config/phantom/waypoints.txt. */
public class WaypointManager implements Util {
    public record Waypoint(String name, String server, String dimension, Vec3d pos) {}

    private final List<Waypoint> waypoints = new CopyOnWriteArrayList<>();
    private final Path file = FabricLoader.getInstance().getConfigDir().resolve("phantom").resolve("waypoints.txt");

    public WaypointManager() {
        load();
    }

    public List<Waypoint> getWaypoints() {
        return waypoints;
    }

    public void add(String name, Vec3d pos) {
        remove(name);
        waypoints.add(new Waypoint(name, currentServer(), currentDimension(), pos));
        save();
    }

    public boolean remove(String name) {
        boolean removed = waypoints.removeIf(w -> w.name().equalsIgnoreCase(name) && w.server().equalsIgnoreCase(currentServer()));
        if (removed) save();
        return removed;
    }

    public void clear() {
        waypoints.removeIf(w -> w.server().equalsIgnoreCase(currentServer()));
        save();
    }

    /** "singleplayer" or the server address. */
    public static String currentServer() {
        if (mc.isInSingleplayer() || mc.getCurrentServerEntry() == null) return "singleplayer";
        return mc.getCurrentServerEntry().address;
    }

    /** overworld / nether / end (or the dimension id path for others). */
    public static String currentDimension() {
        if (mc.world == null) return "overworld";
        if (mc.world.getRegistryKey() == World.NETHER) return "nether";
        if (mc.world.getRegistryKey() == World.END) return "end";
        if (mc.world.getRegistryKey() == World.OVERWORLD) return "overworld";
        return mc.world.getRegistryKey().getValue().getPath();
    }

    private void save() {
        StringBuilder out = new StringBuilder();
        for (Waypoint w : waypoints) {
            out.append(String.format(Locale.US, "%s;%s;%s;%.2f;%.2f;%.2f%n", w.name(), w.server(), w.dimension(), w.pos().x, w.pos().y, w.pos().z));
        }
        try {
            FileUtil.writeAtomic(file, out.toString());
        } catch (IOException ignored) {
            // not fatal: the waypoints are simply not saved
        }
    }

    private void load() {
        if (!Files.exists(file)) return;
        List<Waypoint> loaded = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(file)) {
                String[] parts = line.split(";");
                if (parts.length != 6) continue;
                try {
                    loaded.add(new Waypoint(parts[0], parts[1], parts[2],
                            new Vec3d(Double.parseDouble(parts[3]), Double.parseDouble(parts[4]), Double.parseDouble(parts[5]))));
                } catch (NumberFormatException ignored) {
                    // skip a broken line
                }
            }
        } catch (IOException ignored) {
            return;
        }
        waypoints.addAll(loaded);
    }
}
