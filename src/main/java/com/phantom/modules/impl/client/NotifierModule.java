package com.phantom.modules.impl.client;

import com.phantom.event.impl.network.PacketEvent;
import com.phantom.event.system.Subscribe;
import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import com.phantom.commands.CommandManager;
import net.minecraft.text.Text;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.packet.s2c.play.EntitiesDestroyS2CPacket;
import net.minecraft.network.packet.s2c.play.EntityStatusS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListS2CPacket;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Client-side event notifications, printed in the chat as "[Phantom] ..." messages. */
public class NotifierModule extends Module {
    private static NotifierModule INSTANCE;

    private final Setting<Boolean> playerJoin = bool("PlayerJoin", true).setPage("Events");
    private final Setting<Boolean> playerLeave = bool("PlayerLeave", true).setPage("Events");
    private final Setting<Boolean> totemPop = bool("TotemPop", true).setPage("Events");
    private final Setting<Boolean> playerDeath = bool("PlayerDeath", true).setPage("Events");
    private final Setting<Boolean> nearbyPlayers = bool("NearbyPlayers", true).setPage("Events");
    private final Setting<Boolean> moduleToggle = bool("ModuleToggle", true).setPage("Events");
    private final Setting<Float> nearbyDistance = num("NearbyDistance", 16.0f, 4.0f, 64.0f).setPage("Nearby");

    private final Set<String> nearby = ConcurrentHashMap.newKeySet();
    private final List<PendingLeave> pendingLeaves = new CopyOnWriteArrayList<>();

    public NotifierModule() {
        super("Notifier", "Prints player and module events in the chat.", Category.CLIENT);
        INSTANCE = this;
    }

    public static void notifyModuleToggle(Module module, boolean enabled) {
        NotifierModule notifier = INSTANCE;
        if (notifier == null || !notifier.isEnabled() || !notifier.moduleToggle.getValue()) return;
        notifier.push("Module", module.getName() + (enabled ? " enabled" : " disabled"), enabled ? ACCENT_GREEN : ACCENT_RED);
    }

    private static final int ACCENT_GREEN = new Color(100, 220, 140).getRGB();
    private static final int ACCENT_RED = new Color(245, 105, 105).getRGB();
    private static final int ACCENT_BLUE = new Color(105, 175, 255).getRGB();
    private static final int ACCENT_GOLD = new Color(255, 195, 85).getRGB();

    @Override
    public void onEnable() {
        pendingLeaves.clear();
        nearby.clear();
        if (mc.world != null && mc.player != null) {
            for (PlayerEntity player : mc.world.getPlayers()) {
                if (player != mc.player && mc.player.distanceTo(player) <= nearbyDistance.getValue()) {
                    nearby.add(player.getUuid().toString());
                }
            }
        }
    }

    @Override
    public void onDisable() {
        pendingLeaves.clear();
        nearby.clear();
    }

    @Override
    public void onTick() {
        if (nullCheck()) return;
        updateNearbyPlayers();
        resolvePendingLeaves();
    }

    @Subscribe
    private void onPacket(PacketEvent.Receive event) {
        if (nullCheck()) return;
        if (event.getPacket() instanceof PlayerListS2CPacket packet) {
            for (PlayerListS2CPacket.Entry entry : packet.getPlayerAdditionEntries()) {
                String name = entry.profile() == null ? null : entry.profile().name();
                if (name == null || name.equals(mc.player.getGameProfile().name())) continue;
                mc.execute(() -> {
                    if (playerJoin.getValue()) push("Player joined", name + " joined the server", ACCENT_GREEN);
                });
            }
        } else if (event.getPacket() instanceof EntitiesDestroyS2CPacket packet) {
            List<PendingLeave> captured = new ArrayList<>();
            for (int id : packet.getEntityIds()) {
                Entity entity = mc.world.getEntityById(id);
                if (entity instanceof PlayerEntity player && player != mc.player && player.isAlive()) {
                    captured.add(new PendingLeave(player.getGameProfile().name(), System.currentTimeMillis()));
                }
            }
            if (!captured.isEmpty()) mc.execute(() -> pendingLeaves.addAll(captured));
        } else if (event.getPacket() instanceof EntityStatusS2CPacket packet) {
            Entity entity = packet.getEntity(mc.world);
            if (!(entity instanceof PlayerEntity player) || player == mc.player) return;
            String name = player.getGameProfile().name();
            if (packet.getStatus() == 35 && totemPop.getValue()) {
                mc.execute(() -> push("Totem pop", name + " popped a totem", ACCENT_GOLD));
            } else if (packet.getStatus() == 3 && playerDeath.getValue()) {
                mc.execute(() -> push("Player death", name + " died", ACCENT_RED));
            }
        }
    }

    private void updateNearbyPlayers() {
        double maxDistance = nearbyDistance.getValue();
        Set<String> seen = ConcurrentHashMap.newKeySet();
        for (PlayerEntity player : mc.world.getPlayers()) {
            if (player == mc.player || !player.isAlive()) continue;
            String uuid = player.getUuid().toString();
            seen.add(uuid);
            if (nearbyPlayers.getValue() && mc.player.distanceTo(player) <= maxDistance && nearby.add(uuid)) {
                push("Nearby player", player.getGameProfile().name() + " is nearby", ACCENT_BLUE);
            }
        }
        nearby.retainAll(seen);
    }

    private void resolvePendingLeaves() {
        long now = System.currentTimeMillis();
        for (PendingLeave pending : pendingLeaves) {
            boolean stillListed = mc.getNetworkHandler() != null && mc.getNetworkHandler().getPlayerList().stream()
                    .anyMatch(entry -> entry.getProfile().name().equals(pending.name));
            if (!stillListed) {
                if (playerLeave.getValue()) push("Player left", pending.name + " left the server", ACCENT_RED);
                pendingLeaves.remove(pending);
            } else if (now - pending.time > 500L) {
                pendingLeaves.remove(pending); // entity merely moved out of render distance
            }
        }
    }

    private void push(String title, String message, int accent) {
        if (!isEnabled()) return;
        Runnable task = () -> CommandManager.print(Text.literal(message).setStyle(
                net.minecraft.text.Style.EMPTY.withColor(accent & 0x00FFFFFF)));
        if (mc.isOnThread()) task.run();
        else mc.execute(task);
    }

    private record PendingLeave(String name, long time) {}
}
