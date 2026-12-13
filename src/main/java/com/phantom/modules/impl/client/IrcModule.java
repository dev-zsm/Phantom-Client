package com.phantom.modules.impl.client;

import com.phantom.irc.IrcClient;
import com.phantom.modules.Module;
import com.phantom.settings.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import java.util.List;

/**
 * IRC module: always connected to the Phantom IRC channel, so you can see which Phantom users (and which of
 * your friends) are online, in the Tab list and in the account manager.
 * <p>
 * It can't be turned off. The nick is always your current Minecraft account name, so it follows the account
 * manager when you switch accounts (the client reconnects with the new name). The connection runs on a
 * background thread (see {@link IrcClient}), in menus too, and comes back on its own after a drop.
 */
public class IrcModule extends Module {
    private static final long RETRY_MS = 15_000L;
    private static IrcModule INSTANCE;

    private final Setting<String> server = str("Server", "irc.libera.chat");
    private final Setting<Integer> port = num("Port", 6667, 1, 65535);
    private final Setting<String> channel = str("Channel", "#phantom");

    private volatile IrcClient client;
    /** The values the current client was built with, so a change (or an account switch) triggers a reconnect. */
    private String activeServer;
    private int activePort;
    private String activeChannel;
    private String activeNick;
    private long lastConnect;

    public IrcModule() {
        super("IRC", "Always-on Phantom IRC: shows which Phantom users and friends are online.", Category.CLIENT);
        INSTANCE = this;
        // runs in menus too (ModuleManager only ticks modules in a world)
        ClientTickEvents.END_CLIENT_TICK.register(mc -> tickConnection());
    }

    public static IrcModule getInstance() {
        return INSTANCE;
    }

    /** No toggle key: it is always on. */
    @Override
    public boolean isBindable() {
        return false;
    }

    @Override
    public void onLoad() {
        if (!isEnabled()) enable();
    }

    /** Turning it off is ignored: the IRC is always on. */
    @Override
    public void setToggled(boolean toggled) {
        if (toggled) super.setToggled(true);
    }

    @Override
    public void onEnable() {
        connect();
    }

    private void tickConnection() {
        if (!isEnabled()) return;
        IrcClient current = client;
        if (current == null) {
            connect();
            return;
        }
        // a setting changed, or the account manager switched accounts: rebuild with the new values
        if (!server.getValue().trim().equals(activeServer)
                || port.getValue() != activePort
                || !channel.getValue().trim().equals(activeChannel)
                || !wantedNick().equals(activeNick)) {
            connect();
            return;
        }
        if (current.getState() == IrcClient.State.DISCONNECTED && System.currentTimeMillis() - lastConnect > RETRY_MS) {
            connect();
        }
    }

    public void connect() {
        disconnect();
        activeServer = server.getValue().trim();
        activePort = port.getValue();
        activeChannel = channel.getValue().trim();
        activeNick = wantedNick();
        lastConnect = System.currentTimeMillis();
        IrcClient created = new IrcClient(activeServer, activePort, activeChannel, activeNick);
        client = created;
        created.connect();
    }

    public void disconnect() {
        IrcClient current = client;
        client = null;
        if (current != null) current.disconnect();
    }

    /** Always the logged-in account name. */
    private String wantedNick() {
        return mc.getSession() != null ? mc.getSession().getUsername() : "Phantom";
    }

    public IrcClient getClient() {
        return client;
    }

    /** Sorted member list of the channel, or an empty list when disconnected. */
    public List<String> getUsers() {
        IrcClient current = client;
        return current == null ? List.of() : current.getUsers();
    }

    /** Short status for screens: "connected as X (n online)", "connecting...", "offline". */
    public String getStatus() {
        IrcClient current = client;
        if (current == null) return "offline";
        return switch (current.getState()) {
            case CONNECTED -> "connected as " + current.getNick() + " (" + current.getUserCount() + " online)";
            case CONNECTING -> "connecting...";
            case DISCONNECTED -> "offline" + (current.getLastError() != null ? " - " + current.getLastError() : "");
        };
    }

    @Override
    public String getDisplayInfo() {
        IrcClient current = client;
        if (current == null) return "off";
        return switch (current.getState()) {
            case CONNECTED -> current.getUserCount() + " online";
            case CONNECTING -> "connecting";
            case DISCONNECTED -> "off";
        };
    }

    /**
     * True when the given Minecraft username belongs to a player who is currently connected to the
     * Phantom IRC channel (i.e. a Phantom user online). Case-insensitive.
     */
    public static boolean isPhantomUser(String username) {
        IrcModule module = INSTANCE;
        if (module == null || username == null || username.isEmpty()) return false;
        IrcClient current = module.client;
        return current != null && current.hasUser(username);
    }
}
