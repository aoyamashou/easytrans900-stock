package cn.corndog.easytrans;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.PowerManager;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;

import org.json.JSONArray;
import org.json.JSONObject;

import static cn.corndog.easytrans.Api.L;
import static cn.corndog.easytrans.Api.obj;
import static cn.corndog.easytrans.Api.put;

// “高级”里的设置分类（上游 settings.uc 的安卓版）。项目格式见上游 docs/API.md 第 3 节
final class SettingsApi {
    private final Api api;
    private final Config cfg;
    private final Context ctx;

    SettingsApi(Api api) {
        this.api = api;
        this.cfg = api.cfg;
        this.ctx = api.ctx;
    }

    private static JSONObject opt(String value, String zh, String en) {
        return obj("value", value, "label", L(zh, en));
    }

    private static JSONArray arr(Object... items) {
        JSONArray a = new JSONArray();
        for (Object o : items) a.put(o);
        return a;
    }

    /* ---------- 与 Config 绑定的通用项 ---------- */

    // def: { id, type, default…, options/min/max/step/unit, label, note, confirm }，值存在 Config 的同名键
    private JSONObject cfgItem(JSONObject def) {
        JSONObject it = Api.copy(def);
        String raw = cfg.str(def.optString("id"));
        switch (def.optString("type")) {
            case "toggle": put(it, "value", "1".equals(raw)); break;
            case "number": put(it, "value", Sys.parseInt(raw, 0)); break;
            default: put(it, "value", raw);
        }
        return it;
    }

    private String cfgSet(JSONObject def, Object value) {
        String id = def.optString("id");
        switch (def.optString("type")) {
            case "toggle":
                cfg.set(id, Boolean.TRUE.equals(value) || "1".equals(String.valueOf(value)) || "true".equals(String.valueOf(value)) ? "1" : "0");
                return null;
            case "number": {
                int v;
                try {
                    v = (int) Math.round(Double.parseDouble(String.valueOf(value)));
                } catch (Exception e) {
                    return "bad value";
                }
                if (v < def.optInt("min", Integer.MIN_VALUE) || v > def.optInt("max", Integer.MAX_VALUE)) return "out of range";
                cfg.set(id, String.valueOf(v));
                return null;
            }
            case "choice": {
                JSONArray o = def.optJSONArray("options");
                for (int i = 0; o != null && i < o.length(); i++)
                    if (o.optJSONObject(i).optString("value").equals(String.valueOf(value))) {
                        cfg.set(id, String.valueOf(value));
                        return null;
                    }
                return "bad choice";
            }
        }
        return "read-only";
    }

    /* ---------- 分类定义 ---------- */

    private JSONArray uiDefs() {
        return arr(
                obj("id", "speed_unit", "type", "choice", "label", L("网速单位", "Speed unit"),
                        "options", arr(opt("bits", "比特 · 自动", "Bits · Auto"), opt("bytes", "字节 · 自动", "Bytes · Auto"))),
                obj("id", "ui_theme", "type", "choice", "label", L("外观模式", "Appearance"),
                        "options", arr(opt("dark", "暗色", "Dark"), opt("light", "亮色", "Light"))),
                obj("id", "ui_size", "type", "choice", "label", L("显示大小", "Display size"),
                        "note", L("同步调整文字、图标和控件；立即预览", "Changes text, icons and controls immediately"),
                        "options", arr(opt("small", "小 · 85%", "Small · 85%"), opt("standard", "标准 · 100%", "Standard · 100%"),
                                opt("large", "大 · 120%", "Large · 120%"), opt("extra", "特大 · 140%", "Extra large · 140%"))),
                obj("id", "status_bar", "type", "toggle", "label", L("顶部状态栏", "Status bar")),
                obj("id", "nav_bar", "type", "toggle", "label", L("底部导航栏", "Bottom navigation")),
                obj("id", "ui_accent", "type", "choice", "label", L("主题色", "Accent"),
                        "options", arr(opt("mint", "薄荷绿", "Mint"), opt("blue", "冰川蓝", "Blue"), opt("violet", "鸢尾紫", "Violet"))),
                obj("id", "ui_density", "type", "choice", "label", L("内容密度", "Density"),
                        "options", arr(opt("comfortable", "舒适", "Comfortable"), opt("compact", "紧凑", "Compact"))),
                obj("id", "ui_motion", "type", "toggle", "label", L("过渡动画", "Transitions")),
                obj("id", "lock_enabled", "type", "toggle", "label", L("亮屏后锁屏", "Lock on wake"), "confirm", true,
                        "note", L("上滑解锁用于防误触，不是密码锁", "Swipe protects against accidental touches; this is not a password lock")),
                obj("id", "lock_daily", "type", "toggle", "label", L("锁屏显示今日流量", "Daily usage on lock screen")),
                obj("id", "lock_monthly", "type", "toggle", "label", L("锁屏显示本月流量", "Monthly usage on lock screen")),
                obj("id", "lock_speed", "type", "toggle", "label", L("锁屏显示实时网速", "Live speed on lock screen")),
                obj("id", "unlock_distance", "type", "choice", "label", L("上滑距离", "Swipe distance"),
                        "options", arr(opt("standard", "标准", "Standard"), opt("long", "更长 · 防误触", "Longer · fewer accidental unlocks"))));
    }

