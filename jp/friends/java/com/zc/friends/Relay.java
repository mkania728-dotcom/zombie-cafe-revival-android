package com.zc.friends;

import java.io.*;
import java.security.*;
import java.util.zip.*;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Friend codes and the encrypted cafe messages kept on free public relays. */
final class Relay {
    static String[][] SERVERS = { {"broker.hivemq.com", "1883"}, {"broker.emqx.io", "1883"} };
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int VERSION = 1;

    static String newCode() {
        SecureRandom r = new SecureRandom();
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 16; i++) s.append(ALPHABET.charAt(r.nextInt(ALPHABET.length())));
        return s.toString();
    }

    /** Accepts what a person might type; returns the 16-character code or null. */
    static String clean(String typed) {
        StringBuilder s = new StringBuilder();
        for (char c : typed.toUpperCase(java.util.Locale.ROOT).toCharArray())
            if (ALPHABET.indexOf(c) >= 0) s.append(c);
            else if (c != '-' && c != ' ' && c != '\n') return null;
        return s.length() == 16 ? s.toString() : null;
    }

    static String pretty(String code) {
        return code.substring(0, 4) + "-" + code.substring(4, 8) + "-" + code.substring(8, 12) + "-" + code.substring(12);
    }

    static final class Cafe {
        String name; long sharedAt; byte[] data;
    }

    static int publish(String code, String name, byte[] data) throws Exception {
        byte[] msg = seal(code, name, data);
        int ok = 0;
        Exception last = null;
        for (String[] s : SERVERS) {
            try (Mqtt m = new Mqtt(s[0], Integer.parseInt(s[1]), "zc" + newCode())) {
                m.publishRetained(topic(code), msg);
                ok++;
            } catch (Exception e) { last = e; }
        }
        if (ok == 0 && last != null) throw last;
        return ok;
    }

    /** Newest copy found on any relay, or null if none has one. */
    static Cafe fetch(String code) throws Exception {
        Cafe best = null;
        Exception last = null;
        int reached = 0;
        for (String[] s : SERVERS) {
            try (Mqtt m = new Mqtt(s[0], Integer.parseInt(s[1]), "zc" + newCode())) {
                byte[] msg = m.fetch(topic(code));
                reached++;
                if (msg == null || msg.length == 0) continue;
                Cafe c = open(code, msg);
                if (best == null || c.sharedAt > best.sharedAt) best = c;
            } catch (Exception e) { last = e; }
        }
        if (reached == 0 && last != null) throw last;
        return best;
    }

    private static byte[] hash(String label, String code) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest((label + ":" + code).getBytes("UTF-8"));
    }

    static String topic(String code) throws Exception {
        StringBuilder s = new StringBuilder("zcfr1/");
        byte[] h = hash("topic", code);
        for (int i = 0; i < 16; i++) s.append(String.format("%02x", h[i] & 255));
        return s.toString();
    }

    private static Cipher cipher(int mode, String code, byte[] iv) throws Exception {
        byte[] key = new byte[16];
        System.arraycopy(hash("key", code), 0, key, 0, 16);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        return c;
    }

    static byte[] seal(String code, String name, byte[] data) throws Exception {
        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(new GZIPOutputStream(plain));
        d.writeUTF(name);
        d.writeLong(System.currentTimeMillis());
        d.writeInt(data.length);
        d.write(data);
        d.close();
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        msg.write(VERSION);
        msg.write(iv);
        msg.write(cipher(Cipher.ENCRYPT_MODE, code, iv).doFinal(plain.toByteArray()));
        return msg.toByteArray();
    }

    static Cafe open(String code, byte[] msg) throws Exception {
        if (msg.length < 30 || msg[0] != VERSION) throw new IOException("unknown message");
        byte[] iv = new byte[12];
        System.arraycopy(msg, 1, iv, 0, 12);
        byte[] plain = cipher(Cipher.DECRYPT_MODE, code, iv).doFinal(msg, 13, msg.length - 13);
        DataInputStream d = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(plain)));
        Cafe c = new Cafe();
        c.name = d.readUTF();
        c.sharedAt = d.readLong();
        int n = d.readInt();
        if (n <= 0 || n >= 262144) throw new IOException("bad cafe size");
        c.data = new byte[n];
        d.readFully(c.data);
        return c;
    }
}
