package com.xprint.fis;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.UUID;

/** Bir Xprinter yazıcının tüm ayarları. */
public class PrinterConfig {
    public String id = UUID.randomUUID().toString().substring(0, 8);
    public String name = "Xprinter";
    public String ip = "";
    public int port = 9100;
    public int paperMm = 80;          // 58 veya 80
    public int cols = 48;             // satır başına karakter
    public boolean imageMode = true;  // metni resim olarak bas
    public boolean bold = false;
    public int codepage = 13;         // ESC t n  (13 = PC857 Türkçe)
    public boolean disableKanji = true;
    public int threshold = 150;       // 0-255, siyah/beyaz eşiği
    public boolean dither = false;
    public int feedLines = 4;
    public boolean cut = true;
    public boolean openDrawer = false;
    public boolean beep = false;

    /** Yazdırılabilir genişlik (nokta, 203 dpi). 58mm=384, 80mm=576 */
    public int widthDots() {
        return paperMm == 58 ? 384 : 576;
    }

    public static int defaultCols(int paperMm) {
        return paperMm == 58 ? 32 : 48;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id); o.put("name", name); o.put("ip", ip); o.put("port", port);
            o.put("paperMm", paperMm); o.put("cols", cols); o.put("imageMode", imageMode);
            o.put("bold", bold); o.put("codepage", codepage); o.put("disableKanji", disableKanji);
            o.put("threshold", threshold); o.put("dither", dither); o.put("feedLines", feedLines);
            o.put("cut", cut); o.put("openDrawer", openDrawer); o.put("beep", beep);
        } catch (JSONException ignored) { }
        return o;
    }

    public static PrinterConfig fromJson(JSONObject o) {
        PrinterConfig c = new PrinterConfig();
        c.id = o.optString("id", c.id);
        c.name = o.optString("name", c.name);
        c.ip = o.optString("ip", "");
        c.port = o.optInt("port", 9100);
        c.paperMm = o.optInt("paperMm", 80);
        c.cols = o.optInt("cols", defaultCols(c.paperMm));
        c.imageMode = o.optBoolean("imageMode", true);
        c.bold = o.optBoolean("bold", false);
        c.codepage = o.optInt("codepage", 13);
        c.disableKanji = o.optBoolean("disableKanji", true);
        c.threshold = o.optInt("threshold", 150);
        c.dither = o.optBoolean("dither", false);
        c.feedLines = o.optInt("feedLines", 4);
        c.cut = o.optBoolean("cut", true);
        c.openDrawer = o.optBoolean("openDrawer", false);
        c.beep = o.optBoolean("beep", false);
        return c;
    }

    public String summary() {
        return ip + ":" + port + " · " + paperMm + " mm" + (imageMode ? " · resim modu" : " · metin modu");
    }
}
