package com.xprint.fis;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** TCP/IP (port 9100, RAW) üzerinden yazıcıya veri gönderme, durum sorgulama ve ağ tarama. */
public final class PrinterClient {
    private PrinterClient() { }

    public static void send(PrinterConfig cfg, byte[] data) throws IOException {
        if (cfg.ip == null || cfg.ip.trim().isEmpty()) throw new IOException("Yazıcı IP adresi girilmemiş");
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(cfg.ip.trim(), cfg.port), 5000);
            s.setSoTimeout(15000);
            s.setTcpNoDelay(true);
            OutputStream o = s.getOutputStream();
            int off = 0;
            while (off < data.length) {
                int n = Math.min(4096, data.length - off);
                o.write(data, off, n);
                off += n;
            }
            o.flush();
            // Bağlantıyı düzgün kapat: Xprinter ağ kartı tek bağlantı kabul eder,
            // yarım kalan bağlantı sonraki işi ~1 dk bekletebilir.
            try { s.shutdownOutput(); } catch (IOException ignored) { }
            try { Thread.sleep(150); } catch (InterruptedException ignored) { }
        } catch (IOException e) {
            throw new IOException("Yazıcıya bağlanılamadı (" + cfg.ip + ":" + cfg.port + "): " + e.getMessage(), e);
        }
    }

    /** DLE EOT ile durum sorgular; okunabilir Türkçe sonuç döner. */
    public static String status(PrinterConfig cfg) {
        try (Socket s = new Socket()) {
            long t0 = System.currentTimeMillis();
            s.connect(new InetSocketAddress(cfg.ip.trim(), cfg.port), 4000);
            long ms = System.currentTimeMillis() - t0;
            s.setSoTimeout(2000);
            OutputStream o = s.getOutputStream();
            InputStream in = s.getInputStream();
            StringBuilder sb = new StringBuilder("✔ Bağlantı başarılı (" + ms + " ms)\n");
            try {
                o.write(EscPos.STATUS_PRINTER); o.flush();
                int st = in.read();
                if (st >= 0) sb.append((st & 0x08) != 0 ? "⚠ Yazıcı çevrimdışı/hata\n" : "✔ Yazıcı hazır\n");
                o.write(EscPos.STATUS_PAPER); o.flush();
                int pp = in.read();
                if (pp >= 0) {
                    if ((pp & 0x60) != 0) sb.append("⚠ KAĞIT BİTTİ\n");
                    else if ((pp & 0x0C) != 0) sb.append("⚠ Kağıt azalıyor\n");
                    else sb.append("✔ Kağıt var\n");
                }
            } catch (IOException e) {
                sb.append("(Yazıcı durum bilgisi göndermedi — bazı modellerde normaldir)\n");
            }
            return sb.toString();
        } catch (IOException e) {
            return "✘ Bağlanılamadı: " + e.getMessage()
                    + "\n• Telefon ve yazıcı aynı ağda mı?\n• IP doğru mu? (FEED tuşuna basılı tutup yazıcıyı açınca test sayfasında IP yazar)";
        }
    }

    /** 9100 portunu meşgul etmeden erişilebilirlik kontrolü (ICMP/echo). */
    public static boolean ping(String ip, int timeoutMs) {
        try {
            return InetAddress.getByName(ip).isReachable(timeoutMs);
        } catch (IOException e) {
            return true; // emin değilsek "hazır" göster, işi engelleme
        }
    }

    public static boolean reachable(String ip, int port, int timeoutMs) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, port), timeoutMs);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Telefonun bulunduğu /24 ağında port 9100 açık cihazları bulur. */
    public static List<String> scan(Context ctx, int port) {
        List<String> found = Collections.synchronizedList(new ArrayList<>());
        String prefix = localPrefix(ctx);
        List<String> targets = new ArrayList<>();
        if (prefix != null) for (int i = 1; i < 255; i++) targets.add(prefix + i);
        targets.add("192.168.123.100"); // Xprinter fabrika varsayılan IP
        ExecutorService pool = Executors.newFixedThreadPool(48);
        for (String ip : targets) {
            pool.execute(() -> { if (reachable(ip, port, 600) && !found.contains(ip)) found.add(ip); });
        }
        pool.shutdown();
        try { pool.awaitTermination(25, TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        List<String> res = new ArrayList<>(found);
        res.sort((a, b) -> Integer.compare(lastOctet(a), lastOctet(b)));
        return res;
    }

    private static int lastOctet(String ip) {
        try { return Integer.parseInt(ip.substring(ip.lastIndexOf('.') + 1)); } catch (Exception e) { return 0; }
    }

    /** Örn. "192.168.1." */
    public static String localPrefix(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            if (n == null) return null;
            LinkProperties lp = cm.getLinkProperties(n);
            if (lp == null) return null;
            for (LinkAddress la : lp.getLinkAddresses()) {
                InetAddress a = la.getAddress();
                if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                    String ip = a.getHostAddress();
                    return ip.substring(0, ip.lastIndexOf('.') + 1);
                }
            }
        } catch (Exception ignored) { }
        return null;
    }
}
