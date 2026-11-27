package com.xprint.fis;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

@SuppressWarnings("deprecation")
public class MainActivity extends Activity {

    private PrinterStore store;
    private ListView list;
    private TextView empty;
    private List<PrinterConfig> printers = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        store = new PrinterStore(this);
        list = findViewById(R.id.list);
        empty = findViewById(R.id.empty);

        findViewById(R.id.btnPrintSettings).setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_PRINT_SETTINGS));
            } catch (ActivityNotFoundException e) {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        });
        android.widget.CheckBox cbBg = findViewById(R.id.cbBackground);
        cbBg.setChecked(KeepAliveService.isEnabled(this));
        cbBg.setOnCheckedChangeListener((b, on) -> KeepAliveService.setEnabled(this, on));
        KeepAliveService.start(this);
        findViewById(R.id.btnBattery).setOnClickListener(v -> {
            try {
                Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                i.setData(android.net.Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            }
        });
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
        findViewById(R.id.btnSpooler).setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Eski yazıcı kayıtları")
                .setMessage("Android, daha önce kullanılan yazıcıları kendi «Yazdırma Biriktiricisi» (Print Spooler) "
                        + "uygulamasında saklar. Açılacak ekranda:\n\nDepolama → Verileri temizle\n\n"
                        + "deyin. Sonra buraya dönün (yazıcılarınız silinmez).")
                .setPositiveButton("Aç", (d, w) -> {
                    try {
                        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                        i.setData(android.net.Uri.parse("package:com.android.printspooler"));
                        startActivity(i);
                    } catch (Exception e) {
                        Toast.makeText(this, "Ayarlar → Uygulamalar → (sistem uygulamalarını göster) → Yazdırma Biriktiricisi", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Vazgeç", null).show());
        findViewById(R.id.btnAdd).setOnClickListener(v -> startActivity(new Intent(this, PrinterEditActivity.class)));
        findViewById(R.id.btnScan).setOnClickListener(v -> scan());

        list.setOnItemClickListener((p, v, pos, id) -> {
            Intent i = new Intent(this, PrinterEditActivity.class);
            i.putExtra(PrinterEditActivity.EXTRA_ID, printers.get(pos).id);
            startActivity(i);
        });
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            PrinterConfig c = printers.get(pos);
            Toast.makeText(this, "Test fişi: " + c.name, Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                String msg;
                try {
                    PrinterClient.send(c, JobBuilder.testPage(c));
                    msg = "✔ Gönderildi";
                } catch (Exception e) {
                    msg = "✘ " + e.getMessage();
                }
                String m = msg;
                runOnUiThread(() -> Toast.makeText(this, m, Toast.LENGTH_LONG).show());
            }).start();
            return true;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        printers = store.all();
        List<String> rows = new ArrayList<>();
        for (PrinterConfig c : printers) rows.add(c.name + "\n" + c.summary());
        list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows));
        empty.setVisibility(printers.isEmpty() ? View.VISIBLE : View.GONE);
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        findViewById(R.id.btnBattery).setVisibility(
                pm.isIgnoringBatteryOptimizations(getPackageName()) ? View.GONE : View.VISIBLE);
    }

    private void scan() {
        ProgressDialog pd = ProgressDialog.show(this, null, "Ağda Xprinter aranıyor (port 9100)…", true);
        new Thread(() -> {
            List<String> found = PrinterClient.scan(this, 9100);
            runOnUiThread(() -> {
                pd.dismiss();
                if (found.isEmpty()) {
                    new AlertDialog.Builder(this).setTitle("Yazıcı bulunamadı")
                            .setMessage("• Telefon ve yazıcı aynı modeme bağlı olmalı.\n• Yazıcının IP'sini öğrenmek için: yazıcıyı kapatın, FEED tuşuna basılı tutarak açın — çıkan test sayfasında IP yazar.\n• Sonra «+ Yazıcı ekle» ile IP'yi elle girin.")
                            .setPositiveButton("Tamam", null).show();
                    return;
                }
                String[] arr = found.toArray(new String[0]);
                new AlertDialog.Builder(this).setTitle("Bulunan cihazlar (port 9100)")
                        .setItems(arr, (d, which) -> {
                            Intent i = new Intent(this, PrinterEditActivity.class);
                            i.putExtra(PrinterEditActivity.EXTRA_IP, arr[which]);
                            startActivity(i);
                        }).show();
            });
        }).start();
    }
}
