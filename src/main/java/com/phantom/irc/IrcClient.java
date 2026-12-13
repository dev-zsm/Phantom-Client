package com.phantom.irc;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Minimal IRC (RFC 1459 / RFC 2812) client: connects to a server, joins a channel and keeps the
 * member list up to date. Everything runs on one daemon thread; the nick set is thread-safe so the
 * renderer can read it at any time.
 * <p>
 * Only what the user list needs is implemented: NICK / USER registration, PING-PONG keep-alive,
 * JOIN / PART / QUIT / NICK tracking and the RPL_NAMREPLY (353) names reply.
 */
public class IrcClient {
    public enum State { DISCONNECTED, CONNECTING, CONNECTED }

    private static final int CONNECT_TIMEOUT_MS = 10_000;

    private final String server;
    private final int port;
    private final String channel;
    private final String nick;

    private final Set<String> nicks = ConcurrentHashMap.newKeySet();
    /** Lower-case copy of {@link #nicks}, used for the case-insensitive Tab list lookup. */
    private final Set<String> nicksLower = ConcurrentHashMap.newKeySet();
    private volatile State state = State.DISCONNECTED;
    private volatile String lastError;

    private Socket socket;
    private BufferedWriter out;
    private Thread thread;
    private String myNick;

    public IrcClient(String server, int port, String channel, String nick) {
        this.server = server;
        this.port = port;
        this.channel = channel;
        this.nick = nick;
        this.myNick = nick;
    }

    /** Starts the connection on a background thread. Safe to call when already connected. */
    public synchronized void connect() {
        if (state == State.CONNECTING || state == State.CONNECTED) return;
        state = State.CONNECTING;
        lastError = null;
        clearNicks();
        thread = new Thread(this::run, "Phantom-IRC");
        thread.setDaemon(true);
        thread.start();
    }

    /** Closes the socket; the reader thread exits on its own. */
    public synchronized void disconnect() {
        State current = state;
        state = State.DISCONNECTED;
        closeQuietly();
        if (thread != null && thread != Thread.currentThread()) {
            thread.interrupt();
            thread = null;
        }
        clearNicks();
        if (current != State.DISCONNECTED) lastError = null;
    }

