package com.phantom.manager;

import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.util.traits.Util;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.network.packet.s2c.play.GameJoinS2CPacket;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Counts totem pops per player since their last death (NameTags, LogoutSpots). */
public class PopManager implements Util {
    private static final byte TOTEM_POP = 35;
    private static final byte DEATH = 3;

    private final Map<String, Integer> pops = new ConcurrentHashMap<>();
    private final Map<String, Long> lastPop = new ConcurrentHashMap<>();

    public void init() {
        EVENT_BUS.register(this);
    }

    @Subscribe
    private void onPacket(PacketEvent.Receive event) {
        if (event.getPacket() instanceof GameJoinS2CPacket) {
            pops.clear();
            lastPop.clear();
            return;
        }
        if (mc.world == null || !(event.getPacket() instanceof EntityStatusS2CPacket packet)) return;
        Entity entity = packet.getEntity(mc.world);
        if (!(entity instanceof PlayerEntity player)) return;
        String name = player.getGameProfile().name();
        if (packet.getStatus() == TOTEM_POP) {
            pops.merge(name, 1, Integer::sum);
            lastPop.put(name, System.currentTimeMillis());
        } else if (packet.getStatus() == DEATH) {
            pops.remove(name);
            lastPop.remove(name);
        }
    }

    public int getPops(PlayerEntity player) {
        return pops.getOrDefault(player.getGameProfile().name(), 0);
    }

    /** System time of the player's last totem pop, or -1 if none was seen. */
    public long getLastPopTime(PlayerEntity player) {
        return lastPop.getOrDefault(player.getGameProfile().name(), -1L);
    }
}
