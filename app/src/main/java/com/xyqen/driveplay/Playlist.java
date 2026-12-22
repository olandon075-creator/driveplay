package com.xyqen.driveplay;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

public final class Playlist {
    public static final class Item {
        public String uri;
        public String title;
        public long durationMs;
        public long resumeMs;
        public Item(String uri, String title) { this.uri = uri; this.title = title; }
    }

    private static final String PREFS = "driveplay";
    private static final String KEY = "playlist_v1";
    private static List<Item> cache;

    private Playlist() {}

    public static synchronized List<Item> load(Context ctx) {
        if (cache != null) return cache;
        cache = new ArrayList<>();
        try {
            String raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]");
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Item it = new Item(o.optString("uri"), o.optString("title", "Video"));
                it.durationMs = o.optLong("dur", 0);
                it.resumeMs = o.optLong("resume", 0);
                if (!it.uri.isEmpty()) cache.add(it);
            }
        } catch (Exception ignored) {}
        return cache;
    }

    public static synchronized void save(Context ctx) {
        if (cache == null) return;
        try {
            JSONArray arr = new JSONArray();
            for (Item it : cache) {
                JSONObject o = new JSONObject();
                o.put("uri", it.uri);
                o.put("title", it.title);
                o.put("dur", it.durationMs);
                o.put("resume", it.resumeMs);
                arr.put(o);
            }
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY, arr.toString()).apply();
        } catch (Exception ignored) {}
    }

    public static synchronized boolean add(Context ctx, Item item) {
        List<Item> list = load(ctx);
        for (Item it : list) if (it.uri.equals(item.uri)) return false;
        list.add(item);
        save(ctx);
        return true;
    }

    public static synchronized void remove(Context ctx, int index) {
        List<Item> list = load(ctx);
        if (index >= 0 && index < list.size()) { list.remove(index); save(ctx); }
    }

    public static String fmtTime(long ms) {
        if (ms <= 0) return "--:--";
        long s = ms / 1000;
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        if (h > 0) return String.format("%d:%02d:%02d", h, m, sec);
        return String.format("%d:%02d", m, sec);
    }

    public static String cleanTitle(String name) {
        if (name == null || name.isEmpty()) return "Video";
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        return name.replace('_', ' ').replace('-', ' ').trim();
    }
}
