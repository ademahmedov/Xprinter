package com.xprint.fis;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/** Yazıcı listesini SharedPreferences içinde JSON olarak saklar. */
public class PrinterStore {
    private static final String PREFS = "xprint_prefs";
    private static final String KEY = "printers";

    private final SharedPreferences sp;

    public PrinterStore(Context ctx) {
        sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public synchronized List<PrinterConfig> all() {
        List<PrinterConfig> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString(KEY, "[]"));
            for (int i = 0; i < arr.length(); i++) list.add(PrinterConfig.fromJson(arr.getJSONObject(i)));
        } catch (Exception ignored) { }
        return list;
    }

    public synchronized PrinterConfig get(String id) {
        if (id == null) return null;
        for (PrinterConfig c : all()) if (c.id.equals(id)) return c;
        return null;
    }

    /** Android yazdırma sistemine verilen sabit kimlik: "ip:port" */
    public static String key(PrinterConfig c) {
        return c.ip.trim() + ":" + c.port;
    }

    public synchronized PrinterConfig findByKey(String key) {
        if (key == null) return null;
        for (PrinterConfig c : all()) if (key(c).equals(key)) return c;
        return get(key); // eski sürümlerden kalan kimlikler
    }

    public synchronized PrinterConfig findByName(String name) {
        if (name == null) return null;
        for (PrinterConfig c : all()) if (c.name.equalsIgnoreCase(name)) return c;
        return null;
    }

    public synchronized void save(PrinterConfig cfg) {
        List<PrinterConfig> list = all();
        boolean found = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(cfg.id)) { list.set(i, cfg); found = true; }
        }
        if (!found) list.add(cfg);
        write(list);
    }

    public synchronized void delete(String id) {
        List<PrinterConfig> list = all();
        List<PrinterConfig> keep = new ArrayList<>();
        for (PrinterConfig c : list) if (!c.id.equals(id)) keep.add(c);
        write(keep);
    }

    private void write(List<PrinterConfig> list) {
        JSONArray arr = new JSONArray();
        for (PrinterConfig c : list) arr.put(c.toJson());
        sp.edit().putString(KEY, arr.toString()).apply();
    }
}