    private void run() {
        try {
            socket = new Socket();
            socket.connect(new InetSocketAddress(server, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(0);
            out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

            send("NICK " + nick);
            send("USER " + sanitize(nick) + " 0 * :Phantom Client");

            BufferedReader in = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            String line;
            while ((line = in.readLine()) != null) {
                handle(line);
            }
        } catch (IOException e) {
            if (state != State.DISCONNECTED) lastError = e.getMessage();
        } finally {
            boolean wasConnected = state == State.CONNECTED;
            state = State.DISCONNECTED;
            clearNicks();
            closeQuietly();
            if (wasConnected && lastError == null) lastError = "Connection closed";
        }
    }

    /** Parses one IRC line and applies it to the state. */
    private void handle(String line) {
        if (line == null || line.isEmpty()) return;

        String rest = line;
        String prefix = null;
        if (rest.charAt(0) == ':') {
            int space = rest.indexOf(' ');
            if (space < 0) return;
            prefix = rest.substring(1, space);
            rest = rest.substring(space + 1).trim();
        }

        String command;
        int space = rest.indexOf(' ');
        if (space < 0) {
            command = rest;
            rest = "";
        } else {
            command = rest.substring(0, space);
            rest = rest.substring(space + 1);
        }

        List<String> params = new ArrayList<>();
        while (!rest.isEmpty()) {
            if (rest.charAt(0) == ':') {
                params.add(rest.substring(1));
                break;
            }
            space = rest.indexOf(' ');
            if (space < 0) {
                params.add(rest);
                break;
            }
            params.add(rest.substring(0, space));
            rest = rest.substring(space + 1);
        }

        switch (command.toUpperCase(Locale.ROOT)) {
            case "PING" -> send("PONG :" + (params.isEmpty() ? server : params.get(params.size() - 1)));
            case "001" -> { // RPL_WELCOME: registration done, join the channel
                if (!params.isEmpty()) myNick = params.get(0);
                state = State.CONNECTED;
                if (!channel.isEmpty()) send("JOIN " + channel);
            }
            case "353" -> { // RPL_NAMREPLY: "nick = #chan :a b c"
                if (params.size() >= 4) {
                    for (String name : params.get(3).split(" ")) {
                        String clean = stripPrefix(name);
                        if (!clean.isEmpty()) addNick(clean);
                    }
                }
            }
            case "JOIN" -> {
                String joined = nickFromPrefix(prefix);
                if (joined != null) addNick(joined);
            }
            case "PART", "QUIT" -> {
                String left = nickFromPrefix(prefix);
                if (left != null) removeNick(left);
            }
            case "NICK" -> {
                String old = nickFromPrefix(prefix);
                if (old != null && !params.isEmpty()) {
                    String replacement = stripPrefix(params.get(0));
                    removeNick(old);
                    addNick(replacement);
                    if (old.equalsIgnoreCase(myNick)) myNick = replacement;
                }
            }
            case "433" -> { // ERR_NICKNAMEINUSE: pick an alternate and retry
                String alt = nick + "_" + (100 + (int) (Math.random() * 900));
                myNick = alt;
                send("NICK " + alt);
            }
            case "ERROR" -> closeQuietly();
            default -> { /* topic, motd, other numerics: ignored */ }
        }
    }

    /** Adds a nick to both the display set and the lower-case lookup set. */
    private void addNick(String name) {
        nicks.add(name);
        nicksLower.add(name.toLowerCase(Locale.ROOT));
    }

    /** Removes a nick from both the display set and the lower-case lookup set. */
    private void removeNick(String name) {
        nicks.remove(name);
        nicksLower.remove(name.toLowerCase(Locale.ROOT));
    }

    private void clearNicks() {
        nicks.clear();
        nicksLower.clear();
    }

    private void send(String line) {
        synchronized (this) {
            if (out == null) return;
            try {
                out.write(line + "\r\n");
                out.flush();
            } catch (IOException e) {
                lastError = e.getMessage();
                closeQuietly();
            }
        }
    }

    private void closeQuietly() {
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {
        }
        socket = null;
        out = null;
    }

    private static String nickFromPrefix(String prefix) {
        if (prefix == null || prefix.isEmpty()) return null;
        int bang = prefix.indexOf('!');
        String nickOnly = bang >= 0 ? prefix.substring(0, bang) : prefix;
        return stripPrefix(nickOnly);
    }

    /** Removes the usual channel-status decorations (@, +, ~, &, %, !) from a nick. */
    private static String stripPrefix(String name) {
        int i = 0;
        while (i < name.length() && "@+~&%!".indexOf(name.charAt(i)) >= 0) i++;
        return name.substring(i);
    }

    /** IRC nicks may not contain spaces; keep letters, digits and these symbols. */
    private static String sanitize(String name) {
        String cleaned = name.replaceAll("[^A-Za-z0-9\\[\\]\\\\`_^{}|.-]", "");
        if (cleaned.isEmpty() || !Character.isLetter(cleaned.charAt(0))) cleaned = "Phantom" + cleaned;
        return cleaned;
    }

    // ------------------------------------------------------------------ read-only view

    /** Sorted copy of the channel members (including yourself). */
    public List<String> getUsers() {
        List<String> copy = new ArrayList<>(nicks);
        Collections.sort(copy, String.CASE_INSENSITIVE_ORDER);
        return copy;
    }

    public int getUserCount() {
        return nicks.size();
    }

    /**
     * Case-insensitive membership test: used by the Tab list to decide whether a player shown in
     * Minecraft is connected to the Phantom IRC channel too.
     */
    public boolean hasUser(String name) {
        return name != null && !name.isEmpty() && nicksLower.contains(name.toLowerCase(Locale.ROOT));
    }

    public State getState() {
        return state;
    }

    public boolean isConnected() {
        return state == State.CONNECTED;
    }

    public String getLastError() {
        return lastError;
    }

    public String getNick() {
        return myNick;
    }

    public String getChannel() {
        return channel;
    }
}
