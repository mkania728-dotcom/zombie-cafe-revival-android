package com.zc.friends;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Fragment;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.util.Log;
import android.widget.Toast;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.zip.*;

/**
 * Backs the save up to one file and restores it. A restore is only staged while the game runs;
 * it is applied at the next start, before the game reads or writes anything.
 */
public final class Backup {
    private static final String TAG = "zcbackup";
    private static final String[] DIRS = {"files", "shared_prefs", "databases"};
    private static final String PENDING = "restore-pending.zip";
    private static final String SAVE = "files/playerCafe.caf";
    private static final long LIMIT = 200L * 1024 * 1024;
    private static final int SAVE_FILE = 7101, OPEN_FILE = 7102;

    private static File root(Context c) { return c.getFilesDir().getParentFile(); }

    public static void backup(final Activity a) {
        if (!new File(root(a), SAVE).exists()) { say(a, "There is no save yet. Tap ZC, then OK, to save first."); return; }
        new AlertDialog.Builder(a).setTitle("Back up your game")
                .setMessage("The backup holds your last save. If you changed anything since, cancel, tap ZC then OK, and come back.\n\n"
                        + "Keep the file somewhere off this device, such as Google Drive.")
                .setPositiveButton("Choose where", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                        i.putExtra(Intent.EXTRA_TITLE, "zombie-cafe-backup-"
                                + new SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(new Date()) + ".zip");
                        pick(a, i, "application/zip", SAVE_FILE);
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    public static void restore(final Activity a) {
        new AlertDialog.Builder(a).setTitle("Restore a backup")
                .setMessage("This replaces the cafe on this device with the one in the backup file.")
                .setPositiveButton("Choose file", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        // Some apps label zip files differently, so allow any file and check it afterwards.
                        pick(a, new Intent(Intent.ACTION_OPEN_DOCUMENT), "*/*", OPEN_FILE);
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    private static void pick(Activity a, Intent i, String type, int request) {
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(type);
        try {
            Picker p = (Picker) a.getFragmentManager().findFragmentByTag(TAG);
            if (p == null) {
                p = new Picker();
                a.getFragmentManager().beginTransaction().add(p, TAG).commit();
                a.getFragmentManager().executePendingTransactions();
            }
            p.startActivityForResult(i, request);
        } catch (ActivityNotFoundException e) {
            say(a, "This device has no file picker, so backup is not available.");
        }
    }

    /** Invisible helper that receives the file picker's answer. */
    public static final class Picker extends Fragment {
        @Override
        public void onActivityResult(final int request, int result, final Intent data) {
            final Activity a = getActivity();
            if (result != Activity.RESULT_OK || data == null || data.getData() == null || a == null) return;
            new Thread() {
                public void run() {
                    if (request == SAVE_FILE) {
                        try {
                            OutputStream out = a.getContentResolver().openOutputStream(data.getData());
                            try { zip(root(a), out); } finally { out.close(); }
                            say(a, "Backup saved.");
                        } catch (Throwable e) {
                            Log.w(TAG, "backup failed", e);
                            say(a, "Backup failed. Try saving it somewhere else.");
                        }
                    } else if (request == OPEN_FILE) {
                        try {
                            InputStream in = a.getContentResolver().openInputStream(data.getData());
                            try { stage(root(a), in); } finally { in.close(); }
                            finish(a);
                        } catch (Throwable e) {
                            Log.w(TAG, "restore failed", e);
                            say(a, "That file is not a Zombie Cafe backup. Nothing was changed.");
                        }
                    }
                }
            }.start();
        }
    }

    private static void finish(final Activity a) {
        a.runOnUiThread(new Runnable() {
            public void run() {
                new AlertDialog.Builder(a).setTitle("Backup loaded")
                        .setMessage("The game will now close. Open it again to finish.")
                        .setCancelable(false)
                        .setPositiveButton("Close game", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int w) {
                                a.finish();
                                android.os.Process.killProcess(android.os.Process.myPid());
                            }
                        }).show();
            }
        });
    }

    private static void say(final Activity a, final String text) {
        a.runOnUiThread(new Runnable() {
            public void run() { Toast.makeText(a, text, Toast.LENGTH_LONG).show(); }
        });
    }

    static void zip(File root, OutputStream to) throws IOException {
        ZipOutputStream out = new ZipOutputStream(to);
        for (String d : DIRS) add(out, new File(root, d), d);
        out.finish();
        out.flush();
    }

    private static void add(ZipOutputStream out, File f, String name) throws IOException {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) for (File c : children) add(out, c, name + "/" + c.getName());
        } else if (f.isFile() && !name.endsWith(".tmp") && !name.equals("files/visit.dat")) {
            out.putNextEntry(new ZipEntry(name));
            InputStream in = new FileInputStream(f);
            try { copy(in, out, LIMIT); } finally { in.close(); }
            out.closeEntry();
        }
    }

