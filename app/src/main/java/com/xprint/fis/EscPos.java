package com.xprint.fis;

import android.graphics.Bitmap;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;

/** Xprinter uyumlu ESC/POS komutları ve resim (raster) dönüştürme. */
public final class EscPos {
    private EscPos() { }

    public static final byte[] INIT = {0x1B, 0x40};                 // ESC @
    public static final byte[] KANJI_OFF = {0x1C, 0x2E};            // FS .  (Çince modu kapat)
    public static final byte[] ALIGN_LEFT = {0x1B, 0x61, 0x00};
    public static final byte[] ALIGN_CENTER = {0x1B, 0x61, 0x01};
    public static final byte[] CUT = {0x1D, 0x56, 0x42, 0x00};      // GS V 66 0: besle + kes
    public static final byte[] DRAWER = {0x1B, 0x70, 0x00, 0x19, (byte) 0xFA}; // ESC p 0 25 250
    public static final byte[] BEEP = {0x1B, 0x42, 0x02, 0x02};     // ESC B n t (Xprinter buzzer)
    public static final byte[] STATUS_PRINTER = {0x10, 0x04, 0x01}; // DLE EOT 1
    public static final byte[] STATUS_PAPER = {0x10, 0x04, 0x04};   // DLE EOT 4

    /** Kod sayfası seçenekleri: {ESC t numarası, etiket, Java charset} */
    public static final Object[][] CODEPAGES = {
            {13, "PC857 – Türkçe", "IBM857"},
            {0, "PC437 – Standart (İngilizce)", "IBM437"},
            {16, "WPC1252 – Batı Avrupa", "windows-1252"},
            {17, "PC866 – Kiril", "IBM866"},
            {46, "WPC1251 – Kiril (Windows)", "windows-1251"},
            {2, "PC850 – Çok dilli", "IBM850"},
    };

    public static byte[] codepage(int n) {
        return new byte[]{0x1B, 0x74, (byte) n};
    }

    public static byte[] feed(int lines) {
        return new byte[]{0x1B, 0x64, (byte) Math.max(0, Math.min(255, lines))};
    }

    /**
     * Xprinter ağ kartının IP adresini değiştirme komutu (Xprinter SDK'daki setIP).
     * Deneysel: tüm modellerde desteklenmeyebilir; sonrasında yazıcıyı kapatıp açın.
     */
    public static byte[] xprinterSetIp(String ip) {
        String[] p = ip.trim().split("\\.");
        if (p.length != 4) throw new IllegalArgumentException("Geçersiz IP");
        byte[] cmd = {0x1F, 0x1B, 0x1F, (byte) 0x91, 0x00, 0x49, 0x50, 0, 0, 0, 0};
        for (int i = 0; i < 4; i++) {
            int v = Integer.parseInt(p[i]);
            if (v < 0 || v > 255) throw new IllegalArgumentException("Geçersiz IP");
            cmd[7 + i] = (byte) v;
        }
        return cmd;
    }

    public static String charsetFor(int codepage) {
        for (Object[] cp : CODEPAGES) if ((Integer) cp[0] == codepage) return (String) cp[2];
        return "IBM437";
    }

