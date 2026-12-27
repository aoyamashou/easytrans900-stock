package cn.corndog.easytrans;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.telephony.CellIdentityLte;
import android.telephony.CellInfo;
import android.telephony.CellInfoLte;
import android.telephony.CellSignalStrengthLte;
import android.telephony.PhoneStateListener;
import android.telephony.ServiceState;
import android.telephony.SignalStrength;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

// 基带状态：TelephonyManager / SubscriptionManager，按卡槽（0、1）整理成上游 /api/status 的格式
final class Modem {
    static final class Slot {
        int slot, subId = -1;
        ServiceState service;
        SignalStrength signal;
        PhoneStateListener listener;
        TelephonyManager tm;
    }

    private final Context ctx;
    private final TelephonyManager tm;
    private final SubscriptionManager sm;
    private final Slot[] slots = {new Slot(), new Slot()};
    private final Handler main = new Handler(Looper.getMainLooper());

    Modem(Context ctx) {
        this.ctx = ctx;
        tm = (TelephonyManager) ctx.getSystemService(Context.TELEPHONY_SERVICE);
        sm = SubscriptionManager.from(ctx);
        slots[0].slot = 0;
        slots[1].slot = 1;
        main.post(this::refreshListeners);
        sm.addOnSubscriptionsChangedListener(new SubscriptionManager.OnSubscriptionsChangedListener() {
            @Override
            public void onSubscriptionsChanged() {
                refreshListeners();
            }
        });
    }

    // 每张在用的卡挂一个 PhoneStateListener（必须在有 Looper 的线程）
    private void refreshListeners() {
        for (Slot s : slots) {
            SubscriptionInfo info = null;
            try {
                info = sm.getActiveSubscriptionInfoForSimSlotIndex(s.slot);
            } catch (Exception ignored) {
            }
            int sub = info == null ? -1 : info.getSubscriptionId();
            if (sub == s.subId) continue;
            if (s.listener != null && s.tm != null) s.tm.listen(s.listener, PhoneStateListener.LISTEN_NONE);
            s.subId = sub;
            s.service = null;
            s.signal = null;
            s.listener = null;
            s.tm = null;
            if (sub < 0) continue;
            final Slot slot = s;
            s.tm = tm.createForSubscriptionId(sub);
            s.listener = new PhoneStateListener() {
                @Override
                public void onServiceStateChanged(ServiceState st) {
                    slot.service = st;
                }

                @Override
                public void onSignalStrengthsChanged(SignalStrength st) {
                    slot.signal = st;
                }
            };
            setListenerSub(s.listener, sub);
            s.tm.listen(s.listener, PhoneStateListener.LISTEN_SERVICE_STATE | PhoneStateListener.LISTEN_SIGNAL_STRENGTHS);
        }
    }

    // 8.1 的 PhoneStateListener 默认跟随默认卡，需要把隐藏字段 mSubId 指到目标卡
    private static void setListenerSub(PhoneStateListener l, int sub) {
        try {
            java.lang.reflect.Field f = PhoneStateListener.class.getDeclaredField("mSubId");
            f.setAccessible(true);
            f.set(l, sub);
        } catch (Exception ignored) {
        }
    }

    int dataSlot() {
        int sub = SubscriptionManager.getDefaultDataSubscriptionId();
        for (Slot s : slots) if (s.subId >= 0 && s.subId == sub) return s.slot;
        return 0;
    }

    int subId(int slot) {
        return slots[slot].subId;
    }

    boolean simPresent(int slot) {
        int st = tm.getSimState(slot);
        return st != TelephonyManager.SIM_STATE_ABSENT && st != TelephonyManager.SIM_STATE_UNKNOWN
                && st != TelephonyManager.SIM_STATE_NOT_READY;
    }

    static String techOf(int nt) {
        switch (nt) {
            case 13: case 19: return "lte";
            case 20: return "5gnr";
            case 3: case 8: case 9: case 10: case 15: case 17: return "umts";
            case 1: case 2: case 16: return "gsm";
            case 4: case 5: case 6: case 7: case 12: case 14: return "cdma";
            default: return null;
        }
    }

    static String labelOf(String tech) {
        if (tech == null) return null;
        switch (tech) {
            case "5gnr": return "5G";
            case "lte": return "4G";
            case "umts": case "cdma": return "3G";
            default: return "2G";
        }
    }

