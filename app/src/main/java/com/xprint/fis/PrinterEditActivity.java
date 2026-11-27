package com.xprint.fis;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** Tek bir Xprinter yazıcının ayar ekranı. */
@SuppressWarnings("deprecation")
public class PrinterEditActivity extends Activity {

    public static final String EXTRA_ID = "id";
    public static final String EXTRA_IP = "ip";

    private PrinterStore store;
    private PrinterConfig cfg;

    private EditText etName, etIp, etPort, etCols, etFeed;
    private Spinner spPaper, spCodepage;
    private CheckBox cbImage, cbBold, cbKanji, cbDither, cbCut, cbDrawer, cbBeep;
    private SeekBar sbThreshold;
    private TextView tvThreshold, tvResult;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_edit);
        store = new PrinterStore(this);

        cfg = store.get(getIntent().getStringExtra(EXTRA_ID));
        if (cfg == null) {
            cfg = new PrinterConfig();
            String ip = getIntent().getStringExtra(EXTRA_IP);
            if (ip != null) cfg.ip = ip;
            cfg.name = "Xprinter " + (store.all().size() + 1);
        }

        etName = findViewById(R.id.etName);
        etIp = findViewById(R.id.etIp);
        etPort = findViewById(R.id.etPort);
        etCols = findViewById(R.id.etCols);
        etFeed = findViewById(R.id.etFeed);
        spPaper = findViewById(R.id.spPaper);
        spCodepage = findViewById(R.id.spCodepage);
        cbImage = findViewById(R.id.cbImage);
        cbBold = findViewById(R.id.cbBold);
        cbKanji = findViewById(R.id.cbKanji);
        cbDither = findViewById(R.id.cbDither);
        cbCut = findViewById(R.id.cbCut);
        cbDrawer = findViewById(R.id.cbDrawer);
        cbBeep = findViewById(R.id.cbBeep);
        sbThreshold = findViewById(R.id.sbThreshold);
        tvThreshold = findViewById(R.id.tvThreshold);
        tvResult = findViewById(R.id.tvResult);

        spPaper.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"58 mm (384 nokta · 32 karakter)", "80 mm (576 nokta · 48 karakter)"}));
        String[] cpLabels = new String[EscPos.CODEPAGES.length];
        for (int i = 0; i < cpLabels.length; i++)
            cpLabels[i] = EscPos.CODEPAGES[i][1] + "  (ESC t " + EscPos.CODEPAGES[i][0] + ")";
        spCodepage.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, cpLabels));

        fillUi(cfg);

        spPaper.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                int mm = position == 0 ? 58 : 80;
                int other = mm == 58 ? 80 : 58;
                int cur = parseInt(etCols, -1);
                if (cur == PrinterConfig.defaultCols(other) || cur <= 0)
                    etCols.setText(String.valueOf(PrinterConfig.defaultCols(mm)));
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) { }
        });
        sbThreshold.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) { showThreshold(); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });

        findViewById(R.id.btnSave).setOnClickListener(v -> {
            PrinterConfig c = readUi();
            if (c == null) return;
            store.save(c);
            cfg = c;
            Toast.makeText(this, "Kaydedildi", Toast.LENGTH_SHORT).show();
            finish();
        });
        findViewById(R.id.btnScan).setOnClickListener(v -> scan());
        findViewById(R.id.btnTest).setOnClickListener(v -> {
            PrinterConfig c = readUi();
            if (c != null) runJob("Test fişi gönderiliyor…", c, JobBuilder.testPage(c), "✔ Test fişi gönderildi");
        });
        findViewById(R.id.btnDrawer).setOnClickListener(v -> {
            PrinterConfig c = readUi();
            if (c != null) runJob("Çekmece açılıyor…", c, EscPos.DRAWER, "✔ Çekmece komutu gönderildi");
        });
        findViewById(R.id.btnStatus).setOnClickListener(v -> {
            PrinterConfig c = readUi();
            if (c == null) return;
            tvResult.setText("Kontrol ediliyor…");
            new Thread(() -> {
                String s = PrinterClient.status(c);
                runOnUiThread(() -> tvResult.setText(s));
            }).start();
        });
        findViewById(R.id.btnChangeIp).setOnClickListener(v -> changeIpDialog());
        findViewById(R.id.btnDelete).setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage("«" + cfg.name + "» silinsin mi?")
                .setPositiveButton("Sil", (d, w) -> { store.delete(cfg.id); finish(); })
                .setNegativeButton("Vazgeç", null).show());
    }

    private void fillUi(PrinterConfig c) {
        etName.setText(c.name);
        etIp.setText(c.ip);
        etPort.setText(String.valueOf(c.port));
        spPaper.setSelection(c.paperMm == 58 ? 0 : 1);
        etCols.setText(String.valueOf(c.cols));
        cbImage.setChecked(c.imageMode);
        cbBold.setChecked(c.bold);
        int cpIndex = 0;
        for (int i = 0; i < EscPos.CODEPAGES.length; i++)
            if ((Integer) EscPos.CODEPAGES[i][0] == c.codepage) cpIndex = i;
        spCodepage.setSelection(cpIndex);
        cbKanji.setChecked(c.disableKanji);
        sbThreshold.setProgress(Math.max(0, c.threshold - 5));
        cbDither.setChecked(c.dither);
        etFeed.setText(String.valueOf(c.feedLines));
        cbCut.setChecked(c.cut);
        cbDrawer.setChecked(c.openDrawer);
        cbBeep.setChecked(c.beep);
        showThreshold();
    }

    private void showThreshold() {
        tvThreshold.setText("Eşik: " + (sbThreshold.getProgress() + 5) + "  (önerilen 130–170)");
    }

    private PrinterConfig readUi() {
        String ip = etIp.getText().toString().trim();
        if (!ip.matches("\\d{1,3}(\\.\\d{1,3}){3}")) {
            etIp.setError("Geçerli bir IP girin (örn. 192.168.1.100)");
            return null;
        }
        PrinterConfig c = PrinterConfig.fromJson(cfg.toJson()); // id korunur
        String name = etName.getText().toString().trim();
        c.name = name.isEmpty() ? "Xprinter" : name;
        c.ip = ip;
        c.port = parseInt(etPort, 9100);
        c.paperMm = spPaper.getSelectedItemPosition() == 0 ? 58 : 80;
        c.cols = Math.max(16, Math.min(80, parseInt(etCols, PrinterConfig.defaultCols(c.paperMm))));
        c.imageMode = cbImage.isChecked();
        c.bold = cbBold.isChecked();
        c.codepage = (Integer) EscPos.CODEPAGES[spCodepage.getSelectedItemPosition()][0];
        c.disableKanji = cbKanji.isChecked();
        c.threshold = sbThreshold.getProgress() + 5;
        c.dither = cbDither.isChecked();
        c.feedLines = Math.max(0, Math.min(20, parseInt(etFeed, 4)));
        c.cut = cbCut.isChecked();
        c.openDrawer = cbDrawer.isChecked();
        c.beep = cbBeep.isChecked();
        return c;
    }

    private static int parseInt(EditText e, int def) {
        try { return Integer.parseInt(e.getText().toString().trim()); } catch (Exception ex) { return def; }
    }

    private void runJob(String busy, PrinterConfig c, byte[] data, String okMsg) {
        tvResult.setText(busy);
        new Thread(() -> {
            String res;
            try {
                PrinterClient.send(c, data);
                res = okMsg;
            } catch (Exception e) {
                res = "✘ " + e.getMessage();
            }
            String r = res;
            runOnUiThread(() -> tvResult.setText(r));
        }).start();
    }

    private void scan() {
        ProgressDialog pd = ProgressDialog.show(this, null, "Ağda Xprinter aranıyor (port " + parseInt(etPort, 9100) + ")…", true);
        int port = parseInt(etPort, 9100);
        new Thread(() -> {
            List<String> found = PrinterClient.scan(this, port);
            runOnUiThread(() -> {
                pd.dismiss();
                if (found.isEmpty()) {
                    new AlertDialog.Builder(this).setTitle("Bulunamadı")
                            .setMessage("Bu ağda port " + port + " açık cihaz yok.\n\n• Yazıcının ağ kablosu takılı mı?\n• Telefon aynı Wi-Fi / modeme bağlı mı?\n• Yazıcı IP'si başka bir ağdaysa (örn. fabrika: 192.168.123.100) önce IP'yi değiştirin.")
                            .setPositiveButton("Tamam", null).show();
                    return;
                }
                String[] arr = found.toArray(new String[0]);
                new AlertDialog.Builder(this).setTitle("Bulunan yazıcılar")
                        .setItems(arr, (d, which) -> etIp.setText(arr[which])).show();
            });
        }).start();
    }

    private void changeIpDialog() {
        PrinterConfig c = readUi();
        if (c == null) return;
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_PHONE);
        input.setHint("Yeni IP, örn. 192.168.1.150");
        String pref = PrinterClient.localPrefix(this);
        if (pref != null) input.setText(pref);
        new AlertDialog.Builder(this)
                .setTitle("Yazıcının IP adresini değiştir")
                .setMessage("Mevcut adres: " + c.ip + "\n\nXprinter'a yeni sabit IP komutu gönderilir (deneysel; çoğu Xprinter ağ modelinde çalışır). "
                        + "Sonra yazıcıyı kapatıp açın ve FEED test sayfasından kontrol edin. Yeni IP, telefonunuzla aynı ağda olmalı.")
                .setView(input)
                .setPositiveButton("Gönder", (d, w) -> {
                    String nip = input.getText().toString().trim();
                    byte[] cmd;
                    try { cmd = EscPos.xprinterSetIp(nip); } catch (Exception e) {
                        Toast.makeText(this, "Geçersiz IP", Toast.LENGTH_LONG).show();
                        return;
                    }
                    tvResult.setText("Komut gönderiliyor…");
                    byte[] fc = cmd;
                    new Thread(() -> {
                        String res;
                        try {
                            PrinterClient.send(c, fc);
                            res = "✔ Komut gönderildi. Yazıcıyı kapatıp açın. Ayarlardaki IP " + nip + " olarak güncellendi — Kaydet'e basmayı unutmayın.";
                        } catch (Exception e) {
                            res = "✘ " + e.getMessage();
                        }
                        String r = res;
                        boolean ok = r.startsWith("✔");
                        runOnUiThread(() -> {
                            tvResult.setText(r);
                            if (ok) etIp.setText(nip);
                        });
                    }).start();
                })
                .setNegativeButton("Vazgeç", null).show();
    }
}
