package com.phantom.util;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.Channels;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * Minimal Discord Rich Presence client (local IPC), no external library needed.
 * Windows: named pipe \\.\pipe\discord-ipc-N. Linux / macOS: unix socket discord-ipc-N.
 * Everything runs on one daemon thread; if Discord is closed it silently retries.
 */
public class DiscordRpc {
    private static final long RETRY_MS = 15_000L;

    private final String clientId;
    private final String details;
    private final String state;
    private final String largeImage;
    private final String largeText;
    private final long start = System.currentTimeMillis() / 1000L;

    private volatile boolean running;
    private Thread thread;
    private InputStream in;
    private OutputStream out;
    private Closeable closeable;

    private interface Closeable { void close() throws IOException; }

    public DiscordRpc(String clientId, String details, String state, String largeImage, String largeText) {
        this.clientId = clientId;
        this.details = details;
        this.state = state;
        this.largeImage = largeImage;
        this.largeText = largeText;
    }

    public synchronized void start() {
        if (running) return;
        running = true;
        thread = new Thread(this::loop, "Phantom-DiscordRPC");
        thread.setDaemon(true);
        thread.start();
    }

    public synchronized void stop() {
        running = false;
        close();
        if (thread != null) thread.interrupt();
        thread = null;
    }

    private void loop() {
        while (running) {
            try {
                if (connect()) {
                    handshake();
                    readFrame(); // READY
                    setActivity();
                    // keep the pipe open and drain Discord's messages (answer PING)
                    while (running) {
                        int[] op = new int[1];
                        readFrame(op);
                        if (op[0] == 2) throw new IOException("closed by Discord");
                    }
                }
            } catch (Throwable ignored) {
                // Discord not running / connection dropped: retry later
            }
            close();
            if (!running) return;
            try { Thread.sleep(RETRY_MS); } catch (InterruptedException e) { return; }
        }
    }

    private boolean connect() {
        for (int i = 0; i < 10; i++) {
            try {
                if (System.getProperty("os.name", "").toLowerCase().contains("win")) {
                    RandomAccessFile pipe = new RandomAccessFile("\\\\?\\pipe\\discord-ipc-" + i, "rw");
                    in = Channels.newInputStream(pipe.getChannel());
                    out = Channels.newOutputStream(pipe.getChannel());
                    closeable = pipe::close;
                    return true;
                }
                for (String dir : socketDirs()) {
                    Path path = Path.of(dir, "discord-ipc-" + i);
                    if (!Files.exists(path)) continue;
                    SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX);
                    channel.connect(UnixDomainSocketAddress.of(path));
                    in = Channels.newInputStream(channel);
                    out = Channels.newOutputStream(channel);
                    closeable = channel::close;
                    return true;
                }
            } catch (IOException ignored) {
                // try next pipe index
            }
        }
        return false;
    }

    private static String[] socketDirs() {
        String xdg = System.getenv("XDG_RUNTIME_DIR");
        String tmp = System.getenv("TMPDIR");
        return new String[] {
                xdg == null ? "/tmp" : xdg,
                xdg == null ? "/tmp" : xdg + "/app/com.discordapp.Discord",
                xdg == null ? "/tmp" : xdg + "/snap.discord",
                tmp == null ? "/tmp" : tmp,
                "/tmp"
        };
    }

    private void handshake() throws IOException {
        writeFrame(0, "{\"v\":1,\"client_id\":\"" + esc(clientId) + "\"}");
    }

    private void setActivity() throws IOException {
        long pid = ProcessHandle.current().pid();
        String json = "{\"cmd\":\"SET_ACTIVITY\",\"nonce\":\"" + UUID.randomUUID() + "\",\"args\":{\"pid\":" + pid
                + ",\"activity\":{"
                + "\"details\":\"" + esc(details) + "\","
                + "\"state\":\"" + esc(state) + "\","
                + "\"timestamps\":{\"start\":" + start + "},"
                + "\"assets\":{\"large_image\":\"" + esc(largeImage) + "\",\"large_text\":\"" + esc(largeText) + "\"}"
                + "}}}";
        writeFrame(1, json);
    }

    private synchronized void writeFrame(int op, String json) throws IOException {
        byte[] data = json.getBytes(StandardCharsets.UTF_8);
        ByteBuffer buffer = ByteBuffer.allocate(8 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(op).putInt(data.length).put(data);
        out.write(buffer.array());
        out.flush();
    }

    private String readFrame() throws IOException {
        return readFrame(new int[1]);
    }

    private String readFrame(int[] opOut) throws IOException {
        byte[] header = in.readNBytes(8);
        if (header.length < 8) throw new IOException("EOF");
        ByteBuffer buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        int op = buffer.getInt();
        int length = buffer.getInt();
        if (length < 0 || length > 1 << 20) throw new IOException("bad frame");
        byte[] data = in.readNBytes(length);
        opOut[0] = op;
        String text = new String(data, StandardCharsets.UTF_8);
        if (op == 3) writeFrame(4, text); // PING -> PONG
        return text;
    }

    private void close() {
        try { if (closeable != null) closeable.close(); } catch (IOException ignored) {}
        closeable = null;
        in = null;
        out = null;
    }

    private static String esc(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
