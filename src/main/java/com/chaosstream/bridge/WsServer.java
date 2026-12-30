package com.chaosstream.bridge;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Minimaler WebSocket-Server (RFC 6455, nur Textnachrichten) für die lokale Bridge (MP6).
 * Bindet ausschließlich auf 127.0.0.1. Minecraft liefert Netty ohne HTTP-Codec, daher selbst.
 *
 * <p>Je Verbindung ein Lese- und ein Schreib-Thread: {@link Connection#send} reiht nur ein und
 * blockiert nie (Aufruf auch vom Server-Thread).</p>
 */
final class WsServer {
    private static final Logger LOGGER = LoggerFactory.getLogger("chaosstream");
    private static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";

    private static final int MAX_CLIENTS = 8;
    private static final int MAX_HEADER_BYTES = 8 * 1024;
    private static final int MAX_MESSAGE_BYTES = 64 * 1024;
    private static final int MAX_QUEUED = 200;
    private static final int PING_INTERVAL_MS = 20_000;

    private static final int OP_CONTINUATION = 0x0;
    private static final int OP_TEXT = 0x1;
    private static final int OP_CLOSE = 0x8;
    private static final int OP_PING = 0x9;
    private static final int OP_PONG = 0xA;

    /** Ereignisse einer Verbindung (Aufruf auf deren Lese-Thread). */
    interface Listener {
        void onMessage(Connection connection, String text);
    }

    private final Listener listener;
    private final int authTimeoutMs;
    private final List<Connection> connections = new CopyOnWriteArrayList<>();
    private ServerSocket serverSocket;
    private volatile boolean running;

    WsServer(Listener listener, int authTimeoutMs) {
        this.listener = listener;
        this.authTimeoutMs = authTimeoutMs;
    }

    /** @param port 0 = freien Port wählen (Tests) */
    void start(int port) throws IOException {
        ServerSocket socket = new ServerSocket();
        try {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port));
        } catch (IOException e) {
            socket.close();
            throw e;
        }
        serverSocket = socket;
        running = true;
        daemon(this::acceptLoop, "ChaosStream-Bridge-Accept").start();
    }

    int port() {
        return serverSocket.getLocalPort();
    }

    List<Connection> connections() {
        return connections;
    }

    /** Schließt alle Verbindungen; wartet kurz, damit eingereihte Nachrichten noch rausgehen. */
    void stop() {
        running = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException ignored) {
            // schon zu
        }
        List<Connection> open = new ArrayList<>(connections);
        for (Connection c : open) c.closeAfterFlush();
        for (Connection c : open) c.awaitWriter(500);
        for (Connection c : open) c.close();
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket socket = serverSocket.accept();
                if (connections.size() >= MAX_CLIENTS) {
                    socket.close();
                    continue;
                }
                Connection connection = new Connection(socket);
                connections.add(connection);
                daemon(connection::readLoop, "ChaosStream-Bridge-Read").start();
            } catch (IOException e) {
                if (running) LOGGER.warn("Bridge: Annahme fehlgeschlagen: {}", e.getMessage());
            }
        }
    }

    private static Thread daemon(Runnable runnable, String name) {
        Thread t = new Thread(runnable, name);
        t.setDaemon(true);
        return t;
    }

    static String acceptKey(String key) {
        try {
            byte[] sha = MessageDigest.getInstance("SHA-1").digest((key + GUID).getBytes(StandardCharsets.US_ASCII));
            return Base64.getEncoder().encodeToString(sha);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Frame(int opcode, byte[] payload) {
    }

    /** Eine Client-Verbindung. */
    final class Connection {
        private final Socket socket;
        // Ausstehende Frames je Schlüssel: ein neuerer Stand ersetzt den älteren (Lock: queue)
        private final Map<Object, Frame> queue = new LinkedHashMap<>();
        private boolean closing;
        private volatile boolean closed;
        private Thread writer;
        private boolean hasOrigin;
        private long connectedAt;

        /** Rolle nach erfolgreicher Anmeldung; null = noch nicht angemeldet. */
        private volatile String role;

        private Connection(Socket socket) {
            this.socket = socket;
        }

        String role() {
            return role;
        }

        /** @return true wenn der Client einen Origin-Header geschickt hat (= Browser) */
        boolean hasOrigin() {
            return hasOrigin;
        }

        void authenticated(String newRole) {
            role = newRole;
            try {
                // Ohne Pong/Daten über 3 Ping-Intervalle gilt der Client als tot
                socket.setSoTimeout(PING_INTERVAL_MS * 3);
            } catch (IOException e) {
                close();
            }
        }

        /**
         * Reiht eine Textnachricht ein.
         *
         * @param channel gleicher Kanal ersetzt eine noch nicht gesendete Nachricht; null = immer anhängen
         */
        void send(String channel, String text) {
            enqueue(channel != null ? channel : new Object(), new Frame(OP_TEXT, text.getBytes(StandardCharsets.UTF_8)));
        }

        private void enqueue(Object key, Frame frame) {
            boolean overflow;
            synchronized (queue) {
                if (closing || closed) return;
                queue.put(key, frame);
                overflow = queue.size() > MAX_QUEUED;
                queue.notifyAll();
            }
            if (overflow) {
                LOGGER.warn("Bridge: Client liest nicht, Verbindung getrennt");
                close();
            }
        }

        void closeAfterFlush() {
            synchronized (queue) {
                if (!closing && !closed) {
                    queue.put(new Object(), new Frame(OP_CLOSE, new byte[0]));
                    closing = true;
                    queue.notifyAll();
                }
            }
        }

        private void awaitWriter(long ms) {
            Thread w = writer;
            if (w == null) return;
            try {
                w.join(ms);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        void close() {
            closed = true;
            synchronized (queue) {
                queue.clear();
                queue.notifyAll();
            }
            try {
                socket.close();
            } catch (IOException ignored) {
                // schon zu
            }
            connections.remove(this);
        }

        private void readLoop() {
            try {
                connectedAt = System.currentTimeMillis();
                socket.setTcpNoDelay(true);
                socket.setSoTimeout(authTimeoutMs);
                InputStream raw = new BufferedInputStream(socket.getInputStream());
                if (!handshake(raw, socket.getOutputStream())) return;
                writer = daemon(this::writeLoop, "ChaosStream-Bridge-Write");
                writer.start();
                readFrames(new DataInputStream(raw));
            } catch (SocketTimeoutException e) {
                LOGGER.debug("Bridge: Zeitüberschreitung, Verbindung getrennt");
            } catch (IOException e) {
                LOGGER.debug("Bridge: Verbindung beendet: {}", e.getMessage());
            } catch (Exception e) {
                LOGGER.warn("Bridge: Fehler in Verbindung", e);
            } finally {
                // Eingereihtes (z. B. Close-Frame) noch senden
                closeAfterFlush();
                awaitWriter(500);
                close();
            }
        }

        private boolean handshake(InputStream in, OutputStream out) throws IOException {
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            int matched = 0; // Position in "\r\n\r\n"
            while (matched < 4) {
                int b = in.read();
                if (b < 0 || head.size() >= MAX_HEADER_BYTES
                        || System.currentTimeMillis() - connectedAt > authTimeoutMs) {
                    return false;
                }
                head.write(b);
                matched = b == "\r\n\r\n".charAt(matched) ? matched + 1 : (b == '\r' ? 1 : 0);
            }

            String[] lines = head.toString(StandardCharsets.ISO_8859_1).split("\r\n");
            String key = null;
            boolean upgrade = false;
            for (int i = 1; i < lines.length; i++) {
                int colon = lines[i].indexOf(':');
                if (colon < 0) continue;
                String name = lines[i].substring(0, colon).trim();
                String value = lines[i].substring(colon + 1).trim();
                if (name.equalsIgnoreCase("Sec-WebSocket-Key")) key = value;
                else if (name.equalsIgnoreCase("Upgrade")) upgrade = value.equalsIgnoreCase("websocket");
                else if (name.equalsIgnoreCase("Origin")) hasOrigin = true;
            }
            if (!lines[0].startsWith("GET ") || !upgrade || key == null) {
                out.write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    .getBytes(StandardCharsets.US_ASCII));
                return false;
            }
            out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                + "Sec-WebSocket-Accept: " + acceptKey(key) + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            return true;
        }

        private void readFrames(DataInputStream in) throws IOException {
            ByteArrayOutputStream message = new ByteArrayOutputStream();
            boolean inMessage = false;
            while (!closed) {
                int first = in.readUnsignedByte();
                int second = in.readUnsignedByte();
                boolean fin = (first & 0x80) != 0;
                int opcode = first & 0x0F;
                // Keine Erweiterungen (RSV), Client muss maskieren
                if ((first & 0x70) != 0 || (second & 0x80) == 0) return;
                long length = second & 0x7F;
                if (length == 126) length = in.readUnsignedShort();
                else if (length == 127) length = in.readLong();
                if (length < 0 || length + message.size() > MAX_MESSAGE_BYTES) return;
                if (opcode >= OP_CLOSE && (!fin || length > 125)) return;

                byte[] mask = in.readNBytes(4);
                byte[] payload = in.readNBytes((int) length);
                if (mask.length < 4 || payload.length < length) return;
                for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i & 3];

                // Unangemeldete dürfen die Frist nicht durch Tröpfeln verlängern
                if (role == null && System.currentTimeMillis() - connectedAt > authTimeoutMs) return;

                switch (opcode) {
                    case OP_CLOSE -> {
                        return;
                    }
                    case OP_PING -> enqueue("pong", new Frame(OP_PONG, payload));
                    case OP_PONG -> {
                        // Lebenszeichen
                    }
                    case OP_TEXT, OP_CONTINUATION -> {
                        if ((opcode == OP_TEXT) == inMessage) return;
                        message.write(payload);
                        inMessage = !fin;
                        if (fin) {
                            String text = message.toString(StandardCharsets.UTF_8);
                            message.reset();
                            listener.onMessage(this, text);
                        }
                    }
                    default -> {
                        return;
                    }
                }
            }
        }

        private void writeLoop() {
            try {
                OutputStream out = socket.getOutputStream();
                long lastPing = System.currentTimeMillis();
                while (!closed) {
                    Frame frame = null;
                    synchronized (queue) {
                        if (queue.isEmpty()) queue.wait(1000);
                        var it = queue.values().iterator();
                        if (it.hasNext()) {
                            frame = it.next();
                            it.remove();
                        }
                    }
                    if (frame != null) {
                        writeFrame(out, frame);
                        if (frame.opcode() == OP_CLOSE) return;
                    }
                    if (System.currentTimeMillis() - lastPing >= PING_INTERVAL_MS) {
                        lastPing = System.currentTimeMillis();
                        writeFrame(out, new Frame(OP_PING, new byte[0]));
                    }
                }
            } catch (IOException e) {
                close();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private void writeFrame(OutputStream out, Frame frame) throws IOException {
            int length = frame.payload().length;
            ByteArrayOutputStream buffer = new ByteArrayOutputStream(length + 10);
            buffer.write(0x80 | frame.opcode());
            if (length < 126) {
                buffer.write(length);
            } else if (length < 65536) {
                buffer.write(126);
                buffer.write(length >>> 8);
                buffer.write(length);
            } else {
                buffer.write(127);
                for (int shift = 56; shift >= 0; shift -= 8) buffer.write((int) ((long) length >>> shift));
            }
            buffer.write(frame.payload());
            out.write(buffer.toByteArray());
            out.flush();
        }
    }
}