    private JSONArray navDefs() {
        JSONArray choices = arr(opt("0", "概览", "Home"), opt("1", "信号", "Signal"), opt("2", "流量", "Usage"),
                opt("3", "短信", "Messages"), opt("4", "热点", "Hotspot"), opt("5", "设备", "Device"),
                opt("6", "详细信息", "Details"), opt("7", "设置", "Settings"), opt("8", "应用", "Apps"));
        JSONArray a = new JSONArray();
        for (int i = 1; i <= 5; i++)
            a.put(obj("id", "nav_slot" + i, "type", "choice", "label", L("底部入口 " + i, "Bottom item " + i), "options", choices));
        return a;
    }

    private JSONArray screenDefs() {
        return arr(
                obj("id", "idle", "type", "choice", "label", L("自动息屏", "Screen off after"),
                        "options", arr(opt("15", "15 秒", "15 s"), opt("30", "30 秒", "30 s"), opt("60", "1 分钟", "1 min"),
                                opt("120", "2 分钟", "2 min"), opt("300", "5 分钟", "5 min"), opt("0", "从不", "Never"))),
                obj("id", "lang", "type", "choice", "label", L("语言", "Language"),
                        "options", arr(opt("zh", "中文", "中文"), opt("en", "English", "English"))));
    }

    JSONObject categories() {
        JSONArray c = arr(
                obj("id", "network", "label", L("网络", "Network")),
                obj("id", "hotspot", "label", L("热点", "Hotspot")),
                obj("id", "devices", "label", L("设备管理", "Devices"), "view", "devices"),
                obj("id", "screen", "label", L("屏幕", "Screen")),
                obj("id", "ui", "label", L("界面与锁屏", "Interface & lock screen")),
                obj("id", "navigation", "label", L("底部导航", "Bottom navigation")),
                obj("id", "system", "label", L("系统", "System")),
                obj("id", "about", "label", L("关于", "About")));
        return obj("categories", c);
    }

    JSONObject category(String id) {
        JSONArray items = items(id);
        if (items == null) return null;
        JSONArray cats = categories().optJSONArray("categories");
        Object label = null;
        for (int i = 0; i < cats.length(); i++)
            if (cats.optJSONObject(i).optString("id").equals(id)) label = cats.optJSONObject(i).opt("label");
        return obj("id", id, "label", label, "items", items);
    }

    private JSONArray mapDefs(JSONArray defs) {
        JSONArray out = new JSONArray();
        for (int i = 0; i < defs.length(); i++) out.put(cfgItem(defs.optJSONObject(i)));
        return out;
    }

