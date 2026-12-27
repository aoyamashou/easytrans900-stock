package cn.corndog.easytrans;

import android.content.Context;
import android.content.res.AssetManager;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.TrafficStats;
import android.os.Build;
import android.os.PowerManager;
import android.os.StatFs;
import android.os.SystemClock;
import android.os.Vibrator;
import android.provider.Settings;
import android.telephony.TelephonyManager;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

// /api/* 的安卓实现，字段与上游 e5-infoscreen docs/API.md 保持一致
final class Api implements HttpServer.Handler {
    static final String VERSION = "1.0.0";
    static final String UPSTREAM = "e5-infoscreen 2.0.0 (7e031de)";

    final Context ctx;
    final Config cfg;
    final Hotspot hotspot;
    final Modem modem;
    final Traffic traffic;
    final Sms sms;
    final SettingsApi settings;
    private final ConnectivityManager cm;
    private final PowerManager pm;

    Api(Context ctx, Hotspot hotspot, Modem modem, Traffic traffic) {
        this.ctx = ctx;
        this.cfg = Config.get(ctx);
        this.hotspot = hotspot;
        this.modem = modem;
        this.traffic = traffic;
        this.sms = new Sms(ctx, modem);
        this.settings = new SettingsApi(this);
        cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
    }

    /* ---------- JSON helpers ---------- */

    static JSONObject obj(Object... kv) {
        JSONObject o = new JSONObject();
        for (int i = 0; i + 1 < kv.length; i += 2) put(o, (String) kv[i], kv[i + 1]);
        return o;
    }

    static void put(JSONObject o, String k, Object v) {
        try {
            o.put(k, v == null ? JSONObject.NULL : v);
        } catch (Exception ignored) {
        }
    }

