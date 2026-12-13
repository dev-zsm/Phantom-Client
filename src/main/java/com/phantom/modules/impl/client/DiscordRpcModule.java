package com.phantom.modules.impl.client;

import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import com.phantom.util.DiscordRpc;

/**
 * Discord Rich Presence: "Actually playing with Phantom Client 1.21.11" with the Phantom logo.
 * Needs a Discord application (ID in the ClientId setting) that has an art asset named "phantom_logo"
 * (see docs/discord-rpc/README.md).
 */
public class DiscordRpcModule extends Module {
    /** Replace with your own Discord application ID (discord.com/developers/applications). */
    public static final String DEFAULT_CLIENT_ID = "0000000000000000000";

    private final Setting<String> clientId = str("ClientId", DEFAULT_CLIENT_ID);

    private DiscordRpc rpc;

    public DiscordRpcModule() {
        super("DiscordRPC", "Shows Phantom Client in your Discord status.", Category.CLIENT);
    }

    @Override
    public void onEnable() {
        startRpc();
    }

    @Override
    public void onDisable() {
        stopRpc();
    }

    private void startRpc() {
        stopRpc();
        String id = clientId.getValue();
        if (id == null || id.isBlank() || id.equals(DEFAULT_CLIENT_ID)) return; // not configured yet
        rpc = new DiscordRpc(id.trim(), "Actually playing with Phantom Client 1.21.11", "Phantom Client",
                "phantom_logo", "Phantom Client");
        rpc.start();
    }

    private void stopRpc() {
        if (rpc != null) rpc.stop();
        rpc = null;
    }
}
