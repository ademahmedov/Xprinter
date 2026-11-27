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
    private final ExecutorService checkExec = Executors.newCachedThreadPool();
    private final Handler main = new Handler(Looper.getMainLooper());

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
        PrinterConfig cfg = pid == null ? null : new PrinterStore(this).get(pid.getLocalId());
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
            try {
                copy(pfd, tmp);
                byte[] data = JobBuilder.pdf(cfg, tmp, copies);
                PrinterClient.send(cfg, data);
                main.post(() -> { if (!job.isCompleted()) job.complete(); });
            } catch (Exception e) {
                String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                main.post(() -> { if (!job.isCompleted() && !job.isFailed()) job.fail(msg); });
            } finally {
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
                PrinterId id = generatePrinterId(c.id);
                ids.add(c.id);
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
            PrinterConfig c = new PrinterStore(XPrintService.this).get(printerId.getLocalId());
            if (c == null) return;
            checkExec.execute(() -> {
                boolean ok = PrinterClient.reachable(c.ip, c.port, 2500);
                main.post(() -> {
                    if (isDestroyed()) return;
                    List<PrinterInfo> l = new ArrayList<>();
                    l.add(buildInfo(printerId, c, ok ? PrinterInfo.STATUS_IDLE : PrinterInfo.STATUS_UNAVAILABLE));
                    addPrinters(l);
                });
            });
        }

        @Override
        public void onStopPrinterStateTracking(PrinterId printerId) { }

        @Override
        public void onDestroy() { }
    }
}