    /** Metni seçili kod sayfasına çevirir (metin modu). Desteklenmeyen harfler sadeleştirilir. */
    public static byte[] encodeText(String text, int codepage) {
        String t = text.replace("\r\n", "\n");
        Charset cs;
        try {
            cs = Charset.forName(charsetFor(codepage));
        } catch (Exception e) {
            cs = Charset.forName("US-ASCII");
            t = transliterate(t);
        }
        if (!cs.newEncoder().canEncode(t)) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < t.length(); i++) {
                String ch = String.valueOf(t.charAt(i));
                sb.append(cs.newEncoder().canEncode(ch) ? ch : transliterate(ch));
            }
            t = sb.toString();
        }
        return t.getBytes(cs);
    }

    private static String transliterate(String s) {
        return s.replace('ə', 'e').replace('Ə', 'E').replace('ğ', 'g').replace('Ğ', 'G')
                .replace('ş', 's').replace('Ş', 'S').replace('ı', 'i').replace('İ', 'I')
                .replace('ç', 'c').replace('Ç', 'C').replace('ö', 'o').replace('Ö', 'O')
                .replace('ü', 'u').replace('Ü', 'U').replace("₺", "TL").replace("₼", "AZN")
                .replace("€", "EUR");
    }

    /**
     * Bitmap'i GS v 0 raster komutlarına çevirir. Genişlik maxWidth'ten büyükse küçültülür,
     * üst/alt boşluklar kırpılır, 96 satırlık bantlar halinde gönderilir.
     */
    public static byte[] raster(Bitmap src, int maxWidth, int threshold, boolean dither) {
        Bitmap b = src;
        if (b.getWidth() > maxWidth) {
            int nh = Math.max(1, Math.round(b.getHeight() * (maxWidth / (float) b.getWidth())));
            b = Bitmap.createScaledBitmap(b, maxWidth, nh, true);
        }
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);

        int[] gray = new int[w * h];
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int a = (c >>> 24) & 0xFF, r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, bl = c & 0xFF;
            int y = (r * 299 + g * 587 + bl * 114) / 1000;
            gray[i] = 255 - ((255 - y) * a / 255); // saydam = beyaz
        }

        boolean[] black = new boolean[w * h];
        if (dither) {
            for (int yy = 0; yy < h; yy++) {
                for (int xx = 0; xx < w; xx++) {
                    int i = yy * w + xx;
                    int old = gray[i];
                    int nw = old < threshold ? 0 : 255;
                    black[i] = nw == 0;
                    int err = old - nw;
                    if (xx + 1 < w) gray[i + 1] += err * 7 / 16;
                    if (yy + 1 < h) {
                        if (xx > 0) gray[i + w - 1] += err * 3 / 16;
                        gray[i + w] += err * 5 / 16;
                        if (xx + 1 < w) gray[i + w + 1] += err / 16;
                    }
                }
            }
        } else {
            for (int i = 0; i < gray.length; i++) black[i] = gray[i] < threshold;
        }

        // boş satırları kırp
        int top = 0, bottom = h - 1;
        while (top < h && rowEmpty(black, w, top)) top++;
        if (top >= h) return new byte[0];
        while (bottom > top && rowEmpty(black, w, bottom)) bottom--;

        int wb = (w + 7) / 8;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        final int band = 96;
        int y = top;
        while (y <= bottom) {
            // boş satır grubu → veri yerine kağıt besleme (ESC J n), çok daha hızlı
            int blank = 0;
            while (y + blank <= bottom && rowEmpty(black, w, y + blank)) blank++;
            if (blank >= 4) {
                int left = blank;
                while (left > 0) {
                    int n = Math.min(255, left);
                    out.write(0x1B); out.write(0x4A); out.write(n);
                    left -= n;
                }
                y += blank;
                continue;
            }
            // dolu satırlar: sonraki uzun boşluğa kadar (en fazla 'band' satır)
            int rows = 0, run = 0;
            while (y + rows <= bottom && rows < band) {
                if (rowEmpty(black, w, y + rows)) { run++; if (run >= 4) { rows -= run - 1; break; } }
                else run = 0;
                rows++;
            }
            if (rows <= 0) rows = 1;
            out.write(0x1D); out.write(0x76); out.write(0x30); out.write(0x00);
            out.write(wb & 0xFF); out.write((wb >> 8) & 0xFF);
            out.write(rows & 0xFF); out.write((rows >> 8) & 0xFF);
            for (int yy = y; yy < y + rows; yy++) {
                for (int bx = 0; bx < wb; bx++) {
                    int v = 0;
                    for (int bit = 0; bit < 8; bit++) {
                        int x = bx * 8 + bit;
                        if (x < w && black[yy * w + x]) v |= (0x80 >> bit);
                    }
                    out.write(v);
                }
            }
            y += rows;
        }
        return out.toByteArray();
    }

    /** Fotoğraf mı? (ara gri tonların oranı yüksekse) — öyleyse dithering kullanılır. */
    public static boolean looksLikePhoto(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int step = Math.max(1, (int) Math.sqrt((double) w * h / 4000));
        int mid = 0, total = 0;
        for (int y = 0; y < h; y += step) {
            for (int x = 0; x < w; x += step) {
                int c = b.getPixel(x, y);
                int a = (c >>> 24) & 0xFF;
                int g = (((c >> 16) & 0xFF) * 299 + ((c >> 8) & 0xFF) * 587 + (c & 0xFF) * 114) / 1000;
                g = 255 - ((255 - g) * a / 255);
                if (g > 40 && g < 215) mid++;
                total++;
            }
        }
        return total > 0 && mid * 100 / total >= 20;
    }

    private static boolean rowEmpty(boolean[] black, int w, int y) {
        int o = y * w;
        for (int x = 0; x < w; x++) if (black[o + x]) return false;
        return true;
    }
}
