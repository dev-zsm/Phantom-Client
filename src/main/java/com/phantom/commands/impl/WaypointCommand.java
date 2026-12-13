package com.phantom.commands.impl;

import com.phantom.Phantom;
import com.phantom.commands.Command;
import com.phantom.manager.WaypointManager;
import net.minecraft.util.math.Vec3d;

import java.util.Locale;

public class WaypointCommand extends Command {
    public WaypointCommand() {
        super("waypoint", "Manages the waypoints shown by the Waypoints module.", "waypoint <add|remove|list|clear> [name] [x y z]", "waypoints", "wp");
    }

    @Override
    public void execute(String[] args) {
        if (args.length == 0) {
            printUsage();
            return;
        }

        WaypointManager waypoints = Phantom.WAYPOINT_MANAGER;
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "add" -> {
                if (args.length < 2) {
                    error("Usage: .waypoint add <name> [x y z]");
                    return;
                }
                Vec3d pos;
                if (args.length >= 5) {
                    try {
                        pos = new Vec3d(Double.parseDouble(args[2]), Double.parseDouble(args[3]), Double.parseDouble(args[4]));
                    } catch (NumberFormatException e) {
                        error("x y z must be numbers.");
                        return;
                    }
                } else if (mc.player != null) {
                    pos = mc.player.getEntityPos();
                } else {
                    error("Join a world or give the coordinates.");
                    return;
                }
                waypoints.add(args[1], pos);
                success(String.format(Locale.US, "Waypoint %s added at %.0f, %.0f, %.0f (%s).", args[1], pos.x, pos.y, pos.z, WaypointManager.currentDimension()));
            }
            case "remove", "del", "delete" -> {
                if (args.length < 2) {
                    error("Usage: .waypoint remove <name>");
                    return;
                }
                if (waypoints.remove(args[1])) success("Waypoint " + args[1] + " removed.");
                else error("No waypoint named " + args[1] + " on this server.");
            }
            case "list" -> {
                String server = WaypointManager.currentServer();
                boolean any = false;
                for (WaypointManager.Waypoint w : waypoints.getWaypoints()) {
                    if (!w.server().equalsIgnoreCase(server)) continue;
                    any = true;
                    info(String.format(Locale.US, "%s: %.0f, %.0f, %.0f (%s)", w.name(), w.pos().x, w.pos().y, w.pos().z, w.dimension()));
                }
                if (!any) info("No waypoints on this server.");
            }
            case "clear" -> {
                waypoints.clear();
                success("Waypoints on this server cleared.");
            }
            default -> printUsage();
        }
    }
}
