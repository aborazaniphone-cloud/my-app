package com.otprelay;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;

import java.util.LinkedHashMap;
import java.util.Map;

/** Phone side: wakes up on every incoming SMS and relays codes to the tablet. */
public class SmsReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) return;
        if (!Relay.MODE_SENDER.equals(Relay.mode(context))) return;
        final String code = Relay.code(context);
        if (code.isEmpty()) return;

        SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (parts == null || parts.length == 0) return;

        // Long messages arrive in several parts: join them per sender.
        Map<String, StringBuilder> bySender = new LinkedHashMap<>();
        for (SmsMessage p : parts) {
            String from = p.getDisplayOriginatingAddress();
            if (from == null) from = "";
            StringBuilder sb = bySender.get(from);
            if (sb == null) { sb = new StringBuilder(); bySender.put(from, sb); }
            sb.append(p.getMessageBody() == null ? "" : p.getMessageBody());
        }

        final boolean onlyCodes = Relay.onlyCodes(context);
        final Context app = context.getApplicationContext();
        final PendingResult pending = goAsync();

        new Thread(() -> {
            try {
                for (Map.Entry<String, StringBuilder> e : bySender.entrySet()) {
                    String body = e.getValue().toString();
                    String otp = Relay.extractOtp(body);
                    if (onlyCodes && otp.isEmpty()) continue;
                    String status;
                    try {
                        sendWithRetry(code, e.getKey(), body, otp);
                        status = "✅ أُرسل" + (otp.isEmpty() ? "" : " الرمز " + otp);
                    } catch (Exception ex) {
                        status = "❌ فشل الإرسال: " + ex.getMessage();
                    }
                    Relay.prefs(app).edit()
                            .putString("last_status", status)
                            .putLong("last_time", System.currentTimeMillis())
                            .apply();
                }
            } finally {
                pending.finish();
            }
        }).start();
    }

    private static void sendWithRetry(String code, String from, String body, String otp) throws Exception {
        Exception last = null;
        for (int i = 0; i < 3; i++) {
            try {
                Relay.send(code, from, body, otp);
                return;
            } catch (Exception ex) {
                last = ex;
                try { Thread.sleep(1500); } catch (InterruptedException ignored) {}
            }
        }
        throw last;
    }
}
