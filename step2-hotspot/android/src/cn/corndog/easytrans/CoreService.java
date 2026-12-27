package cn.corndog.easytrans;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

// 常驻前台服务：本地 API（127.0.0.1:8088）、热点守护、流量记账
public class CoreService extends Service {
    static final String TAG = "EasyTrans";
    static final int PORT = 8088;
    private static final long WATCH_MS = 30000;

    private HttpServer server;
    private Hotspot hotspot;
    private Api api;
    private Traffic traffic;
    private Handler worker;
    private PowerManager.WakeLock wake;
    private int failures;

    static void start(Context ctx) {
        ctx.startForegroundService(new Intent(ctx, CoreService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("core", "热点服务", NotificationManager.IMPORTANCE_MIN));
        Notification n = new Notification.Builder(this, "core")
                .setContentTitle("随身 WiFi 运行中")
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .build();
        startForeground(1, n);

        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "EasyTrans:hotspot");

        HandlerThread t = new HandlerThread("core");
        t.start();
        worker = new Handler(t.getLooper());
        worker.post(this::init);
    }

    private void init() {
        hotspot = new Hotspot(this);
        Modem modem = new Modem(this);
        traffic = new Traffic(this);
        api = new Api(this, hotspot, modem, traffic);
        // 允许本应用写短信库（标已读、删除）
        Sys.su("appops set " + getPackageName() + " WRITE_SMS allow");
        try {
            server = new HttpServer(PORT, api);
            server.start();
            Log.i(TAG, "api listening on 127.0.0.1:" + PORT);
        } catch (Exception e) {
            Log.e(TAG, "http server", e);
        }
        api.applyBlocks();
        api.settings.applyTtl();
        worker.post(this::watch);
    }

    // 热点被关掉就重开；同时记一次流量
    private void watch() {
        try {
            Config cfg = Config.get(this);
            boolean want = cfg.bool("wifi_enabled");
            int st = hotspot.state();
            if (want) {
                if (!wake.isHeld()) wake.acquire();
                if (st == Hotspot.STATE_DISABLED || st == Hotspot.STATE_FAILED) {
                    failures++;
                    Log.i(TAG, "hotspot is " + st + ", starting (attempt " + failures + ")");
                    hotspot.applyConfig(cfg);
                    hotspot.start();
                } else if (st == Hotspot.STATE_ENABLED) {
                    failures = 0;
                    if (hotspot.applyConfig(cfg)) hotspot.restart();
                }
            } else if (wake.isHeld()) wake.release();
            traffic.sample(api.modem.dataSlot(), hotspot.iface());
        } catch (Throwable e) {
            Log.w(TAG, "watch", e);
        }
        worker.postDelayed(this::watch, WATCH_MS);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (server != null) server.stop();
        if (wake != null && wake.isHeld()) wake.release();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
