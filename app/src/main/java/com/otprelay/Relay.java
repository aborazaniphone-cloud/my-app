package com.otprelay;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Shared logic: pairing code, encryption and the relay channel.
 *
 * Messages travel through the free public relay ntfy.sh. Only an encrypted
 * blob is sent: the channel name and the AES key are both derived from the
 * pairing code, which never leaves the two devices.
 */
public final class Relay {
    public static final String SERVER = "https://ntfy.sh";

    public static final String MODE_NONE = "";
    public static final String MODE_SENDER = "sender";
    public static final String MODE_RECEIVER = "receiver";

    private static final String PREFS = "otp_relay";
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private Relay() {}

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String mode(Context c) { return prefs(c).getString("mode", MODE_NONE); }
    public static String code(Context c) { return prefs(c).getString("code", ""); }
    public static boolean onlyCodes(Context c) { return prefs(c).getBoolean("only_codes", true); }

    /** 16 random characters, shown as XXXX-XXXX-XXXX-XXXX (80 bits). */
    public static String newCode() {
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 16; i++) {
            if (i > 0 && i % 4 == 0) sb.append('-');
            sb.append(ALPHABET.charAt(r.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    /** Uppercase and drop spaces/dashes. */
    public static String normalize(String raw) {
        return raw.toUpperCase().replaceAll("[^A-Z0-9]", "");
    }

    public static boolean isValidCode(String raw) {
        String s = normalize(raw);
        if (s.length() != 16) return false;
        for (char ch : s.toCharArray()) if (ALPHABET.indexOf(ch) < 0) return false;
        return true;
    }

    private static byte[] sha256(String s) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
    }

    private static String hex(byte[] b, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(String.format("%02x", b[i]));
        return sb.toString();
    }

    public static String topic(String code) throws Exception {
        return "otprelay_" + hex(sha256("topic:" + normalize(code)), 16);
    }

    private static SecretKeySpec key(String code) throws Exception {
        return new SecretKeySpec(sha256("key:" + normalize(code)), "AES");
    }

    public static String encrypt(String code, String plain) throws Exception {
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key(code), new GCMParameterSpec(128, iv));
        byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        byte[] out = new byte[iv.length + ct.length];
        System.arraycopy(iv, 0, out, 0, iv.length);
        System.arraycopy(ct, 0, out, iv.length, ct.length);
        return Base64.encodeToString(out, Base64.NO_WRAP);
    }

    public static String decrypt(String code, String b64) throws Exception {
        byte[] all = Base64.decode(b64, Base64.NO_WRAP);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key(code), new GCMParameterSpec(128, all, 0, 12));
        byte[] pt = c.doFinal(all, 12, all.length - 12);
        return new String(pt, StandardCharsets.UTF_8);
    }

    private static final Pattern OTP = Pattern.compile("(?<![0-9])([0-9]{4,8})(?![0-9])");

    /** Best guess at the one-time code inside an SMS body, or "" if none. */
    public static String extractOtp(String body) {
        // Arabic-Indic and Persian digits → ASCII
        StringBuilder sb = new StringBuilder();
        for (char ch : body.toCharArray()) {
            if (ch >= '٠' && ch <= '٩') sb.append((char) ('0' + ch - '٠'));
            else if (ch >= '۰' && ch <= '۹') sb.append((char) ('0' + ch - '۰'));
            else sb.append(ch);
        }
        Matcher m = OTP.matcher(sb);
        return m.find() ? m.group(1) : "";
    }

    /** Encrypts and posts one message. Blocking: call off the main thread. */
    public static void send(String code, String from, String body, String otp) throws Exception {
        JSONObject j = new JSONObject();
        j.put("from", from);
        j.put("body", body);
        j.put("otp", otp);
        j.put("t", System.currentTimeMillis());
        String payload = encrypt(code, j.toString());

        HttpURLConnection conn = (HttpURLConnection) new URL(SERVER + "/" + topic(code)).openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setRequestProperty("Content-Type", "text/plain");
        try (OutputStream os = conn.getOutputStream()) {
            os.write(payload.getBytes(StandardCharsets.UTF_8));
        }
        int rc = conn.getResponseCode();
        conn.disconnect();
        if (rc / 100 != 2) throw new Exception("HTTP " + rc);
    }
}
