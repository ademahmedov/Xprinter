package com.xprint.fis;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Programı arka planda "hazır" tutar (ön plan servisi). Android, ön plan servisi olan
 * programı dondurmaz; böylece galeri/PDF vb. yazdırma istekleri anında işlenir.
 */
public class KeepAliveService extends Service {
    private static final String CHANNEL = "xprint_ready";
    private static final String PREFS = "xprint_prefs";
    private static final String KEY_BG = "bg_ready";
    private static final AtomicInteger active = new AtomicInteger();
    private static volatile KeepAliveService instance;
    private static final Handler main = new Handler(Looper.getMainLooper());

    public static boolean isEnabled(Context c) {
        return c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_BG, true);
    }

    public static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_BG, on).apply();
        if (on) start(c);
        else main.post(() -> { KeepAliveService s = instance; if (s != null && active.get() == 0) s.shutdown(); });
    }

    /** Sürekli hazır beklemeyi başlatır (ayar açıksa). */
    public static void start(Context ctx) {
        if (!isEnabled(ctx) || instance != null) return;
        Context app = ctx.getApplicationContext();
        try {
            app.startForegroundService(new Intent(app, KeepAliveService.class));
        } catch (Exception ignored) { }
    }

    /** Yazdırma işi başlarken (arka plan iş parçacığından). */
    public static void begin(Context ctx) {
        active.incrementAndGet();
        if (instance == null) {
            Context app = ctx.getApplicationContext();
            try {
                app.startForegroundService(new Intent(app, KeepAliveService.class));
            } catch (Exception ignored) {
                return;
            }
            for (int i = 0; i < 20 && instance == null; i++) {
                try { Thread.sleep(100); } catch (InterruptedException e) { return; }
            }
        }
    }

    public static void end(Context ctx) {
        if (active.decrementAndGet() <= 0) {
            active.set(0);
            if (!isEnabled(ctx)) {
                main.post(() -> { KeepAliveService s = instance; if (s != null && active.get() == 0) s.shutdown(); });
            }
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Yazıcı hazır", NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("XPrint Fiş hazır")
                .setContentText("Diğer uygulamalardan fiş yazdırmaya hazır")
                .setContentIntent(open)
                .setOngoing(true)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } else {
                startForeground(1, n);
            }
        } catch (Exception e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        instance = this;
        boolean keep = isEnabled(this);
        if (!keep && active.get() <= 0) { shutdown(); return START_NOT_STICKY; }
        return keep ? START_STICKY : START_NOT_STICKY;
    }

    private void shutdown() {
        instance = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