    private JSONArray items(String id) {
        switch (id) {
            case "ui": return mapDefs(uiDefs());
            case "navigation": return mapDefs(navDefs());
            case "screen": {
                JSONArray a = new JSONArray();
                int raw = cfg.num("brightness");
                a.put(obj("id", "brightness", "type", "number", "label", L("亮度", "Brightness"), "min", 5, "max", 100, "step", 5,
                        "unit", "%", "value", (raw * 100 + 127) / 255));
                JSONArray rest = mapDefs(screenDefs());
                for (int i = 0; i < rest.length(); i++) a.put(rest.opt(i));
                return a;
            }
            case "network": return networkItems();
            case "hotspot": return hotspotItems();
            case "system": return systemItems();
            case "about": return arr(
                    obj("id", "name", "type", "info", "label", L("信息屏", "Info screen"), "value", "e5-infoscreen（安卓移植）"),
                    obj("id", "upstream", "type", "info", "label", L("上游", "Upstream"), "value", Api.UPSTREAM),
                    obj("id", "maintainer", "type", "info", "label", L("上游维护者", "Upstream maintainer"), "value", "Enceka <enceka@yeah.net>"),
                    obj("id", "copyright", "type", "info", "label", L("版权", "Copyright"), "value", "© 2026 Enceka"),
                    obj("id", "license", "type", "info", "label", L("许可", "License"), "value", "MIT"),
                    obj("id", "donate", "type", "image", "label", L("赞赏", "Donate"), "src", "/donate.jpg",
                            "caption", L("觉得好用，可以微信扫码赞赏上游作者", "If it is of use to you: the upstream author's WeChat tip code")),
                    obj("id", "disclaimer", "type", "info", "label", L("免责声明", "Disclaimer"),
                            "value", L("按“原样”提供，不作任何担保", "Provided \"as is\", without warranty"),
                            "note", L("非官方软件，与设备、芯片厂商无关。", "Unofficial software, not affiliated with the device and chip makers.")));
        }
        return null;
    }

    JSONObject set(String cat, String id, Object value) {
        String err;
        JSONArray defs = "ui".equals(cat) ? uiDefs() : "navigation".equals(cat) ? navDefs() : "screen".equals(cat) ? screenDefs() : null;
        if ("screen".equals(cat) && "brightness".equals(id)) {
            int pct = Sys.parseInt(String.valueOf(value), -1);
            if (pct < 5 || pct > 100) err = "out of range";
            else {
                int level = Math.max(1, Math.min(255, (pct * 255 + 50) / 100));
                api.setBacklight(level, true);
                err = null;
            }
        } else if (defs != null) {
            err = "no such setting";
            for (int i = 0; i < defs.length(); i++)
                if (defs.optJSONObject(i).optString("id").equals(id)) err = cfgSet(defs.optJSONObject(i), value);
        } else switch (cat) {
            case "network": err = setNetwork(id, value); break;
            case "hotspot": err = setHotspot(id, value); break;
            case "system": err = setSystem(id, value); break;
            case "about": err = "read-only"; break;
            default: return obj("ok", false, "error", "no such category");
        }
        JSONObject item = null;
        JSONArray all = items(cat);
        for (int i = 0; all != null && i < all.length(); i++)
            if (all.optJSONObject(i).optString("id").equals(id)) item = all.optJSONObject(i);
        return obj("ok", err == null, "error", err, "item", item);
    }

    /* ---------- 网络 ---------- */

    private static final int[] MODES = {9, 11, 10, 22};

    private static JSONObject modeOpt(int m) {
        switch (m) {
            case 9: return opt("9", "4G/3G/2G 自动", "4G/3G/2G auto");
            case 11: return opt("11", "仅 4G", "4G only");
            case 10: return opt("10", "全网通（含电信 CDMA）", "Global (with CDMA)");
            case 22: return opt("22", "全模式（含 TD-SCDMA）", "All modes (with TD-SCDMA)");
            default: return opt(String.valueOf(m), "其它（" + m + "）", "Other (" + m + ")");
        }
    }

    private TelephonyManager tmFor(int slot) {
        TelephonyManager tm = (TelephonyManager) ctx.getSystemService(Context.TELEPHONY_SERVICE);
        int sub = api.modem.subId(slot);
        return sub < 0 ? null : tm.createForSubscriptionId(sub);
    }

    private Integer preferredMode(int sub) {
        try {
            TelephonyManager tm = (TelephonyManager) ctx.getSystemService(Context.TELEPHONY_SERVICE);
            return (Integer) TelephonyManager.class.getMethod("getPreferredNetworkType", int.class).invoke(tm, sub);
        } catch (Exception e) {
            return null;
        }
    }

