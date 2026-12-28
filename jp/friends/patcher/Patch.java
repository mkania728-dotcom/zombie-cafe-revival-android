import com.android.apksig.ApkSigner;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.zip.*;

/** Turns the public JP v0.1 APK into the friend-play build. */
public class Patch {
    static final String INPUT_SHA = "8a9a77163bc571b77899e254103ccb373155ec29fe76899e7d1bf254b78a1e07";

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.out.println("usage: java -jar patcher.jar <v0.1.apk> <debug.keystore> <out.apk>");
            System.exit(2);
        }
        byte[] apk = Files.readAllBytes(Paths.get(args[0]));
        StringBuilder sha = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(apk)) sha.append(String.format("%02x", b));
        if (!sha.toString().equals(INPUT_SHA)) {
            System.out.println("Wrong file. This patch needs the unmodified Zombie Cafe JP v0.1 APK.");
            System.exit(1);
        }

        Path work = Files.createTempDirectory("zcpatch");
        Path tree = work.resolve("apk");
        File rebuilt = work.resolve("rebuilt.apk").toFile();
        File unsigned = work.resolve("unsigned.apk").toFile();
        Path here = Paths.get(Patch.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParent();
        String apktool = here.resolve("apktool.jar").toString();

        run("-jar", apktool, "d", "-r", "-f", "-o", tree.toString(), args[0]);
        patchFiles(tree.resolve("smali"), new String(resource("smali.patch"), "UTF-8"));
        Path lib = tree.resolve("lib/armeabi/libZombieCafeAndroid.so");
        Files.write(lib, apply(Files.readAllBytes(lib), resource("lib.delta")));
        slowerRating(tree.resolve("assets/data/constants.bin.mid"));
        run("-jar", apktool, "b", "-f", "-o", rebuilt.getPath(), tree.toString());

        try (ZipFile in = new ZipFile(rebuilt);
             CountingStream count = new CountingStream(new FileOutputStream(unsigned));
             ZipOutputStream out = new ZipOutputStream(count)) {
            for (ZipEntry e : Collections.list(in.entries())) {
                if (e.getName().startsWith("META-INF/")) continue;
                put(out, count, e.getName(), in.getInputStream(e).readAllBytes(), e.getMethod() == ZipEntry.STORED);
            }
            put(out, count, "classes2.dex", resource("classes2.dex"), false);
        }

        KeyStore ks = KeyStore.getInstance(new File(args[1]), "zombiecafe".toCharArray());
        ApkSigner.SignerConfig signer = new ApkSigner.SignerConfig.Builder("ALIAS_NA",
                (PrivateKey) ks.getKey("alias_name", "zombiecafe".toCharArray()),
                Collections.singletonList((X509Certificate) ks.getCertificate("alias_name"))).build();
        new ApkSigner.Builder(Collections.singletonList(signer))
                .setInputApk(unsigned).setOutputApk(new File(args[2])).build().sign();
        try (java.util.stream.Stream<Path> files = Files.walk(work)) {
            files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
        System.out.println("Done: " + args[2]);
    }

    /** Cafe rating gain per customer served: 0.005 becomes 0.0025. */
    static void slowerRating(Path file) throws IOException {
        byte[] c = Files.readAllBytes(file);
        byte[] old = {0x0a, (byte) 0xd7, (byte) 0xa3, 0x3b};
        if (!Arrays.equals(Arrays.copyOfRange(c, 1073, 1077), old)) throw new IOException("unexpected rating value");
        c[1075] = 0x23;
        Files.write(file, c);
    }

    static void run(String... args) throws Exception {
        List<String> cmd = new ArrayList<>();
        cmd.add(Paths.get(System.getProperty("java.home"), "bin", "java").toString());
        cmd.addAll(Arrays.asList(args));
        if (new ProcessBuilder(cmd).inheritIO().start().waitFor() != 0) throw new IOException("apktool failed");
    }

    /** Applies a unified diff; every context and removed line must match exactly. */
    static void patchFiles(Path root, String diff) throws IOException {
        String[] d = diff.split("\n");
        int i = 0;
        while (i < d.length) {
            if (!d[i].startsWith("--- ")) { i++; continue; }
            String name = d[i + 1].substring(4).split("\t")[0];
            Path file = root.resolve(name.substring(name.indexOf('/') + 1));
            List<String> old = Files.exists(file) ? Files.readAllLines(file) : new ArrayList<>();
            List<String> out = new ArrayList<>();
            int at = 0;
            i += 2;
            while (i < d.length && d[i].startsWith("@@")) {
                String[] range = d[i++].split(" ")[1].substring(1).split(",");
                int oldCount = range.length > 1 ? Integer.parseInt(range[1]) : 1;
                int start = Integer.parseInt(range[0]) - (oldCount == 0 ? 0 : 1);
                while (at < start) out.add(old.get(at++));
                while (i < d.length && !d[i].startsWith("@@") && !d[i].startsWith("--- ") && !d[i].startsWith("diff ")) {
                    String line = d[i++];
                    if (line.startsWith("\\")) continue;
                    String text = line.isEmpty() ? "" : line.substring(1);
                    if (line.startsWith("+")) { out.add(text); continue; }
                    if (!old.get(at).equals(text)) throw new IOException("patch does not match: " + name);
                    at++;
                    if (!line.startsWith("-")) out.add(text);
                }
            }
            while (at < old.size()) out.add(old.get(at++));
            Files.createDirectories(file.getParent());
            Files.write(file, out);
        }
    }

    static byte[] resource(String name) throws IOException {
        try (InputStream in = Patch.class.getResourceAsStream("/data/" + name)) { return in.readAllBytes(); }
    }

    static byte[] apply(byte[] old, byte[] delta) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(delta));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int op; (op = in.read()) != -1; ) {
            if (op == 'C') { int at = in.readInt(); out.write(old, at, in.readInt()); }
            else { byte[] lit = new byte[in.readInt()]; in.readFully(lit); out.write(lit); }
        }
        return out.toByteArray();
    }

    /** Stored entries are aligned to 4 bytes, like zipalign. */
    static void put(ZipOutputStream out, CountingStream count, String name, byte[] data, boolean stored) throws IOException {
        ZipEntry e = new ZipEntry(name);
        e.setTime(0);
        if (stored) {
            CRC32 crc = new CRC32();
            crc.update(data);
            e.setMethod(ZipEntry.STORED);
            e.setSize(data.length);
            e.setCrc(crc.getValue());
            out.flush();
            e.setTime(315619200000L);
            e.setExtra(null);
            long start = count.n + 30 + name.getBytes("UTF-8").length;
            int pad = (int) ((4 - start % 4) % 4);
            if (pad != 0) e.setExtra(new byte[pad + 4]);
        } else {
            e.setTime(315619200000L);
        }
        out.putNextEntry(e);
        out.write(data);
        out.closeEntry();
    }

    static class CountingStream extends FilterOutputStream {
        long n;
        CountingStream(OutputStream o) { super(o); }
        @Override public void write(int b) throws IOException { out.write(b); n++; }
        @Override public void write(byte[] b, int off, int len) throws IOException { out.write(b, off, len); n += len; }
    }
}
