package com.xprint.fis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

/**
 * Paylaş menüsü, "Birlikte aç" ve diğer programlardan gelen yazdırma isteklerini karşılar.
 *  - Metin (text/plain), resim (image/*), PDF
 *  - xprintfis://print?text=...   |  xprintfis://print?b64=<ESC/POS base64>  (&printer=Ad)
 *  - Intent "com.xprint.fis.PRINT" extras: text | escpos_base64 | printer_name
 */
public class ShareActivity extends Activity {

    private interface Job { byte[] build(PrinterConfig c) throws Exception; }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent in = getIntent();
        String action = in.getAction();
        String type = in.getType() == null ? "" : in.getType();
        String printerName = in.getStringExtra("printer_name");
        Job job;

        try {
            if ("com.xprint.fis.PRINT".equals(action)) {
                String b64 = in.getStringExtra("escpos_base64");
                String text = in.getStringExtra("text");
                if (b64 != null) {
                    byte[] raw = Base64.decode(b64, Base64.DEFAULT);
                    job = c -> raw;
                } else if (text != null) {
                    job = c -> JobBuilder.text(c, text);
                } else throw new IllegalArgumentException("Yazdırılacak veri yok");
            } else if (Intent.ACTION_VIEW.equals(action) && in.getData() != null
                    && "xprintfis".equals(in.getData().getScheme())) {
                Uri u = in.getData();
                printerName = u.getQueryParameter("printer");
                String b64 = u.getQueryParameter("b64");
                String text = u.getQueryParameter("text");
                if (b64 != null) {
                    byte[] raw = Base64.decode(b64, Base64.URL_SAFE | Base64.NO_WRAP);
                    job = c -> raw;
                } else if (text != null) {
                    job = c -> JobBuilder.text(c, text);
                } else throw new IllegalArgumentException("Yazdırılacak veri yok");
            } else {
                Uri stream = in.getParcelableExtra(Intent.EXTRA_STREAM);
                if (stream == null) stream = in.getData();
                String text = in.getStringExtra(Intent.EXTRA_TEXT);
                if (type.startsWith("image/") && stream != null) {
                    Bitmap bmp = loadBitmap(stream);
                    if (bmp == null) throw new IllegalArgumentException("Resim açılamadı");
                    job = c -> JobBuilder.image(c, bmp);
                } else if (type.equals("application/pdf") && stream != null) {
                    File f = copyToCache(stream, "share.pdf");
                    job = c -> JobBuilder.pdf(c, f, 1);
                } else if (text != null) {
                    job = c -> JobBuilder.text(c, text);
                } else if (stream != null) {
                    String t = new String(readAll(stream), "UTF-8");
                    job = c -> JobBuilder.text(c, t);
                } else throw new IllegalArgumentException("Desteklenmeyen içerik");
            }
        } catch (Exception e) {
            toast("Yazdırılamadı: " + e.getMessage());
            finish();
            return;
        }

        choosePrinter(printerName, job);
    }

    private void choosePrinter(String name, Job job) {
        PrinterStore store = new PrinterStore(this);
        List<PrinterConfig> list = store.all();
        if (list.isEmpty()) {
            toast("Önce XPrint Fiş uygulamasında bir yazıcı ekleyin");
            startActivity(new Intent(this, MainActivity.class));
            finish();
            return;
        }
        PrinterConfig byName = store.findByName(name);
        if (byName != null) { print(byName, job); return; }
        if (list.size() == 1) { print(list.get(0), job); return; }

        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) names[i] = list.get(i).name + "  (" + list.get(i).ip + ")";
        new AlertDialog.Builder(this)
                .setTitle("Hangi yazıcı?")
                .setItems(names, (d, w) -> print(list.get(w), job))
                .setOnCancelListener(d -> finish())
                .show();
    }

    private void print(PrinterConfig c, Job job) {
        toast("Yazdırılıyor → " + c.name);
        new Thread(() -> {
            String msg;
            try {
                long t0 = System.currentTimeMillis();
                byte[] data = job.build(c);
                long t1 = System.currentTimeMillis();
                PrinterClient.send(c, data);
                long t2 = System.currentTimeMillis();
                msg = String.format(java.util.Locale.US, "✔ %s: hazırlama %.1f sn, gönderme %.1f sn (%d KB)",
                        c.name, (t1 - t0) / 1000f, (t2 - t1) / 1000f, data.length / 1024);
            } catch (Exception e) {
                msg = "✘ " + e.getMessage();
            }
            String m = msg;
            runOnUiThread(() -> { toast(m); finish(); });
        }).start();
    }

    private void toast(String s) {
        Toast.makeText(getApplicationContext(), s, Toast.LENGTH_LONG).show();
    }

    private byte[] readAll(Uri uri) throws Exception {
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            if (is == null) throw new IllegalArgumentException("Dosya açılamadı");
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toByteArray();
        }
    }

    private File copyToCache(Uri uri, String name) throws Exception {
        File f = new File(getCacheDir(), name);
        try (InputStream is = getContentResolver().openInputStream(uri);
             OutputStream os = new FileOutputStream(f)) {
            if (is == null) throw new IllegalArgumentException("Dosya açılamadı");
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) > 0) os.write(buf, 0, n);
        }
        return f;
    }

    private Bitmap loadBitmap(Uri uri) throws Exception {
        byte[] data = readAll(uri);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        int sample = 1;
        while (o.outWidth / (sample * 2) >= 576) sample *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(data, 0, data.length, o2);
    }
}