    private JSONArray networkItems() {
        JSONArray a = new JSONArray();
        int slot = api.modem.dataSlot();
        TelephonyManager tm = tmFor(slot);
        boolean dataOn = false;
        try {
            dataOn = tm != null && tm.isDataEnabled();
        } catch (Exception ignored) {
        }
        a.put(obj("id", "data", "type", "toggle", "label", L("移动数据", "Mobile data"), "value", dataOn, "confirm", true));
        JSONArray sims = new JSONArray();
        for (int i = 0; i < 2; i++)
            if (api.modem.subId(i) >= 0) sims.put(opt(String.valueOf(i), "SIM " + (i + 1), "SIM " + (i + 1)));
        if (sims.length() > 1)
            a.put(obj("id", "data_sim", "type", "choice", "label", L("数据卡", "Data SIM"), "value", String.valueOf(slot),
                    "options", sims, "confirm", true, "reload", true));
        int sub = api.modem.subId(slot);
        Integer mode = sub < 0 ? null : preferredMode(sub);
        if (mode != null) {
            JSONArray opts = new JSONArray();
            boolean found = false;
            for (int m : MODES) {
                opts.put(modeOpt(m));
                found |= m == mode;
            }
            if (!found) opts.put(modeOpt(mode));
            a.put(obj("id", "mode", "type", "choice", "label", L("网络模式", "Network mode"), "value", String.valueOf(mode),
                    "options", opts, "confirm", true, "note", L("当前数据卡生效", "Applies to the data SIM")));
        }
        a.put(obj("id", "ttl_fix", "type", "toggle", "label", L("热点 TTL 修正", "Hotspot TTL fix"), "value", cfg.bool("ttl_fix"),
                "note", L("把转发出去的数据包 TTL 统一为 64，规避部分运营商的共享检测", "Set forwarded packets' TTL to 64 against some carriers' tethering detection")));
        a.put(obj("id", "reconnect", "type", "action", "label", L("重新连接移动网络", "Reconnect mobile data"), "confirm", true));
        return a;
    }

    private String setNetwork(String id, Object value) {
        int slot = api.modem.dataSlot();
        switch (id) {
            case "data": {
                boolean on = Boolean.TRUE.equals(value) || "true".equals(String.valueOf(value));
                TelephonyManager tm = tmFor(slot);
                if (tm == null) return "no SIM";
                try {
                    tm.setDataEnabled(on);
                    return null;
                } catch (Exception e) {
                    return Sys.suOk("svc data " + (on ? "enable" : "disable")) ? null : String.valueOf(e.getMessage());
                }
            }
            case "data_sim": {
                int s = Sys.parseInt(String.valueOf(value), -1);
                if (s < 0 || s > 1 || api.modem.subId(s) < 0) return "no SIM";
                try {
                    SubscriptionManager.class.getMethod("setDefaultDataSubId", int.class)
                            .invoke(SubscriptionManager.from(ctx), api.modem.subId(s));
                    return null;
                } catch (Exception e) {
                    return String.valueOf(e);
                }
            }
            case "mode": {
                int sub = api.modem.subId(slot);
                int m = Sys.parseInt(String.valueOf(value), -1);
                if (sub < 0 || m < 0) return "bad value";
                try {
                    TelephonyManager tm = (TelephonyManager) ctx.getSystemService(Context.TELEPHONY_SERVICE);
                    boolean ok = (Boolean) TelephonyManager.class.getMethod("setPreferredNetworkType", int.class, int.class).invoke(tm, sub, m);
                    return ok ? null : "modem refused";
                } catch (Exception e) {
                    return String.valueOf(e);
                }
            }
            case "ttl_fix": {
                boolean on = Boolean.TRUE.equals(value) || "true".equals(String.valueOf(value));
                cfg.set("ttl_fix", on ? "1" : "0");
                return applyTtl() ? null : (on ? "kernel has no TTL target" : null);
            }
            case "reconnect":
                new Thread(() -> Sys.su("svc data disable; sleep 2; svc data enable")).start();
                return null;
        }
        return "no such setting";
    }

    static final String TTL_RULE = "POSTROUTING -o rmnet_data+ -j TTL --ttl-set 64";

