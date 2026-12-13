package com.phantom.modules.impl.client;

import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import net.minecraft.network.packet.Packet;

/**
 * Global outgoing packet rate guard. It observes every packet sent through
 * ClientConnection, so it also covers packets emitted by other modules.
 * Excess gameplay packets are dropped rather than queued; protocol keepalives
 * and pong responses are always allowed through.
 */
public class PacketLimiterModule extends Module {
    private final Setting<Integer> packetsPerSecond = num("PacketsPerSecond", 100, 10, 500)
            .setPage("Limiter");
    private final Setting<Boolean> exemptKeepAlive = bool("ExemptKeepAlive", true)
            .setPage("Limiter");

    private long windowStart = System.nanoTime();
    private int sentInWindow;
    private long limitedPackets;

    public PacketLimiterModule() {
        super("PacketLimiter", "Limits outgoing packet bursts across all modules.", Category.CLIENT);
    }

    @Override
    public void onEnable() {
        windowStart = System.nanoTime();
        sentInWindow = 0;
        limitedPackets = 0;
    }

    @Subscribe(priority = 2000)
    private void onPacketSend(PacketEvent.Send event) {
        Packet<?> packet = event.getPacket();
        if (packet == null) return;

        String packetName = packet.getClass().getSimpleName();
        if (exemptKeepAlive.getValue()
                && (packetName.contains("KeepAlive") || packetName.contains("Pong"))) {
            return;
        }

        long now = System.nanoTime();
        if (now - windowStart >= 1_000_000_000L || now < windowStart) {
            windowStart = now;
            sentInWindow = 0;
        }

        if (sentInWindow >= packetsPerSecond.getValue()) {
            limitedPackets++;
            event.cancel();
            return;
        }
        sentInWindow++;
    }

    @Override
    public String getDisplayInfo() {
        return sentInWindow + "/" + packetsPerSecond.getValue();
    }

    /** Packets still allowed in the current one-second window (unlimited while the module is off). */
    public int remaining() {
        if (!isEnabled()) return Integer.MAX_VALUE;
        long now = System.nanoTime();
        if (now - windowStart >= 1_000_000_000L || now < windowStart) return packetsPerSecond.getValue();
        return Math.max(0, packetsPerSecond.getValue() - sentInWindow);
    }

    public long getLimitedPackets() {
        return limitedPackets;
    }
}
