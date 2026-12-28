package com.zc.friends;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.text.InputFilter;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.io.*;
import java.util.*;

/** The "Friends" button shown over the game, and the background sharing of your cafe. */
public final class Friends {
    private static Activity activity;
    private static SharedPreferences prefs;
    private static volatile long sharedStamp = 0;
    private static volatile long sharedTime = 0;
    private static volatile boolean started = false;

    public static void attach(Activity a) {
        try {
            activity = a;
            prefs = a.getSharedPreferences("zcfriends", Context.MODE_PRIVATE);
            if (prefs.getString("code", null) == null) prefs.edit().putString("code", Relay.newCode()).commit();
            Button b = new Button(a);
            b.setText("Friends");
            b.setAlpha(0.75f);
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { menu(); }
            });
            FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.RIGHT | Gravity.CENTER_VERTICAL);
            a.addContentView(b, p);
            if (!started) { started = true; watch(); }
        } catch (Throwable t) {
            Log.e("zcfriends", "attach failed", t);
        }
    }

    private static File file(String name) { return new File(activity.getFilesDir(), name); }

    private static String myCode() { return prefs.getString("code", null); }

    private static String myName() { return prefs.getString("name", "A friend"); }

    /** Sends the cafe whenever the game has saved a new one (at most twice a minute). */
    private static void watch() {
        Thread t = new Thread() {
            public void run() {
                while (true) {
                    try {
                        File f = file("share.dat");
                        long stamp = f.lastModified();
                        if (f.exists() && stamp != sharedStamp && System.currentTimeMillis() - sharedTime > 30000) share();
                        Thread.sleep(5000);
                    } catch (Throwable e) {
                        Log.w("zcfriends", "share failed", e);
                        sharedTime = System.currentTimeMillis();
                    }
                }
            }
        };
        t.setDaemon(true);
        t.start();
    }

    private static synchronized void share() throws Exception {
        File f = file("share.dat");
        long stamp = f.lastModified();
        sharedTime = System.currentTimeMillis();
        Relay.publish(myCode(), myName(), read(f));
        sharedStamp = stamp;
    }

    private static byte[] read(File f) throws IOException {
        byte[] b = new byte[(int) f.length()];
        DataInputStream in = new DataInputStream(new FileInputStream(f));
        try { in.readFully(b); } finally { in.close(); }
        return b;
    }

    private static void write(File f, byte[] b) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        FileOutputStream out = new FileOutputStream(tmp);
        try { out.write(b); } finally { out.close(); }
        if (!tmp.renameTo(f)) throw new IOException("could not save");
    }

    private static void say(final String text) {
        activity.runOnUiThread(new Runnable() {
            public void run() { Toast.makeText(activity, text, Toast.LENGTH_LONG).show(); }
        });
    }

    /* friends list: code -> name */
    private static List<String[]> friends() {
        List<String[]> l = new ArrayList<String[]>();
        for (String line : prefs.getString("friends", "").split("\n")) {
            int i = line.indexOf('|');
            if (i > 0) l.add(new String[]{line.substring(0, i), line.substring(i + 1)});
        }
        return l;
    }

    private static void saveFriends(List<String[]> l) {
        StringBuilder s = new StringBuilder();
        for (String[] f : l) s.append(f[0]).append('|').append(f[1].replace('\n', ' ')).append('\n');
        prefs.edit().putString("friends", s.toString()).commit();
    }

    private static void menu() {
        final List<String[]> l = friends();
        final List<String> items = new ArrayList<String>();
        for (String[] f : l) items.add("Visit " + f[1]);
        items.add("Add a friend");
        items.add("My friend code");
        items.add("Change my name");
        items.add("Share my cafe now");
        items.add("Back up my game");
        items.add("Restore a backup");
        if (!l.isEmpty()) items.add("Remove a friend");
        new AlertDialog.Builder(activity).setTitle("Friends")
                .setItems(items.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        if (w < l.size()) { visit(l.get(w)); return; }
                        String s = items.get(w);
                        if (s.startsWith("Add")) add();
                        else if (s.startsWith("My")) showCode();
                        else if (s.startsWith("Change")) rename();
                        else if (s.startsWith("Share")) shareNow();
                        else if (s.startsWith("Back")) Backup.backup(activity);
                        else if (s.startsWith("Restore")) Backup.restore(activity);
                        else remove();
                    }
                }).setNegativeButton("Close", null).show();
    }

    private static void visit(final String[] f) {
        say("Getting " + f[1] + "'s cafe...");
        new Thread() {
            public void run() {
                try {
                    Relay.Cafe c = Relay.fetch(f[0]);
                    if (c == null) { say("No cafe found. Ask " + f[1] + " to open the game and use Share my cafe now."); return; }
                    write(file("visit.dat"), c.data);
                    long mins = Math.max(0, (System.currentTimeMillis() - c.sharedAt) / 60000);
                    String age = mins < 60 ? mins + " min ago" : mins < 2880 ? mins / 60 + " hours ago" : mins / 1440 + " days ago";
                    say(c.name + "'s cafe is ready (shared " + age + "). Now tap the random cafe on the map.");
                } catch (Throwable e) {
                    Log.w("zcfriends", "visit failed", e);
                    say("Could not get the cafe. Check the internet connection and try again.");
                }
            }
        }.start();
    }

    private static EditText field(String hint, int max) {
        EditText e = new EditText(activity);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        return e;
    }

    private static void add() {
        final EditText code = field("Friend code", 24);
        final EditText name = field("Their name", 20);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(code);
        box.addView(name);
        new AlertDialog.Builder(activity).setTitle("Add a friend").setView(box)
                .setPositiveButton("Add", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String c = Relay.clean(code.getText().toString());
                        if (c == null) { say("That code is not right. It has 16 letters and numbers."); return; }
                        String n = name.getText().toString().trim();
                        if (n.length() == 0) n = "Friend " + (friends().size() + 1);
                        List<String[]> l = friends();
                        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i)[0].equals(c)) l.remove(i);
                        l.add(new String[]{c, n});
                        saveFriends(l);
                        say(n + " added.");
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    private static void showCode() {
        final String code = Relay.pretty(myCode());
        new AlertDialog.Builder(activity).setTitle("My friend code").setMessage(code)
                .setPositiveButton("Copy", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        ClipboardManager m = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                        m.setPrimaryClip(ClipData.newPlainText("friend code", code));
                        say("Code copied.");
                    }
                }).setNegativeButton("Close", null).show();
    }

    private static void rename() {
        final EditText name = field("Name your friends will see", 20);
        name.setText(prefs.getString("name", ""));
        new AlertDialog.Builder(activity).setTitle("My name").setView(name)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String n = name.getText().toString().trim();
                        if (n.length() > 0) { prefs.edit().putString("name", n).commit(); sharedStamp = 0; }
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    private static void shareNow() {
        if (!file("share.dat").exists()) { say("Nothing to share yet. Go to your cafe, then tap ZC and OK to save."); return; }
        say("Sharing your cafe...");
        new Thread() {
            public void run() {
                try {
                    share();
                    say("Your cafe is shared.");
                } catch (Throwable e) {
                    Log.w("zcfriends", "share failed", e);
                    say("Could not share. Check the internet connection and try again.");
                }
            }
        }.start();
    }

    private static void remove() {
        final List<String[]> l = friends();
        String[] names = new String[l.size()];
        for (int i = 0; i < names.length; i++) names[i] = l.get(i)[1];
        new AlertDialog.Builder(activity).setTitle("Remove which friend?")
                .setItems(names, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        l.remove(w);
                        saveFriends(l);
                    }
                }).setNegativeButton("Cancel", null).show();
    }
}
