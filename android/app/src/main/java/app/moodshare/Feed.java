package app.moodshare;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.Iterator;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Reads the partner's latest mood. Must match the derivation and encryption in docs/app.js. */
final class Feed {
    private Feed() {}

    /** Returns the newest partner mood on the server, or null if there is none. */
    static JSONObject fetch(JSONObject pair) throws IOException, JSONException, GeneralSecurityException {
        HttpURLConnection c = open(pair);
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

    interface Listener {
        boolean onMessage(boolean changed) throws Exception;
    }

    /** Reports messages from the server's event stream until it closes, fails or the listener returns false. */
    static void watch(JSONObject pair, Listener listener) throws Exception {
        HttpURLConnection c = open(pair);
        c.setRequestProperty("Accept", "text/event-stream");
        c.setReadTimeout(75000); // the server sends a keep-alive every 30 seconds
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
            for (String line; (line = in.readLine()) != null; ) {
                if (!line.startsWith("event:")) continue;
                String event = line.substring(6).trim();
                if (event.equals("cancel") || event.equals("auth_revoked")) return;
                if (!listener.onMessage(event.equals("put") || event.equals("patch"))) return;
            }
        } finally {
            c.disconnect();
        }
    }

    private static HttpURLConnection open(JSONObject pair) throws IOException, JSONException, GeneralSecurityException {
        String url = pair.getString("server") + "/rooms/" + topic(pair.getString("code")) + ".json";
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setUseCaches(false);
        return c;
    }

    static JSONObject latest(String body, JSONObject pair) throws JSONException, GeneralSecurityException {
        if (body.trim().equals("null")) return null; // nobody has shared anything yet
        SecretKeySpec key = new SecretKeySpec(hash("mood-key:" + pair.getString("code")), "AES");
        JSONObject people = new JSONObject(body), latest = null;
        for (Iterator<String> ids = people.keys(); ids.hasNext(); ) {
            String id = ids.next();
            if (id.equals(pair.getString("id"))) continue;
            try {
                JSONObject entry = people.getJSONObject(id);
                long time = entry.getLong("t") / 1000;
                if (latest != null && time < latest.getLong("time")) continue;
                JSONObject mood = new JSONObject(decrypt(entry.getString("m"), key));
                if (mood.getString("name").trim().equalsIgnoreCase(pair.getString("name").trim())) continue;
                latest = mood.put("time", time);
            } catch (JSONException | GeneralSecurityException | IllegalArgumentException e) {
                // Not one of our messages.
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
