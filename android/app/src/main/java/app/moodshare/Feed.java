package app.moodshare;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Reads the partner's latest mood. Must match the derivation and encryption in docs/app.js. */
final class Feed {
    private Feed() {}

    /** Returns the newest partner mood on the server, or null if there is none. */
    static JSONObject fetch(JSONObject pair) throws IOException, JSONException, GeneralSecurityException {
        String url = pair.getString("server") + "/" + topic(pair.getString("code")) + "/json?poll=1&since=all";
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setUseCaches(false);
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            }
            return latest(new String(out.toByteArray(), StandardCharsets.UTF_8), pair);
        } finally {
            c.disconnect();
        }
    }

    static JSONObject latest(String lines, JSONObject pair) throws JSONException, GeneralSecurityException {
        SecretKeySpec key = new SecretKeySpec(hash("mood-key:" + pair.getString("code")), "AES");
        JSONObject latest = null;
        for (String line : lines.split("\n")) {
            try {
                JSONObject event = new JSONObject(line);
                if (!"message".equals(event.getString("event"))) continue;
                long time = event.getLong("time");
                if (latest != null && time < latest.getLong("time")) continue;
                JSONObject mood = new JSONObject(decrypt(event.getString("message"), key));
                if (mood.getString("from").equals(pair.getString("id"))) continue;
                if (mood.getString("name").trim().equalsIgnoreCase(pair.getString("name").trim())) continue;
                latest = mood.put("time", time);
            } catch (JSONException | GeneralSecurityException | IllegalArgumentException e) {
                // Blank line, or not one of our messages.
            }
        }
        return latest;
    }

    static String topic(String code) throws GeneralSecurityException {
        StringBuilder s = new StringBuilder("mood-");
        for (byte b : Arrays.copyOf(hash("mood-topic:" + code), 16)) s.append(String.format("%02x", b));
        return s.toString();
    }

    private static byte[] hash(String s) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
    }

    private static String decrypt(String text, SecretKeySpec key) throws GeneralSecurityException {
        byte[] raw = Base64.getDecoder().decode(text);
        if (raw.length < 28) throw new IllegalArgumentException("too short");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, raw, 0, 12));
        return new String(cipher.doFinal(raw, 12, raw.length - 12), StandardCharsets.UTF_8);
    }
}
