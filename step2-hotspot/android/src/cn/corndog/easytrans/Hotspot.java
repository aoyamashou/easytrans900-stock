package cn.corndog.easytrans;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import java.lang.reflect.Method;

// Android 8.1 的 WiFi 热点：隐藏 API（priv-app 拥有 TETHER_PRIVILEGED / OVERRIDE_WIFI_CONFIG）
final class Hotspot {
    static final String TAG = "EasyTrans";
    static final int STATE_DISABLING = 10, STATE_DISABLED = 11, STATE_ENABLING = 12, STATE_ENABLED = 13, STATE_FAILED = 14;
    private static final int KEY_MGMT_WPA2_PSK = 4;

    private final Context ctx;
    private final WifiManager wifi;
    private final ConnectivityManager cm;
    // 独立线程：不受 WebView/界面所在主线程影响
    private final Handler main;
    volatile long requestedAt;
    volatile String lastError;

    Hotspot(Context ctx) {
        this.ctx = ctx;
        wifi = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        HandlerThread t = new HandlerThread("hotspot");
        t.start();
        main = new Handler(t.getLooper());
    }

    int state() {
        try {
            return (Integer) WifiManager.class.getMethod("getWifiApState").invoke(wifi);
        } catch (Exception e) {
            return STATE_FAILED;
        }
    }

    boolean up() {
        return state() == STATE_ENABLED;
    }

    WifiConfiguration current() {
        try {
            return (WifiConfiguration) WifiManager.class.getMethod("getWifiApConfiguration").invoke(wifi);
        } catch (Exception e) {
            return null;
        }
    }

    // 把 Config 里的 SSID/密码/频段写入系统；返回是否与系统当前配置不同
    boolean applyConfig(Config c) {
        WifiConfiguration cur = current();
        String ssid = c.str("wifi_ssid"), key = c.str("wifi_key");
        int band = "5g".equals(c.str("wifi_band")) ? 1 : 0;
        boolean hidden = c.bool("wifi_hidden");
        if (cur != null && ssid.equals(cur.SSID) && key.equals(cur.preSharedKey)
                && cur.allowedKeyManagement.get(KEY_MGMT_WPA2_PSK) && cur.hiddenSSID == hidden
                && intField(cur, "apBand") == band)
            return false;
        WifiConfiguration w = new WifiConfiguration();
        w.SSID = ssid;
        w.preSharedKey = key;
        w.hiddenSSID = hidden;
        w.allowedKeyManagement.set(KEY_MGMT_WPA2_PSK);
        setIntField(w, "apBand", band);
        setIntField(w, "apChannel", 0);
        try {
            Method m = WifiManager.class.getMethod("setWifiApConfiguration", WifiConfiguration.class);
            m.invoke(wifi, w);
        } catch (Exception e) {
            Log.w(TAG, "setWifiApConfiguration", e);
        }
        return true;
    }

    void start() {
        requestedAt = System.currentTimeMillis();
        lastError = null;
        main.post(() -> {
            try {
                cm.startTethering(ConnectivityManager.TETHERING_WIFI, false, new ConnectivityManager.OnStartTetheringCallback() {
                    @Override
                    public void onTetheringStarted() {
                        Log.i(TAG, "tethering started");
                    }

                    @Override
                    public void onTetheringFailed() {
                        lastError = "Tethering failed";
                        Log.w(TAG, "tethering failed");
                    }
                }, main);
            } catch (Throwable e) {
                lastError = String.valueOf(e);
                Log.w(TAG, "startTethering", e);
            }
        });
    }

    void stop() {
        requestedAt = 0;
        main.post(() -> {
            try {
                cm.stopTethering(ConnectivityManager.TETHERING_WIFI);
            } catch (Throwable e) {
                Log.w(TAG, "stopTethering", e);
            }
        });
    }

    void restart() {
        stop();
        main.postDelayed(this::start, 3000);
    }

    // 热点所在网卡（softap0 / wlan0 …）
    String iface() {
        try {
            for (String i : cm.getTetheredIfaces())
                if (i.startsWith("wlan") || i.startsWith("softap") || i.startsWith("ap")) return i;
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static int intField(Object o, String name) {
        try {
            return o.getClass().getField(name).getInt(o);
        } catch (Exception e) {
            return -1;
        }
    }

    private static void setIntField(Object o, String name, int v) {
        try {
            o.getClass().getField(name).setInt(o, v);
        } catch (Exception ignored) {
        }
    }
}