    private int networkType(Slot s) {
        if (s.tm == null) return 0;
        try {
            int t = s.tm.getDataNetworkType();
            return t != 0 ? t : s.tm.getVoiceNetworkType();
        } catch (Exception e) {
            return 0;
        }
    }

    private String registration(Slot s) {
        int sim = tm.getSimState(s.slot);
        if (sim == TelephonyManager.SIM_STATE_ABSENT) return "absent";
        if (sim == TelephonyManager.SIM_STATE_PIN_REQUIRED || sim == TelephonyManager.SIM_STATE_PUK_REQUIRED
                || sim == TelephonyManager.SIM_STATE_NETWORK_LOCKED) return "locked";
        ServiceState st = s.service;
        if (st == null) return "unknown";
        switch (st.getState()) {
            case ServiceState.STATE_IN_SERVICE: return st.getRoaming() ? "roaming" : "home";
            case ServiceState.STATE_EMERGENCY_ONLY: return "emergency";
            case ServiceState.STATE_POWER_OFF: return "disabled";
            default: return "searching";
        }
    }

    private static Integer hidden(SignalStrength ss, String name) {
        if (ss == null) return null;
        try {
            int v = (Integer) SignalStrength.class.getMethod(name).invoke(ss);
            return v == Integer.MAX_VALUE ? null : v;
        } catch (Exception e) {
            return null;
        }
    }

    private JSONObject signal(Slot s) {
        Integer rsrp = hidden(s.signal, "getLteRsrp"), rsrq = hidden(s.signal, "getLteRsrq"), snr = hidden(s.signal, "getLteRssnr");
        if (rsrp != null && (rsrp < -140 || rsrp > -43)) rsrp = null;
        if (rsrq != null && (rsrq < -34 || rsrq > 3)) rsrq = null;
        return Api.obj("rsrp", rsrp, "rsrq", rsrq, "snr", snr == null || snr > 300 || snr < -200 ? null : snr / 10.0);
    }

    private String operator(Slot s) {
        String name = s.service == null ? null : s.service.getOperatorAlphaLong();
        if ((name == null || name.isEmpty()) && s.tm != null) name = s.tm.getNetworkOperatorName();
        return name == null || name.isEmpty() ? null : name;
    }

    JSONArray sims() {
        JSONArray out = new JSONArray();
        int data = dataSlot();
        double now = SystemClock.elapsedRealtime() / 1000.0;
        for (Slot s : slots) {
            String tech = techOf(networkType(s));
            JSONObject o = Api.obj("slot", s.slot, "data", s.slot == data, "present", simPresent(s.slot),
                    "operator", operator(s), "registration", registration(s), "tech", tech,
                    "radio_label", labelOf(tech), "signal", signal(s), "updated", now, "stale", false);
            out.put(o);
        }
        return out;
    }

    // 当前数据卡的服务小区与邻区数
    private JSONObject[] cells(int slot) {
        JSONObject serving = null;
        int neighbours = 0;
        List<CellInfo> list = null;
        try {
            list = tm.getAllCellInfo();
        } catch (Exception ignored) {
        }
        String numeric = slots[slot].service == null ? null : slots[slot].service.getOperatorNumeric();
        if (list != null) for (CellInfo ci : list) {
            if (!(ci instanceof CellInfoLte)) {
                if (!ci.isRegistered()) neighbours++;
                continue;
            }
            CellIdentityLte id = ((CellInfoLte) ci).getCellIdentity();
            CellSignalStrengthLte ss = ((CellInfoLte) ci).getCellSignalStrength();
            boolean mine = ci.isRegistered() && (numeric == null || numeric.length() < 5 || id.getMcc() == Integer.MAX_VALUE
                    || (Sys.parseInt(numeric.substring(0, 3), -1) == id.getMcc() && Sys.parseInt(numeric.substring(3), -1) == id.getMnc()));
            if (mine && serving == null) {
                int earfcn = id.getEarfcn();
                Integer band = earfcn == Integer.MAX_VALUE ? null : lteBand(earfcn);
                int rssnr = ss.getRssnr();
                serving = Api.obj("type", "lte", "serving", true,
                        "pci", id.getPci() == Integer.MAX_VALUE ? null : id.getPci(),
                        "arfcn", earfcn == Integer.MAX_VALUE ? null : earfcn,
                        "band", band == null ? null : "B" + band,
                        "rsrp", ss.getRsrp() == Integer.MAX_VALUE ? null : ss.getRsrp(),
                        "rsrq", ss.getRsrq() == Integer.MAX_VALUE ? null : ss.getRsrq(),
                        "sinr", rssnr == Integer.MAX_VALUE ? null : rssnr / 10.0,
                        "bandwidth_mhz", null, "ci", id.getCi() == Integer.MAX_VALUE ? null : id.getCi(),
                        "tac", id.getTac() == Integer.MAX_VALUE ? null : id.getTac());
            } else if (!ci.isRegistered()) neighbours++;
        }
        return new JSONObject[]{serving, Api.obj("n", neighbours)};
    }

