package com.xprint.fis;

import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.print.PrintAttributes;
import android.print.PrinterCapabilitiesInfo;
import android.print.PrinterId;
import android.print.PrinterInfo;
import android.printservice.PrintJob;
import android.printservice.PrintService;
import android.printservice.PrinterDiscoverySession;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Android yazdırma servisi. Etkinleştirildiğinde her uygulamanın "Yazdır" ekranında
 * kayıtlı Xprinter yazıcılar "XPrint Fiş" adıyla listelenir.
 */
public class XPrintService extends PrintService {

    private final ExecutorService printExec = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    public void onCreate() {
        super.onCreate();
        KeepAliveService.start(this);
    }

    @Override
    protected void onConnected() {
        KeepAliveService.start(this);
    }

    @Override
    protected PrinterDiscoverySession onCreatePrinterDiscoverySession() {
        return new Discovery();
    }

    @Override
    protected void onRequestCancelPrintJob(PrintJob job) {
        job.cancel();
    }

    @Override
    protected void onPrintJobQueued(PrintJob job) {
        if (!job.isQueued()) return;
        job.start();

        PrinterId pid = job.getInfo().getPrinterId();
        PrinterConfig cfg = pid == null ? null : new PrinterStore(this).findByKey(pid.getLocalId());
        if (cfg == null) {
            job.fail("Yazıcı ayarı bulunamadı. XPrint Fiş uygulamasını açıp yazıcıyı kontrol edin.");
            return;
        }
        int copies = Math.max(1, job.getInfo().getCopies());
        ParcelFileDescriptor pfd = job.getDocument().getData();
        if (pfd == null) {
            job.fail("Belge okunamadı");
            return;
        }

        printExec.execute(() -> {
            File tmp = new File(getCacheDir(), "job_" + System.currentTimeMillis() + ".pdf");
            KeepAliveService.begin(this);
            android.os.PowerManager.WakeLock wl = ((android.os.PowerManager) getSystemService(POWER_SERVICE))
                    .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "xprint:job");
            wl.acquire(120_000);
            try {
                long t0 = System.currentTimeMillis();
                copy(pfd, tmp);
                byte[] data = JobBuilder.pdf(cfg, tmp, copies);
                long t1 = System.currentTimeMillis();
                try {
                    PrinterClient.send(cfg, data);
                } catch (IOException first) {
                    Thread.sleep(1500); // ağ yeni açıldıysa bir kez daha dene
                    PrinterClient.send(cfg, data);
                }
                long t2 = System.currentTimeMillis();
                String info = String.format(java.util.Locale.US,
                        "✔ %s: hazırlama %.1f sn, gönderme %.1f sn (%d KB)",
                        cfg.name, (t1 - t0) / 1000f, (t2 - t1) / 1000f, data.length / 1024);
                main.post(() -> {
                    if (!job.isCompleted()) job.complete();
                    android.widget.Toast.makeText(getApplicationContext(), info, android.widget.Toast.LENGTH_LONG).show();
                });
            } catch (Exception e) {
                String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                main.post(() -> { if (!job.isCompleted() && !job.isFailed()) job.fail(msg); });
            } finally {
                if (wl.isHeld()) wl.release();
                KeepAliveService.end(XPrintService.this);
                try { pfd.close(); } catch (IOException ignored) { }
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        });
    }

    private static void copy(ParcelFileDescriptor pfd, File dst) throws IOException {
        try (InputStream in = new FileInputStream(pfd.getFileDescriptor());
             OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    // --------------------------------------------------------------------------------------

    private PrinterInfo buildInfo(PrinterId id, PrinterConfig c, int status) {
        PrintAttributes.MediaSize roll = c.paperMm == 58
                ? new PrintAttributes.MediaSize("XP_ROLL_58", "58 mm fiş rulosu", 2283, 11693)
                : new PrintAttributes.MediaSize("XP_ROLL_80", "80 mm fiş rulosu", 3150, 11693);
        PrinterCapabilitiesInfo caps = new PrinterCapabilitiesInfo.Builder(id)
                .addMediaSize(roll, true)
                .addResolution(new PrintAttributes.Resolution("R203", "203 dpi", 203, 203), true)
                .setColorModes(PrintAttributes.COLOR_MODE_MONOCHROME, PrintAttributes.COLOR_MODE_MONOCHROME)
                .setMinMargins(new PrintAttributes.Margins(0, 0, 0, 0))
                .build();
        return new PrinterInfo.Builder(id, c.name, status)
                .setDescription("Xprinter · " + c.ip + " · " + c.paperMm + " mm")
                .setCapabilities(caps)
                .build();
    }

    private class Discovery extends PrinterDiscoverySession {

        @Override
        public void onStartPrinterDiscovery(List<PrinterId> priorityList) {
            publish();
        }

        private void publish() {
            List<PrinterConfig> cfgs = new PrinterStore(XPrintService.this).all();
            List<PrinterInfo> infos = new ArrayList<>();
            Set<String> ids = new HashSet<>();
            for (PrinterConfig c : cfgs) {
                String key = PrinterStore.key(c);
                if (ids.contains(key)) continue;
                PrinterId id = generatePrinterId(key);
                ids.add(key);
                infos.add(buildInfo(id, c, PrinterInfo.STATUS_IDLE));
            }
            List<PrinterId> stale = new ArrayList<>();
            for (PrinterInfo pi : getPrinters()) {
                if (!ids.contains(pi.getId().getLocalId())) stale.add(pi.getId());
            }
            if (!stale.isEmpty()) removePrinters(stale);
            addPrinters(infos);
        }

        @Override
        public void onStopPrinterDiscovery() { }

        @Override
        public void onValidatePrinters(List<PrinterId> printerIds) { }

        @Override
        public void onStartPrinterStateTracking(PrinterId printerId) {
            // Bilerek ağ kontrolü yapılmaz: Xprinter tek TCP bağlantı kabul eder,
            // kontrol bağlantısı asıl yazdırma işini bekletiyordu.
            PrinterConfig c = new PrinterStore(XPrintService.this).findByKey(printerId.getLocalId());
            if (c == null) return;
            List<PrinterInfo> l = new ArrayList<>();
            l.add(buildInfo(printerId, c, PrinterInfo.STATUS_IDLE));
            addPrinters(l);
        }

        @Override
        public void onStopPrinterStateTracking(PrinterId printerId) { }

        @Override
        public void onDestroy() { }
    }
}
