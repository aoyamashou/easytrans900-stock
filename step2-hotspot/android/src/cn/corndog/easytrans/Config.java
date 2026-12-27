package cn.corndog.easytrans;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

// 代替 OpenWrt 的 uci：一个 JSON 文件，键名沿用上游 e5-infoscreen.main.* 的选项名
final class Config {
    private static final String[][] DEFAULTS = {
            {"status_bar", "1"}, {"nav_bar", "1"}, {"ui_size", "standard"}, {"speed_unit", "bits"},
            {"ui_theme", "dark"}, {"ui_opacity", "70"}, {"ui_accent", "mint"}, {"ui_density", "comfortable"},
            {"ui_motion", "1"}, {"lock_enabled", "1"}, {"lock_daily", "1"}, {"lock_monthly", "1"},
            {"lock_speed", "1"}, {"unlock_distance", "standard"},
            {"nav_slot1", "0"}, {"nav_slot2", "1"}, {"nav_slot3", "2"}, {"nav_slot4", "4"}, {"nav_slot5", "7"},
            {"idle", "60"}, {"brightness", "120"}, {"clock_seconds", "0"}, {"touch", "1"}, {"lang", "zh"},
            {"donate_seen", "0"},
            // 热点
            {"wifi_enabled", "1"}, {"wifi_ssid", ""}, {"wifi_key", ""}, {"wifi_band", "2g"}, {"wifi_hidden", "0"},
            {"wifi_rev", "0"},
            // 网络
            {"ttl_fix", "0"},
    };

    private static Config instance;
    private final File file;
    private JSONObject data;

    static synchronized Config get(Context ctx) {
        if (instance == null) instance = new Config(ctx.getApplicationContext());
        return instance;
    }

    private Config(Context ctx) {
        file = new File(ctx.getFilesDir(), "config.json");
        try {
            String s = Sys.read(file.getPath());
            data = s == null ? new JSONObject() : new JSONObject(s);
        } catch (Exception e) {
            data = new JSONObject();
        }
        if (str("wifi_ssid").isEmpty()) {
            String serial = android.os.Build.SERIAL;
            String tail = serial != null && serial.length() >= 4 ? serial.substring(serial.length() - 4).toUpperCase() : "0000";
            set("wifi_ssid", "EasyTrans-" + tail);
        }
        if (str("wifi_key").isEmpty()) set("wifi_key", randomKey());
    }

    static String randomKey() {
        String chars = "abcdefghijkmnpqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 12; i++) sb.append(chars.charAt(r.nextInt(chars.length())));
        return sb.toString();
    }

    synchronized String str(String key) {
        if (data.has(key)) return data.optString(key, "");
        for (String[] d : DEFAULTS) if (d[0].equals(key)) return d[1];
        return "";
    }

    boolean bool(String key) {
        return "1".equals(str(key));
    }

    int num(String key) {
        return Sys.parseInt(str(key), 0);
    }

    synchronized void set(String key, String value) {
        try {
            data.put(key, value);
            File tmp = new File(file.getPath() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(data.toString(1).getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            }
            tmp.renameTo(file);
        } catch (Exception ignored) {
        }
    }
}
