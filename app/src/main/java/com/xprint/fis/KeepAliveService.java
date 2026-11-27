package com.xprint.fis;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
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
 * Yazdırma sürerken programı "ön plan" durumuna alır. Böylece Android arka plandaki
 * programı dondurmaz / ağ erişimini kesmez ve fiş program açılmayı beklemeden çıkar.
 */
public class KeepAliveService extends Service {
    private static final String CHANNEL = "xprint_jobs";
    private static final AtomicInteger active = new AtomicInteger();
    private static volatile KeepAliveService instance;
    private static final Handler main = new Handler(Looper.getMainLooper());

    /** İş başlarken çağrılır. Servis ön plana geçene kadar en fazla ~2 sn bekler (ana iş parçacığında çağırmayın). */
    public static void begin(Context ctx) {
        active.incrementAndGet();
        Context app = ctx.getApplicationContext();
        if (instance == null) {
            try {
                app.startForegroundService(new Intent(app, KeepAliveService.class));
            } catch (Exception ignored) {
                // Android arka plandan başlatmaya izin vermediyse (pil kısıtlaması) yine de devam ederiz
                return;
            }
        }
        for (int i = 0; i < 20 && instance == null; i++) {
            try { Thread.sleep(100); } catch (InterruptedException e) { return; }
        }
    }

    /** İş bitince çağrılır; başka iş yoksa servis kapanır. */
    public static void end() {
        if (active.decrementAndGet() <= 0) {
            active.set(0);
            main.post(() -> {
                KeepAliveService s = instance;
                if (s != null && active.get() == 0) s.shutdown();
            });
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Fiş yazdırma",
                    NotificationManager.IMPORTANCE_LOW));
        }
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("XPrint Fiş")
                .setContentText("Fiş yazdırılıyor…")
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } else {
            startForeground(1, n);
        }
        instance = this;
        if (active.get() <= 0) shutdown();
        return START_NOT_STICKY;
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
