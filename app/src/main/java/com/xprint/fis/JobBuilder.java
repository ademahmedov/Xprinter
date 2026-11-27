package com.xprint.fis;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Metin / resim / PDF içeriğinden yazıcıya gidecek tam ESC/POS akışını üretir. */
public final class JobBuilder {
    private JobBuilder() { }

    private static void w(ByteArrayOutputStream o, byte[] b) {
        o.write(b, 0, b.length);
    }

    private static void header(ByteArrayOutputStream o, PrinterConfig c) {
        w(o, EscPos.INIT);
        if (c.disableKanji) w(o, EscPos.KANJI_OFF);
        w(o, EscPos.codepage(c.codepage));
        w(o, EscPos.ALIGN_LEFT);
    }

    private static void footer(ByteArrayOutputStream o, PrinterConfig c) {
        w(o, EscPos.ALIGN_LEFT);
        w(o, EscPos.feed(c.feedLines));
        if (c.cut) w(o, EscPos.CUT);
        if (c.openDrawer) w(o, EscPos.DRAWER);
        if (c.beep) w(o, EscPos.BEEP);
    }

    /** Metin fişi. */
    public static byte[] text(PrinterConfig c, String text) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        header(o, c);
        appendText(o, c, text);
        footer(o, c);
        return o.toByteArray();
    }

    private static void appendText(ByteArrayOutputStream o, PrinterConfig c, String text) {
        if (c.imageMode) {
            Bitmap b = renderText(text, c);
            w(o, EscPos.raster(b, c.widthDots(), c.threshold, false));
        } else {
            w(o, EscPos.encodeText(text, c.codepage));
            o.write('\n');
        }
    }

    /** Resim (logo, fotoğraf, ekran görüntüsü). */
    public static byte[] image(PrinterConfig c, Bitmap bmp) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        header(o, c);
        w(o, EscPos.ALIGN_CENTER);
        w(o, EscPos.raster(bmp, c.widthDots(), c.threshold, c.dither || EscPos.looksLikePhoto(bmp)));
        footer(o, c);
        return o.toByteArray();
    }

    /** PDF: her sayfa yazıcı genişliğinde çizilir, boşluklar kırpılır, art arda basılır. */
    public static byte[] pdf(PrinterConfig c, File pdfFile, int copies) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        int width = c.widthDots();
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer r = new PdfRenderer(fd)) {
            for (int i = 0; i < r.getPageCount(); i++) {
                try (PdfRenderer.Page page = r.openPage(i)) {
                    float scale = width / (float) page.getWidth();
                    int h = Math.max(1, Math.round(page.getHeight() * scale));
                    Bitmap bmp = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888);
                    bmp.eraseColor(Color.WHITE);
                    Matrix m = new Matrix();
                    m.setScale(scale, scale);
                    page.render(bmp, null, m, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                    w(body, EscPos.raster(bmp, width, c.threshold, c.dither || EscPos.looksLikePhoto(bmp)));
                    bmp.recycle();
                }
            }
        }
        byte[] content = body.toByteArray();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (int k = 0; k < Math.max(1, copies); k++) {
            header(o, c);
            w(o, content);
            footer(o, c);
        }
        return o.toByteArray();
    }

    /** Ham ESC/POS verisini (başka programın hazırladığı) olduğu gibi gönderir. */
    public static byte[] raw(byte[] data) {
        return data;
    }

    public static byte[] testPage(PrinterConfig c) {
        StringBuilder ruler = new StringBuilder();
        for (int i = 1; i <= c.cols; i++) ruler.append(i % 10);
        String dash = repeat('-', c.cols);
        String date = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(new Date());
        String t = center("XPRINT FİŞ - TEST", c.cols) + "\n"
                + dash + "\n"
                + "Yazıcı : " + c.name + "\n"
                + "Adres  : " + c.ip + ":" + c.port + "\n"
                + "Kağıt  : " + c.paperMm + " mm (" + c.widthDots() + " nokta)\n"
                + "Mod    : " + (c.imageMode ? "Resim" : "Metin, kod sayfası " + c.codepage) + "\n"
                + "Tarih  : " + date + "\n"
                + dash + "\n"
                + ruler + "\n"
                + "Türkçe : ğ Ğ ü Ü ş Ş ı İ ö Ö ç Ç\n"
                + "Azərb. : ə Ə ğ ş ç ö ü ı ₼ ₺\n"
                + dash + "\n"
                + lineItem("Çay x2", "4.00", c.cols) + "\n"
                + lineItem("Su 0.5L", "1.50", c.cols) + "\n"
                + lineItem("TOPLAM", "5.50", c.cols) + "\n"
                + dash + "\n"
                + center("Teşekkür ederiz!", c.cols);
        return text(c, t);
    }

    public static String repeat(char ch, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(ch);
        return sb.toString();
    }

    private static String center(String s, int cols) {
        int pad = Math.max(0, (cols - s.length()) / 2);
        return repeat(' ', pad) + s;
    }

    private static String lineItem(String left, String right, int cols) {
        int sp = Math.max(1, cols - left.length() - right.length());
        return left + repeat(' ', sp) + right;
    }

    /** Metni tek aralıklı yazıyla, satıra "cols" karakter sığacak boyutta resme çizer. */
    public static Bitmap renderText(String text, PrinterConfig c) {
        int width = c.widthDots();
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.MONOSPACE);
        p.setColor(Color.BLACK);
        p.setFakeBoldText(c.bold);
        p.setTextSize(100f);
        float w100 = p.measureText("0") * Math.max(8, c.cols);
        p.setTextSize(100f * width / w100 * 0.995f);
        String t = text.replace("\r\n", "\n").replace('\t', ' ');
        StaticLayout layout = StaticLayout.Builder.obtain(t, 0, t.length(), p, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .setLineSpacing(0f, 1.05f)
                .build();
        Bitmap b = Bitmap.createBitmap(width, Math.max(1, layout.getHeight() + 4), Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.WHITE);
        Canvas cv = new Canvas(b);
        layout.draw(cv);
        return b;
    }
}