    private static long copy(InputStream in, OutputStream out, long limit) throws IOException {
        byte[] buf = new byte[65536];
        long total = 0;
        for (int n; (n = in.read(buf)) != -1; ) {
            total += n;
            if (total > limit) throw new IOException("too large");
            out.write(buf, 0, n);
        }
        return total;
    }

    private static boolean allowed(String name) {
        if (name.contains("..") || name.contains("\\")) return false;
        for (String d : DIRS) if (name.startsWith(d + "/")) return true;
        return false;
    }

    /** Copies the chosen file next to the save and checks every entry before accepting it. */
    static void stage(File root, InputStream from) throws IOException {
        File tmp = new File(root, PENDING + ".tmp");
        try {
            OutputStream out = new FileOutputStream(tmp);
            try { copy(from, out, LIMIT); } finally { out.close(); }
            ZipFile z = new ZipFile(tmp);
            try {
                long total = 0;
                for (Enumeration<? extends ZipEntry> all = z.entries(); all.hasMoreElements(); ) {
                    ZipEntry e = all.nextElement();
                    if (!allowed(e.getName())) throw new IOException("unexpected entry " + e.getName());
                    InputStream in = z.getInputStream(e);
                    try {
                        total += copy(in, new OutputStream() {
                            public void write(int b) {}
                            public void write(byte[] b, int o, int n) {}
                        }, LIMIT - total);
                    } finally { in.close(); }
                }
                if (z.getEntry(SAVE) == null) throw new IOException("no save inside");
            } finally {
                z.close();
            }
            if (!tmp.renameTo(new File(root, PENDING))) throw new IOException("could not stage");
        } finally {
            tmp.delete();
        }
    }

    /** Called first thing when the game starts. */
    public static void applyPending(Context c) {
        try {
            apply(root(c));
        } catch (Throwable e) {
            Log.e(TAG, "could not apply restore", e);
        }
    }

    static void apply(File root) throws IOException {
        File pending = new File(root, PENDING);
        if (!pending.exists()) return;
        // Keep what is about to be replaced.
        File old = new File(root, "before-restore.zip");
        OutputStream keep = new FileOutputStream(old);
        try { zip(root, keep); } finally { keep.close(); }
        try {
            unzip(root, pending);
            new File(root, "files/share.dat").delete();
        } catch (IOException e) {
            unzip(root, old);
            throw e;
        } finally {
            pending.delete();
        }
    }

    private static void unzip(File root, File zip) throws IOException {
        ZipFile z = new ZipFile(zip);
        try {
            for (Enumeration<? extends ZipEntry> all = z.entries(); all.hasMoreElements(); ) {
                ZipEntry e = all.nextElement();
                if (e.isDirectory() || !allowed(e.getName())) continue;
                File f = new File(root, e.getName());
                f.getParentFile().mkdirs();
                File tmp = new File(f.getPath() + ".tmp");
                InputStream in = z.getInputStream(e);
                try {
                    OutputStream out = new FileOutputStream(tmp);
                    try { copy(in, out, LIMIT); } finally { out.close(); }
                } finally { in.close(); }
                if (!tmp.renameTo(f)) throw new IOException("could not write " + f);
                // A leftover Android backup copy would override the restored preferences.
                new File(f.getPath() + ".bak").delete();
            }
        } finally {
            z.close();
        }
    }
}