    JSONObject status(boolean dataConnected) {
        int slot = dataSlot();
        Slot s = slots[slot];
        boolean present = simPresent(slot);
        String reg = registration(s);
        String tech = techOf(networkType(s));
        JSONObject sig = signal(s);
        JSONObject[] c = present ? cells(slot) : new JSONObject[]{null, Api.obj("n", 0)};
        if (c[0] != null) {
            // 信号优先用服务小区的读数
            if (sig.isNull("rsrp")) Api.put(sig, "rsrp", c[0].opt("rsrp"));
            if (sig.isNull("rsrq")) Api.put(sig, "rsrq", c[0].opt("rsrq"));
            if (sig.isNull("snr")) Api.put(sig, "snr", c[0].opt("sinr"));
        }
        Double quality = null;
        if (!sig.isNull("rsrp")) quality = Math.max(0, Math.min(100, (sig.optDouble("rsrp") + 120) * 2.5));
        String state = !present ? "failed" : dataConnected ? "connected"
                : ("home".equals(reg) || "roaming".equals(reg)) ? "registered" : "searching";
        return Api.obj("present", true, "state", state, "power", "on", "operator", present ? operator(s) : null,
                "registration", "absent".equals(reg) ? "unknown" : reg, "tech", tech, "radio_label", labelOf(tech),
                "quality", quality, "sim", present, "signal", sig, "cell", c[0],
                "neighbours", c[1].optInt("n"), "sim_card", slot, "qos", null);
    }

    JSONObject identity() {
        int slot = dataSlot();
        Slot s = slots[slot];
        JSONArray numbers = new JSONArray();
        String imei = null, iccid = null, imsi = null;
        try {
            imei = tm.getImei(slot);
        } catch (Exception ignored) {
        }
        if (s.tm != null) {
            try {
                iccid = s.tm.getSimSerialNumber();
                imsi = s.tm.getSubscriberId();
                String n = s.tm.getLine1Number();
                if (n != null && !n.isEmpty()) numbers.put(n);
            } catch (Exception ignored) {
            }
        }
        return Api.obj("imei", imei, "iccid", iccid, "imsi", imsi, "numbers", numbers);
    }

    JSONObject simInfo() {
        int slot = dataSlot();
        Slot s = slots[slot];
        boolean present = simPresent(slot);
        return Api.obj("present", present, "active_slot", slot + 1, "state", present ? "enabled" : "failed",
                "registration", registration(s),
                "operator_code", s.service == null ? null : s.service.getOperatorNumeric(),
                "operator", operator(s));
    }

    String preferredModeLabel() {
        return null;
    }

    private static final int[][] LTE_BANDS = {
            {1, 0, 599}, {2, 600, 1199}, {3, 1200, 1949}, {4, 1950, 2399}, {5, 2400, 2649}, {7, 2750, 3449},
            {8, 3450, 3799}, {12, 5010, 5179}, {13, 5180, 5279}, {17, 5730, 5849}, {18, 5850, 5999},
            {19, 6000, 6149}, {20, 6150, 6449}, {25, 8040, 8689}, {26, 8690, 9039}, {28, 9210, 9659},
            {34, 36200, 36349}, {38, 37750, 38249}, {39, 38250, 38649}, {40, 38650, 39649},
            {41, 39650, 41589}, {66, 66436, 67335}, {71, 68586, 68935},
    };

    static Integer lteBand(int earfcn) {
        for (int[] b : LTE_BANDS) if (earfcn >= b[1] && earfcn <= b[2]) return b[0];
        return null;
    }
}
