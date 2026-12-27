package cn.corndog.easytrans;

import android.content.Context;
import android.net.TrafficStats;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

// 按天累计流量（代替 vnstat）：外网 = 移动数据（按数据卡区分），内网 = 热点网卡
final class Traffic {
    private final File file;
    private JSONObject data;
    private long lastWanRx = -1, lastWanTx = -1, lastLanRx = -1, lastLanTx = -1;
    private String lastLanIface;

    Traffic(Context ctx) {
        file = new File(ctx.getFilesDir(), "traffic.json");
        try {
            String s = Sys.read(file.getPath());
            data = s == null ? new JSONObject() : new JSONObject(s);
        } catch (Exception e) {
            data = new JSONObject();
        }
        if (!data.has("since")) Api.put(data, "since", System.currentTimeMillis() / 1000);
    }

    static String day(long ms) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(ms);
    }

    private static long delta(long now, long last) {
        if (last < 0) return 0;
        return now >= last ? now - last : now;   // 计数器归零（重启/重新拨号）：从零起算
    }

    private void add(String bucket, long rx, long tx) {
        if (rx == 0 && tx == 0) return;
        JSONObject b = data.optJSONObject(bucket);
        if (b == null) {
            b = new JSONObject();
            Api.put(data, bucket, b);
        }
        String d = day(System.currentTimeMillis());
        JSONArray v = b.optJSONArray(d);
        if (v == null) v = new JSONArray().put(0L).put(0L);
        Api.put(b, d, new JSONArray().put(v.optLong(0) + rx).put(v.optLong(1) + tx));
        // 只留 400 天
        if (b.length() > 400) {
            List<String> keys = new ArrayList<>();
            for (Iterator<String> it = b.keys(); it.hasNext(); ) keys.add(it.next());
            Collections.sort(keys);
            for (int i = 0; i < keys.size() - 400; i++) b.remove(keys.get(i));
        }
    }

    synchronized void sample(int slot, String lanIface) {
        long rx = TrafficStats.getMobileRxBytes(), tx = TrafficStats.getMobileTxBytes();
        if (rx >= 0 && tx >= 0) {
            add("wan" + slot, delta(rx, lastWanRx), delta(tx, lastWanTx));
            lastWanRx = rx;
            lastWanTx = tx;
        }
        if (lanIface != null) {
            Long lrx = Sys.readLong("/sys/class/net/" + lanIface + "/statistics/rx_bytes");
            Long ltx = Sys.readLong("/sys/class/net/" + lanIface + "/statistics/tx_bytes");
            if (lrx != null && ltx != null) {
                if (!lanIface.equals(lastLanIface)) {
                    lastLanRx = -1;
                    lastLanTx = -1;
                }
                add("lan", delta(lrx, lastLanRx), delta(ltx, lastLanTx));
                lastLanRx = lrx;
                lastLanTx = ltx;
                lastLanIface = lanIface;
            }
        } else {
            lastLanIface = null;
        }
        save();
    }

    private void save() {
        try {
            File tmp = new File(file.getPath() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(data.toString().getBytes(StandardCharsets.UTF_8));
            }
            tmp.renameTo(file);
        } catch (Exception ignored) {
        }
    }

    synchronized void clear() {
        data = new JSONObject();
        Api.put(data, "since", System.currentTimeMillis() / 1000);
        save();
    }

    private JSONObject summary(String bucket) {
        JSONObject b = data.optJSONObject(bucket);
        if (b == null) b = new JSONObject();
        long now = System.currentTimeMillis();
        String today = day(now), month = today.substring(0, 7);
        long[] t = new long[2], m = new long[2], all = new long[2];
        for (Iterator<String> it = b.keys(); it.hasNext(); ) {
            String d = it.next();
            JSONArray v = b.optJSONArray(d);
            long r = v.optLong(0), x = v.optLong(1);
            all[0] += r;
            all[1] += x;
            if (d.equals(today)) {
                t[0] += r;
                t[1] += x;
            }
            if (d.startsWith(month)) {
                m[0] += r;
                m[1] += x;
            }
        }
        JSONArray days = new JSONArray();
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_MONTH, -6);
        for (int i = 0; i < 7; i++) {
            String d = day(c.getTimeInMillis());
            JSONArray v = b.optJSONArray(d);
            days.put(Api.obj("date", d.substring(5), "rx", v == null ? 0 : v.optLong(0), "tx", v == null ? 0 : v.optLong(1)));
            c.add(Calendar.DAY_OF_MONTH, 1);
        }
        return Api.obj("available", true, "since", data.optLong("since"),
                "today", Api.obj("rx", t[0], "tx", t[1]), "month", Api.obj("rx", m[0], "tx", m[1]),
                "total", Api.obj("rx", all[0], "tx", all[1]),
                "today_used", t[0] + t[1], "month_used", m[0] + m[1], "days", days);
    }

    synchronized JSONObject usage(int slot) {
        JSONObject wan = summary("wan" + slot);
        Api.put(wan, "slot", slot);
        Api.put(wan, "interface_available", true);
        Api.put(wan, "source", "android");
        long rx = TrafficStats.getMobileRxBytes(), tx = TrafficStats.getMobileTxBytes();
        Api.put(wan, "session", Api.obj("rx", rx < 0 ? null : rx, "tx", tx < 0 ? null : tx));
        JSONObject out = Api.copy(wan);
        Api.put(out, "wan", wan);
        Api.put(out, "lan", summary("lan"));
        return out;
    }
}