    boolean applyTtl() {
        Sys.su("while iptables -w -t mangle -D " + TTL_RULE + " 2>/dev/null; do :; done");
        return !cfg.bool("ttl_fix") || Sys.suOk("iptables -w -t mangle -A " + TTL_RULE);
    }

    /* ---------- 热点 ---------- */

    private JSONArray hotspotItems() {
        JSONArray a = new JSONArray();
        a.put(obj("id", "ssid", "type", "info", "label", L("名称（SSID）", "Name (SSID)"), "value", cfg.str("wifi_ssid")));
        a.put(obj("id", "key", "type", "info", "label", L("密码", "Password"), "value", cfg.str("wifi_key"),
                "note", L("名称与密码可用电脑执行 scripts/set-wifi.sh 修改", "Change name and password with scripts/set-wifi.sh")));
        a.put(obj("id", "regen_key", "type", "action", "label", L("生成新密码", "New random password"), "confirm", true,
                "note", L("已连接的设备会断开，需要重新扫码", "Connected devices drop and must rejoin")));
        WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm.is5GHzBandSupported())
            a.put(obj("id", "wifi_band", "type", "choice", "label", L("频段", "Band"), "value", cfg.str("wifi_band"), "confirm", true,
                    "options", arr(opt("2g", "2.4 GHz（兼容性好）", "2.4 GHz"), opt("5g", "5 GHz（更快）", "5 GHz"))));
        a.put(obj("id", "wifi_hidden", "type", "toggle", "label", L("隐藏网络", "Hidden network"), "value", cfg.bool("wifi_hidden"), "confirm", true));
        return a;
    }

    void reapplyHotspot() {
        cfg.set("wifi_rev", String.valueOf(System.currentTimeMillis() / 1000));
        api.hotspot.applyConfig(cfg);
        if (cfg.bool("wifi_enabled")) api.hotspot.restart();
    }

    private String setHotspot(String id, Object value) {
        switch (id) {
            case "regen_key":
                cfg.set("wifi_key", Config.randomKey());
                reapplyHotspot();
                return null;
            case "wifi_band": {
                String v = String.valueOf(value);
                if (!v.equals("2g") && !v.equals("5g")) return "bad choice";
                cfg.set("wifi_band", v);
                reapplyHotspot();
                return null;
            }
            case "wifi_hidden":
                cfg.set("wifi_hidden", Boolean.TRUE.equals(value) || "true".equals(String.valueOf(value)) ? "1" : "0");
                reapplyHotspot();
                return null;
        }
        return "read-only";
    }

    /* ---------- 系统 ---------- */

    private JSONArray systemItems() {
        String version = "?";
        try {
            version = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        return arr(
                obj("id", "clock_seconds", "type", "toggle", "label", L("时间显示秒", "Clock with seconds"), "value", cfg.bool("clock_seconds")),
                obj("id", "version", "type", "info", "label", L("系统", "System"), "value", "Android " + android.os.Build.VERSION.RELEASE + " · " + android.os.Build.DISPLAY),
                obj("id", "screen_version", "type", "info", "label", L("信息屏版本", "Info screen"), "value", version + "（" + Api.UPSTREAM + "）"),
                obj("id", "traffic_clear", "type", "action", "label", L("清除流量记录", "Clear usage records"), "confirm", true),
                obj("id", "reboot", "type", "action", "label", L("重启", "Reboot"), "confirm", true),
                obj("id", "poweroff", "type", "action", "label", L("关机", "Power off"), "confirm", true));
    }

    private String setSystem(String id, Object value) {
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        switch (id) {
            case "clock_seconds":
                cfg.set("clock_seconds", Boolean.TRUE.equals(value) || "true".equals(String.valueOf(value)) ? "1" : "0");
                return null;
            case "traffic_clear":
                api.traffic.clear();
                return null;
            case "reboot":
                new Thread(() -> {
                    Sys.sleep(800);
                    if (!Sys.suOk("svc power reboot")) pm.reboot(null);
                }).start();
                return null;
            case "poweroff":
                new Thread(() -> {
                    Sys.sleep(800);
                    Sys.su("svc power shutdown");
                }).start();
                return null;
        }
        return "no such setting";
    }
}
