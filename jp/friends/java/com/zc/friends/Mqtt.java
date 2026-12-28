package com.zc.friends;

import java.io.*;
import java.net.*;

/** Just enough MQTT 3.1.1: connect, publish a retained message, fetch a retained message. */
final class Mqtt implements Closeable {
    private final Socket sock = new Socket();
    private final DataInputStream in;
    private final OutputStream out;

    Mqtt(String host, int port, String clientId) throws IOException {
        sock.connect(new InetSocketAddress(host, port), 8000);
        sock.setSoTimeout(12000);
        in = new DataInputStream(new BufferedInputStream(sock.getInputStream()));
        out = sock.getOutputStream();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        str(b, "MQTT"); b.write(4); b.write(2); b.write(0); b.write(60); str(b, clientId);
        send(0x10, b.toByteArray());
        Packet p = read();
        if ((p.type >> 4) != 2 || p.body.length < 2 || p.body[1] != 0) throw new IOException("relay refused the connection");
    }

    void publishRetained(String topic, byte[] payload) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        str(b, topic); b.write(0); b.write(1); b.write(payload);
        send(0x33, b.toByteArray());               // PUBLISH, QoS 1, retain
        while ((read().type >> 4) != 4) { }        // PUBACK
    }

    /** Returns the retained message on the topic, or null if there is none. */
    byte[] fetch(String topic) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(0); b.write(2); str(b, topic); b.write(0);
        send(0x82, b.toByteArray());
        sock.setSoTimeout(8000);
        try {
            while (true) {
                Packet p = read();
                if ((p.type >> 4) != 3) continue;
                int tl = ((p.body[0] & 255) << 8) | (p.body[1] & 255);
                int start = 2 + tl + (((p.type >> 1) & 3) > 0 ? 2 : 0);
                byte[] r = new byte[p.body.length - start];
                System.arraycopy(p.body, start, r, 0, r.length);
                return r;
            }
        } catch (SocketTimeoutException e) {
            return null;
        }
    }

    public void close() {
        try { send(0xE0, new byte[0]); } catch (IOException ignored) { }
        try { sock.close(); } catch (IOException ignored) { }
    }

    private static final class Packet {
        int type; byte[] body;
    }

    private Packet read() throws IOException {
        Packet p = new Packet();
        p.type = in.readUnsignedByte();
        int len = 0, shift = 0, c;
        do {
            c = in.readUnsignedByte();
            len |= (c & 127) << shift;
            shift += 7;
        } while ((c & 128) != 0 && shift < 28);
        if (len > 1000000) throw new IOException("message too large");
        p.body = new byte[len];
        in.readFully(p.body);
        return p;
    }

    private void send(int type, byte[] body) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(type);
        int len = body.length;
        do {
            int c = len & 127;
            len >>= 7;
            b.write(len > 0 ? c | 128 : c);
        } while (len > 0);
        b.write(body);
        out.write(b.toByteArray());
        out.flush();
    }

    private static void str(ByteArrayOutputStream b, String s) throws IOException {
        byte[] x = s.getBytes("UTF-8");
        b.write(x.length >> 8); b.write(x.length & 255); b.write(x);
    }
}