    static JSONObject copy(JSONObject o) {
        try {
            return new JSONObject(o.toString());
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    static HttpServer.Response json(int code, Object o) {
        return new HttpServer.Response(code, "application/json; charset=utf-8", o.toString().getBytes(StandardCharsets.UTF_8));
    }

    static JSONObject L(String zh, String en) {
        return obj("zh", zh, "en", en);
    }

    private static JSONObject body(HttpServer.Request r) {
        try {
            return new JSONObject(new String(r.body, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /* ---------- routing ---------- */

    @Override
    public HttpServer.Response handle(HttpServer.Request r) throws Exception {
        if (!r.path.startsWith("/api/")) return asset(r.path);
        String p = r.path.substring(4);
        boolean post = "POST".equals(r.method);
        JSONObject b = post ? body(r) : null;

        if (!post) switch (p) {
            case "/status": return json(200, status());
            case "/notifications": return json(200, obj("notifications", new JSONArray()));
            case "/update": return json(200, updateState());
            case "/qr": {
                byte[] svg = qr();
                return svg == null ? json(404, obj("error", "no hotspot")) : new HttpServer.Response(200, "image/svg+xml", svg);
            }
            case "/sms": return json(200, obj("messages", sms.list()));
            case "/settings": return json(200, settings.categories());
            case "/devices": return json(200, obj("devices", devices()));
            case "/store": return json(200, obj("available", false, "error", "unsupported", "url", null, "fetched", null, "plugins", new JSONArray()));
            case "/plugins": return json(200, obj("api_version", 2, "plugins", new JSONArray()));
            case "/at/presets": return json(200, obj("presets", new JSONArray()));
            case "/traffic": {
                String slot = r.param("slot");
                int s = "1".equals(slot) ? 1 : "0".equals(slot) ? 0 : modem.dataSlot();
                return json(200, traffic.usage(s));
            }
            case "/advanced": return json(200, advanced());
            case "/identity": return json(200, modem.identity());
            case "/wifi-key": return json(200, obj("key", cfg.str("wifi_key")));
            case "/bluetooth": return json(200, obj("available", false, "devices", new JSONArray()));
            case "/volume": return json(200, obj("available", false));
            case "/apn": return json(200, obj("ok", false, "error", "apn_unavailable"));
        }
        else switch (p) {
            case "/update": return json(400, merge(updateState(), obj("ok", false, "error", "unsupported")));
            case "/sms-read": return json(200, obj("ok", sms.markAllRead()));
            case "/sms-delete": return json(200, obj("ok", sms.delete(b.optLong("id", -1))));
            case "/sms-send": {
                JSONObject res = sms.send(b.optString("number", null), b.optString("text", null), b.opt("card"));
                return json(res.optBoolean("ok") ? 200 : 400, res);
            }
            case "/devices": {
                String err = deviceAction(b.optString("mac", "").toLowerCase(Locale.US), b.optString("action"));
                return json(err == null ? 200 : 400, obj("ok", err == null, "error", err, "devices", devices()));
            }
            case "/wifi": return json(200, obj("ok", setWifi(b.optBoolean("on"))));
            case "/backlight": return json(200, obj("ok", setBacklight(b.optInt("level", 0), b.optBoolean("save"))));
            case "/vibrate": {
                int ms = Math.max(20, Math.min(1000, b.optInt("ms", 100)));
                Vibrator v = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
                if (v != null && v.hasVibrator()) v.vibrate(ms);
                return json(200, obj("ok", true));
            }
            case "/donate-seen":
                cfg.set("donate_seen", "1");
                return json(200, obj("ok", true));
            case "/wan-reconnect":
                new Thread(() -> Sys.su("svc data disable; sleep 2; svc data enable")).start();
                return json(200, obj("ok", true));
            case "/key": return json(200, obj("ok", true));
            case "/android/wifi-config": {
                // 本仓库扩展（scripts/set-wifi.sh 经 adb forward 调用）：改热点名称/密码
                String ssid = b.optString("ssid", cfg.str("wifi_ssid")), key = b.optString("key", cfg.str("wifi_key"));
                if (ssid.isEmpty() || ssid.getBytes(StandardCharsets.UTF_8).length > 32) return json(400, obj("ok", false, "error", "bad ssid"));
                if (key.length() < 8 || key.length() > 63) return json(400, obj("ok", false, "error", "key must be 8-63 chars"));
                cfg.set("wifi_ssid", ssid);
                cfg.set("wifi_key", key);
                settings.reapplyHotspot();
                return json(200, obj("ok", true, "ssid", ssid));
            }
            case "/at": return json(200, obj("ok", false, "error", "AT commands are not available on Android"));
            case "/bluetooth": return json(400, obj("ok", false, "error", "unsupported", "available", false));
            case "/volume": return json(200, obj("available", false));
            case "/apn": return json(400, obj("ok", false, "error", "apn_unavailable"));
            case "/store-install": case "/plugins-remove":
                return json(400, obj("ok", false, "error", "unsupported"));
        }
        if (p.startsWith("/settings/")) {
            String id = p.substring(10);
            if (!post) {
                JSONObject c = settings.category(id);
                return c == null ? json(404, obj("error", "no such category")) : json(200, c);
            }
            JSONObject res = settings.set(id, b.optString("id"), b.opt("value"));
            return json(res.optBoolean("ok") ? 200 : 400, res);
        }
        return json(404, obj("error", "not found"));
    }

    private static JSONObject merge(JSONObject a, JSONObject b) {
        for (Iterator<String> it = b.keys(); it.hasNext(); ) {
            String k = it.next();
            put(a, k, b.opt(k));
        }
        return a;
    }

    /* ---------- static files (assets/www) ---------- */

    private static final Map<String, String> MIME = new HashMap<>();

    static {
        MIME.put("html", "text/html; charset=utf-8");
        MIME.put("js", "application/javascript; charset=utf-8");
        MIME.put("css", "text/css; charset=utf-8");
        MIME.put("json", "application/json; charset=utf-8");
        MIME.put("svg", "image/svg+xml");
        MIME.put("png", "image/png");
        MIME.put("jpg", "image/jpeg");
        MIME.put("woff2", "font/woff2");
    }

    private HttpServer.Response asset(String path) {
        if (path.equals("/")) path = "/index.html";
        if (path.contains("..")) return json(403, obj("error", "forbidden"));
        AssetManager am = ctx.getAssets();
        try (InputStream in = am.open("www" + path)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            byte[] data = out.toByteArray();
            if (path.equals("/index.html")) {
                // 注入安卓适配层，不改上游文件
                String html = new String(data, StandardCharsets.UTF_8)
                        .replace("</head>", "<link rel=\"stylesheet\" href=\"android.css\">\n</head>")
                        .replace("<script src=\"transport.js\"></script>", "<script src=\"android.js\"></script>\n<script src=\"transport.js\"></script>");
                data = html.getBytes(StandardCharsets.UTF_8);
            }
            String ext = path.substring(path.lastIndexOf('.') + 1);
            return new HttpServer.Response(200, MIME.getOrDefault(ext, "application/octet-stream"), data);
        } catch (Exception e) {
            return json(404, obj("error", "not found"));
        }
    }

    /* ---------- status ---------- */

    private long prevT, prevRx = -1, prevTx = -1;
    private long wanSince;

    private synchronized JSONObject rates() {
        long rx = TrafficStats.getMobileRxBytes(), tx = TrafficStats.getMobileTxBytes(), t = SystemClock.elapsedRealtime();
        JSONObject r = obj("rx_total", rx < 0 ? null : rx, "tx_total", tx < 0 ? null : tx, "rx_rate", null, "tx_rate", null);
        if (rx >= 0 && prevRx >= 0 && t > prevT && t - prevT < 60000 && rx >= prevRx && tx >= prevTx) {
            double dt = (t - prevT) / 1000.0;
            put(r, "rx_rate", (rx - prevRx) / dt);
            put(r, "tx_rate", (tx - prevTx) / dt);
        }
        if (rx >= 0 && (prevRx < 0 || t - prevT >= 1000 || rx < prevRx)) {
            prevT = t;
            prevRx = rx;
            prevTx = tx;
        }
        return r;
    }

    JSONObject wan() {
        JSONObject w = obj("up", false, "pending", false, "uptime", null, "ipv4", null, "ipv6", null, "ipv6_prefix", null, "dns", new JSONArray(), "iface", null);
        try {
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                        || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
                NetworkInfo ni = cm.getNetworkInfo(n);
                if (ni == null || !ni.isConnected()) continue;
                LinkProperties lp = cm.getLinkProperties(n);
                put(w, "up", true);
                if (lp != null) {
                    put(w, "iface", lp.getInterfaceName());
                    for (LinkAddress la : lp.getLinkAddresses()) {
                        InetAddress a = la.getAddress();
                        if (a instanceof Inet4Address && w.isNull("ipv4")) put(w, "ipv4", a.getHostAddress());
                        if (a instanceof Inet6Address && !a.isLinkLocalAddress() && w.isNull("ipv6")) {
                            put(w, "ipv6", a.getHostAddress());
                            put(w, "ipv6_prefix", a.getHostAddress() + "/" + la.getPrefixLength());
                        }
                    }
                    JSONArray dns = new JSONArray();
                    for (InetAddress d : lp.getDnsServers()) dns.put(d.getHostAddress());
                    put(w, "dns", dns);
                }
                break;
            }
        } catch (Exception ignored) {
        }
        long now = SystemClock.elapsedRealtime();
        if (w.optBoolean("up")) {
            if (wanSince == 0) wanSince = now;
            put(w, "uptime", (now - wanSince) / 1000);
        } else wanSince = 0;
        return w;
    }

    JSONObject wifiStatus() {
        int st = hotspot.state();
        boolean enabled = cfg.bool("wifi_enabled"), up = st == Hotspot.STATE_ENABLED;
        boolean pending = enabled && !up && (st == Hotspot.STATE_ENABLING || System.currentTimeMillis() - hotspot.requestedAt < 30000);
        String state = !enabled ? "off" : up ? "on" : pending ? "starting" : "failed";
        String err = "failed".equals(state) ? (hotspot.lastError != null ? hotspot.lastError : "Hotspot did not start") : null;
        return obj("ssid", cfg.str("wifi_ssid"), "enabled", enabled, "up", up, "pending", pending, "state", state, "error", err,
                "channel", null, "band", cfg.str("wifi_band"), "secured", true, "hidden", cfg.bool("wifi_hidden"),
                "qr_revision", cfg.num("wifi_rev"), "iface", hotspot.iface());
    }

    boolean setWifi(boolean on) {
        cfg.set("wifi_enabled", on ? "1" : "0");
        if (on) {
            hotspot.applyConfig(cfg);
            hotspot.start();
        } else hotspot.stop();
        return true;
    }

    /* ---------- clients ---------- */

    private long clientsAt;
    private JSONArray clientsCache = new JSONArray();
    private final Map<String, String[]> leases = new LinkedHashMap<>();

    // iw station dump（在线 + 信号）+ dnsmasq 租约（IP + 主机名）
    synchronized JSONArray clients() {
        if (SystemClock.elapsedRealtime() - clientsAt < 4000) return clientsCache;
        clientsAt = SystemClock.elapsedRealtime();
        String iface = hotspot.iface();
        Map<String, Integer> stations = new LinkedHashMap<>();
        if (iface != null) {
            String dump = Sys.su("iw dev " + iface + " station dump");
            String mac = null;
            if (dump != null) for (String line : dump.split("\n")) {
                line = line.trim();
                if (line.startsWith("Station ")) {
                    mac = line.split("\\s+")[1].toLowerCase(Locale.US);
                    stations.put(mac, null);
                } else if (mac != null && line.startsWith("signal:")) {
                    String v = line.substring(7).trim().split("\\s+")[0];
                    stations.put(mac, Sys.parseInt(v, 0) == 0 ? null : Sys.parseInt(v, 0));
                }
            }
        }
        String lf = Sys.su("cat /data/misc/dhcp/dnsmasq.leases");
        leases.clear();
        if (lf != null) for (String line : lf.split("\n")) {
            String[] f = line.trim().split(" ");
            if (f.length >= 4) leases.put(f[1].toLowerCase(Locale.US), new String[]{f[2], "*".equals(f[3]) ? null : f[3]});
        }
        JSONArray list = new JSONArray();
        for (Map.Entry<String, Integer> e : stations.entrySet()) {
            String[] l = leases.get(e.getKey());
            list.put(obj("name", l == null ? null : l[1], "ip", l == null ? null : l[0], "mac", e.getKey(), "via", "wifi", "signal", e.getValue()));
        }
        clientsCache = list;
        return list;
    }

    JSONArray devices() {
        JSONArray online = clients();
        Map<String, JSONObject> seen = new LinkedHashMap<>();
        for (int i = 0; i < online.length(); i++) {
            JSONObject c = copy(online.optJSONObject(i));
            put(c, "online", true);
            put(c, "blocked", false);
            seen.put(c.optString("mac"), c);
        }
        synchronized (this) {
            for (Map.Entry<String, String[]> e : leases.entrySet())
                if (!seen.containsKey(e.getKey()))
                    seen.put(e.getKey(), obj("mac", e.getKey(), "ip", e.getValue()[0], "name", e.getValue()[1], "via", "wifi", "online", false, "signal", null, "blocked", false));
        }
        for (String mac : blocked()) {
            JSONObject c = seen.get(mac);
            if (c == null) seen.put(mac, c = obj("mac", mac, "ip", null, "name", null, "via", null, "online", false, "signal", null));
            put(c, "blocked", true);
        }
        JSONArray out = new JSONArray();
        for (JSONObject o : seen.values()) if (o.optBoolean("online")) out.put(o);
        for (JSONObject o : seen.values()) if (!o.optBoolean("online")) out.put(o);
        return out;
    }

    java.util.List<String> blocked() {
        java.util.List<String> l = new java.util.ArrayList<>();
        for (String s : cfg.str("blocked").split(",")) if (s.matches("^([0-9a-f]{2}:){5}[0-9a-f]{2}$")) l.add(s);
        return l;
    }

    static String blockRule(String op, String mac) {
        return "iptables -w " + op + " FORWARD -m mac --mac-source " + mac + " -j DROP";
    }

    void applyBlocks() {
        for (String mac : blocked()) Sys.su(blockRule("-C", mac) + " || " + blockRule("-I", mac));
    }

    private String deviceAction(String mac, String action) {
        if (!mac.matches("^([0-9a-f]{2}:){5}[0-9a-f]{2}$")) return "bad MAC";
        java.util.List<String> l = blocked();
        switch (action) {
            case "block":
                if (!l.contains(mac)) l.add(mac);
                cfg.set("blocked", android.text.TextUtils.join(",", l));
                Sys.su(blockRule("-C", mac) + " || " + blockRule("-I", mac));
                kick(mac);
                return null;
            case "unblock":
                l.remove(mac);
                cfg.set("blocked", android.text.TextUtils.join(",", l));
                Sys.su("while " + blockRule("-D", mac) + " 2>/dev/null; do :; done");
                return null;
            case "kick":
                kick(mac);
                return null;
        }
        return "no such action";
    }

    private void kick(String mac) {
        String iface = hotspot.iface();
        if (iface != null) Sys.su("iw dev " + iface + " station del " + mac);
        synchronized (this) {
            clientsAt = 0;
        }
    }

    /* ---------- battery / system ---------- */

    JSONObject battery() {
        String b = "/sys/class/power_supply/battery/";
        Long cur = Sys.readLong(b + "current_now"), volt = Sys.readLong(b + "voltage_now");
        // 高通电量计：负值为充入。上游约定 + 为充入电池
        return obj("capacity", Sys.readLong(b + "capacity"), "status", Sys.readTrim(b + "status"),
                "current_ma", cur == null ? null : -cur / 1000, "voltage_mv", volt == null ? null : volt / 1000,
                "limit", null, "paused", false,
                "online", "1".equals(Sys.readTrim("/sys/class/power_supply/usb/online")));
    }

    private long tempsAt;
    private JSONObject tempsCache;

    // 高通温控区：tsens 为 0.1°C，pa/xo/case 为 °C，其余为 m°C
    synchronized JSONObject temperatures() {
        if (tempsCache != null && SystemClock.elapsedRealtime() - tempsAt < 5000) return tempsCache;
        JSONArray zones = new JSONArray();
        Double cpu = null, soc = null, pa = null, board = null;
        File[] dirs = new File("/sys/class/thermal").listFiles();
        if (dirs != null) {
            java.util.Arrays.sort(dirs);
            for (File z : dirs) {
                if (!z.getName().startsWith("thermal_zone")) continue;
                String name = Sys.readTrim(z + "/type");
                Long raw = Sys.readLong(z + "/temp");
                if (name == null) continue;
                Double t = null;
                if (raw != null) {
                    t = name.startsWith("tsens") ? raw / 10.0 : Math.abs(raw) >= 1000 ? raw / 1000.0 : (double) raw;
                    if (t < -40 || t >= 150) t = null;
                }
                zones.put(obj("zone", name, "temp", t, "estimated", false, "unverified", name.startsWith("pa_therm")));
                if (t == null) continue;
                if (name.startsWith("tsens_tz_sensor")) {
                    int idx = Sys.parseInt(name.substring(15), -1);
                    if (idx >= 4 && idx <= 11) cpu = cpu == null ? t : Math.max(cpu, t);
                    soc = soc == null ? t : Math.max(soc, t);
                }
                if (name.equals("xo_therm") || name.equals("case_therm")) board = board == null ? t : Math.max(board, t);
                if (name.equals("pa_therm1")) pa = t;
            }
        }
        Long bt = Sys.readLong("/sys/class/power_supply/battery/temp");
        JSONObject values = obj("soc", soc, "cpu", cpu, "gpu", null, "modem", pa, "lte", pa, "nr", null, "mm", null,
                "board", board, "pa", pa, "battery", bt == null ? null : bt / 10.0);
        tempsCache = obj("values", values, "zones", zones);
        tempsAt = SystemClock.elapsedRealtime();
        return tempsCache;
    }

    private JSONObject disk() {
        try {
            StatFs fs = new StatFs("/data");
            long total = fs.getTotalBytes();
            return obj("total", total, "used", total - fs.getAvailableBytes());
        } catch (Exception e) {
            return obj("total", null, "used", null);
        }
    }

    JSONObject system() {
        long memTotal = 0, memAvail = 0;
        String mi = Sys.read("/proc/meminfo");
        if (mi != null) for (String line : mi.split("\n")) {
            String[] f = line.split("\\s+");
            if (f.length < 2) continue;
            if (f[0].equals("MemTotal:")) memTotal = Long.parseLong(f[1]) * 1024;
            if (f[0].equals("MemAvailable:")) memAvail = Long.parseLong(f[1]) * 1024;
        }
        String load = Sys.readTrim("/proc/loadavg");
        JSONObject d = disk();
        return obj("uptime", SystemClock.elapsedRealtime() / 1000, "load", load == null ? null : Double.parseDouble(load.split(" ")[0]),
                "mem_total", memTotal, "mem_available", memAvail, "disk_total", d.opt("total"), "disk_used", d.opt("used"),
                "temperatures", temperatures().optJSONObject("values"), "lan_ip", "192.168.43.1");
    }

    JSONObject screen() {
        String[] keys = {"lock_wallpaper", "lock_wallpaper_rev", "desktop_wallpaper", "desktop_wallpaper_rev",
                "ui_size", "ui_theme", "ui_accent", "ui_density", "unlock_distance", "lang",
                "nav_slot1", "nav_slot2", "nav_slot3", "nav_slot4", "nav_slot5"};
        JSONObject s = obj("awake", pm.isInteractive(), "status_bar", cfg.bool("status_bar"), "nav_bar", cfg.bool("nav_bar"),
                "speed_unit", "bytes".equals(cfg.str("speed_unit")) ? "bytes" : "bits",
                "ui_opacity", cfg.num("ui_opacity"), "ui_motion", cfg.bool("ui_motion"),
                "lock_enabled", cfg.bool("lock_enabled"), "lock_daily", cfg.bool("lock_daily"),
                "lock_monthly", cfg.bool("lock_monthly"), "lock_speed", cfg.bool("lock_speed"),
                "idle", cfg.num("idle"), "brightness", cfg.num("brightness"), "clock_seconds", cfg.bool("clock_seconds"),
                "touch", true, "donate_seen", cfg.bool("donate_seen"));
        for (String k : keys) {
            String v = cfg.str(k);
            put(s, k, v.isEmpty() && k.contains("wallpaper") ? (k.endsWith("_rev") ? "" : "default") : v);
        }
        return s;
    }

    boolean setBacklight(int level, boolean save) {
        level = Math.max(0, Math.min(255, level));
        if (level == 0) {
            if (pm.isInteractive()) Sys.su("input keyevent 223");
            return true;
        }
        if (save) cfg.set("brightness", String.valueOf(level));
        try {
            Settings.System.putInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
            Settings.System.putInt(ctx.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, level);
        } catch (Exception ignored) {
        }
        if (!pm.isInteractive()) Sys.su("input keyevent 224");
        return true;
    }

    JSONObject status() {
        long t = System.currentTimeMillis();
        JSONObject wan = wan();
        JSONObject sm = obj("unread", sms.unread(), "hidden_revision", "0:0", "screen", true);
        return obj("sims", modem.sims(), "time", t / 1000,
                "boot", obj("default", "android", "temporary", null, "can_set_default", false),
                "tz_offset", TimeZone.getDefault().getOffset(t) / 1000,
                "clock", new SimpleDateFormat("HH:mm", Locale.US).format(t),
                "modem", modem.status(wan.optBoolean("up")), "wan", wan, "traffic", rates(),
                "wifi", wifiStatus(), "clients", clients(), "battery", battery(), "usb", null,
                "system", system(), "screen", screen(), "sms", sm, "notifications", new JSONArray());
    }

    /* ---------- advanced ---------- */

    JSONObject advanced() {
        String b = "/sys/class/power_supply/battery/";
        Long mv = Sys.readLong(b + "voltage_now"), bt = Sys.readLong(b + "temp");
        JSONObject temps = temperatures();
        JSONObject dev = obj("model", Build.MANUFACTURER + " " + Build.MODEL + " (EasyTrans 900)",
                "os", "Android " + Build.VERSION.RELEASE, "image", Build.DISPLAY,
                "kernel", Sys.readTrim("/proc/sys/kernel/osrelease"), "disk", disk(),
                "thermal", temps.optJSONArray("zones"), "temperatures", temps.optJSONObject("values"),
                "thermal_zones", temps.optJSONArray("zones"),
                "battery_mv", mv == null ? null : mv / 1000, "battery_temp", bt == null ? null : bt / 10.0);
        JSONArray fw = new JSONArray();
        fw.put(obj("name", "Baseband", "value", Build.getRadioVersion()));
        TelephonyManager tm = (TelephonyManager) ctx.getSystemService(Context.TELEPHONY_SERVICE);
        JSONObject bb = obj("manufacturer", "Qualcomm", "model", "MSM8953 (SDM450)", "firmware", fw, "plugin", "Android RIL",
                "sa_allowed", null, "modes", null, "lte_lock", null, "nr_lock", null, "lte_cell_lock", null, "nr_cell_lock", null);
        return obj("device", dev, "baseband", bb, "sim", modem.simInfo(), "radio_pending", false, "radio_error", false);
    }

    private JSONObject updateState() {
        return obj("current", VERSION, "latest", null, "available", false, "busy", false, "checking", false,
                "checked_at", null, "deferred", false, "deferred_until", null, "error", null, "action", null,
                "result", null, "backup", null);
    }

    /* ---------- QR ---------- */

    byte[] qr() {
        String ssid = cfg.str("wifi_ssid"), key = cfg.str("wifi_key");
        if (ssid.isEmpty() || key.isEmpty()) return null;
        String uri = "WIFI:T:WPA;S:" + esc(ssid) + ";P:" + esc(key) + ";H:" + (cfg.bool("wifi_hidden") ? "true" : "false") + ";;";
        try {
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.MARGIN, 4);
            BitMatrix m = new QRCodeWriter().encode(uri, BarcodeFormat.QR_CODE, 0, 0, hints);
            int w = m.getWidth(), h = m.getHeight();
            StringBuilder sb = new StringBuilder();
            sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<svg xmlns=\"http://www.w3.org/2000/svg\" version=\"1.1\" viewBox=\"0 0 ")
                    .append(w).append(' ').append(h).append("\" shape-rendering=\"crispEdges\"><rect width=\"100%\" height=\"100%\" fill=\"#fff\"/><path fill=\"#000\" d=\"");
            for (int y = 0; y < h; y++)
                for (int x = 0; x < w; x++)
                    if (m.get(x, y)) sb.append('M').append(x).append(',').append(y).append("h1v1h-1z");
            sb.append("\"/></svg>\n");
            return sb.toString().getBytes(StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private static String esc(String s) {
        return s.replaceAll("([\\\\;,:\"])", "\\\\$1");
    }
}
