package cn.corndog.easytrans;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.telephony.SmsManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Locale;

// 短信：系统短信库（content://sms）。写操作依赖 appops WRITE_SMS=allow（CoreService 启动时用 root 设置）
final class Sms {
    private static final Uri INBOX = Uri.parse("content://sms/inbox");
    private final Context ctx;
    private final Modem modem;

    Sms(Context ctx, Modem modem) {
        this.ctx = ctx;
        this.modem = modem;
    }

    private int slotOfSub(int sub) {
        for (int i = 0; i < 2; i++) if (modem.subId(i) == sub) return i;
        return 0;
    }

    JSONArray list() {
        JSONArray out = new JSONArray();
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US);
        try (Cursor c = ctx.getContentResolver().query(INBOX,
                new String[]{"_id", "address", "body", "date", "read", "sub_id"}, null, null, "date DESC LIMIT 200")) {
            while (c != null && c.moveToNext()) {
                out.put(Api.obj("id", c.getLong(0), "number", c.getString(1), "text", c.getString(2) == null ? "" : c.getString(2),
                        "time", iso.format(c.getLong(3)), "state", "received", "type", "deliver",
                        "unread", c.getInt(4) == 0, "sim", "SIM" + (slotOfSub(c.getInt(5)) + 1)));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    JSONArray unread() {
        JSONArray out = new JSONArray();
        try (Cursor c = ctx.getContentResolver().query(INBOX, new String[]{"_id"}, "read=0", null, "date DESC LIMIT 100")) {
            while (c != null && c.moveToNext()) out.put(c.getLong(0));
        } catch (Exception ignored) {
        }
        return out;
    }

    boolean markAllRead() {
        ContentValues v = new ContentValues();
        v.put("read", 1);
        v.put("seen", 1);
        try {
            ctx.getContentResolver().update(INBOX, v, "read=0", null);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    boolean delete(long id) {
        try {
            return ctx.getContentResolver().delete(Uri.parse("content://sms/" + id), null, null) > 0;
        } catch (Exception e) {
            return false;
        }
    }

    JSONObject send(String number, String text, Object card) {
        if (number == null || !number.matches("^\\+?[0-9 -]{3,24}$")) return Api.obj("ok", false, "error", "bad number");
        if (text == null || text.isEmpty()) return Api.obj("ok", false, "error", "no text");
        if (text.getBytes().length > 4000) return Api.obj("ok", false, "error", "text too long");
        int slot = modem.dataSlot();
        if (card != null && ("1".equals(String.valueOf(card)) || "0".equals(String.valueOf(card))))
            slot = Integer.parseInt(String.valueOf(card));
        int sub = modem.subId(slot);
        if (sub < 0) return Api.obj("ok", false, "error", "no SIM in slot " + (slot + 1));
        try {
            SmsManager m = SmsManager.getSmsManagerForSubscriptionId(sub);
            ArrayList<String> parts = m.divideMessage(text);
            m.sendMultipartTextMessage(number.replaceAll("[^+0-9]", ""), null, parts, null, null);
            return Api.obj("ok", true, "id", null, "sim", slot);
        } catch (Exception e) {
            return Api.obj("ok", false, "error", String.valueOf(e.getMessage()));
        }
    }
}
