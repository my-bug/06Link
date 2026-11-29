// Vehicle-state data channel framing based on Tarmac's VideoSettingsChannel. See NOTICE.md.
package com.shilapi.xcertplay;

import android.util.Log;
import com.shilapi.xcertplay.airplay.CarPlayMediaEngineKt;
import com.shilapi.xcertplay.airplay.ControlCipher;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Decrypts the negotiated peer's records, then passes complete package bodies to the climate model. */
final class E01ClimateLane implements Closeable, Runnable {
    private static final int HEADER = 32;
    private static final int LIMIT = 8 * 1024 * 1024;
    private final E01ClimateWire owner;
    final boolean high;
    final long id;
    final Object connectionId;
    private final ControlCipher cipher;
    private final InetAddress peer;
    private final ServerSocket server;
    private final Object writes = new Object();
    private volatile Socket socket;
    private volatile boolean closed;

    E01ClimateLane(E01ClimateWire owner, boolean high, long id, Object connection, ControlCipher cipher,
                   InetAddress peer, InetAddress local) throws IOException {
        this.owner = owner;
        this.high = high;
        this.id = id;
        this.connectionId = connection == null ? null : CarPlayMediaEngineKt.unsignedPlistInteger(connection);
        this.cipher = cipher;
        this.peer = peer;
        server = new ServerSocket(0, 1, local);
    }

    int port() { return server.getLocalPort(); }
    boolean connected() { return socket != null && !closed; }

    void start() {
        Thread reader = new Thread(this, high ? "06Link-climate-high" : "06Link-climate");
        reader.setDaemon(true);
        reader.start();
    }

    public void run() {
        try {
            while (!closed) {
                Socket candidate = server.accept();
                if (!peer.equals(candidate.getInetAddress())) {
                    candidate.close();
                    continue;
                }
                synchronized (this) {
                    if (closed) { candidate.close(); return; }
                    socket = candidate;
                }
                server.close();
                readPackages(new DataInputStream(new Records(candidate.getInputStream(), cipher)));
                break;
            }
        } catch (Exception error) {
            if (!closed) Log.w("06LinkClimate", "空调数据通道结束", error);
        } finally {
            close();
        }
    }

    private void readPackages(DataInputStream input) throws IOException {
        byte[] header = new byte[HEADER];
        while (!closed) {
            input.readFully(header);
            int size = ByteBuffer.wrap(header).getInt();
            if (size < HEADER || size > LIMIT) throw new IOException("Invalid vehicle-state package length");
            byte[] body = new byte[size - HEADER];
            input.readFully(body);
            String type = new String(header, 4, 4, StandardCharsets.US_ASCII);
            if ("sync".equals(type)) {
                byte[] reply = header(HEADER, "rply");
                System.arraycopy(header, 20, reply, 20, 8);
                if (!write(reply)) return;
            }
            if (body.length > 0 && !"rply".equals(type)) owner.received(this, body);
        }
    }

    boolean send(byte[] body) {
        if (!connected() || body.length > LIMIT - HEADER) return false;
        byte[] packet = header(HEADER + body.length, "asyn");
        System.arraycopy("cmnd".getBytes(StandardCharsets.US_ASCII), 0, packet, 16, 4);
        System.arraycopy(body, 0, packet, HEADER, body.length);
        return write(packet);
    }

    private static byte[] header(int size, String kind) {
        byte[] packet = new byte[size];
        ByteBuffer.wrap(packet).putInt(size).put(kind.getBytes(StandardCharsets.US_ASCII));
        return packet;
    }

    private boolean write(byte[] packet) {
        synchronized (writes) {
            if (!connected()) return false;
            try {
                OutputStream output = socket.getOutputStream();
                for (int i = 0; i < packet.length; i += 1024) {
                    byte[] chunk = Arrays.copyOfRange(packet, i, Math.min(i + 1024, packet.length));
                    output.write(cipher.encrypt(chunk));
                }
                output.flush();
                return true;
            } catch (Exception e) {
                close();
                return false;
            }
        }
    }

    public void close() {
        Socket connected;
        synchronized (this) {
            if (closed) return;
            closed = true;
            connected = socket;
        }
        try { server.close(); } catch (IOException ignored) {}
        if (connected != null) try { connected.close(); } catch (IOException ignored) {}
        owner.ended(this);
    }

    private static final class Records extends InputStream {
        private final DataInputStream input;
        private final ControlCipher cipher;
        private byte[] current = new byte[0];
        private int at;

        Records(InputStream input, ControlCipher cipher) {
            this.input = new DataInputStream(input);
            this.cipher = cipher;
        }

        private void next() throws IOException {
            int lo = input.readUnsignedByte();
            int hi = input.readUnsignedByte();
            int size = lo | (hi << 8);
            if (size == 0) throw new IOException("Empty vehicle-state record");
            byte[] record = new byte[2 + size + 16];
            record[0] = (byte) lo;
            record[1] = (byte) hi;
            input.readFully(record, 2, size + 16);
            current = cipher.decrypt(record).getData();
            if (current.length != size) throw new IOException("Incomplete vehicle-state record");
            at = 0;
        }

        public int read() throws IOException {
            if (at == current.length) next();
            return current[at++] & 255;
        }

        public int read(byte[] data, int offset, int length) throws IOException {
            if (length == 0) return 0;
            if (at == current.length) next();
            int count = Math.min(length, current.length - at);
            System.arraycopy(current, at, data, offset, count);
            at += count;
            return count;
        }
    }
}
