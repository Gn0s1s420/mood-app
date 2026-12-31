package app.moodshare;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

/** What the widget needs while the app is closed: the pairing and the last mood seen. */
final class Store {
    private Store() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("mood", Context.MODE_PRIVATE);
    }

    static JSONObject pair(Context c) { return read(c, "pair"); }

    static JSONObject mood(Context c) { return read(c, "mood"); }

    static synchronized void savePair(Context c, JSONObject pair) {
        prefs(c).edit().putString("pair", pair.toString()).apply();
    }

    /** Saves the mood unless the pairing changed meanwhile or a newer mood is already stored. */
    static synchronized void saveMood(Context c, JSONObject mood, JSONObject pair) {
        JSONObject now = pair(c), old = mood(c);
        if (now == null || !now.toString().equals(pair.toString())) return;
        if (old != null && old.optLong("time") > mood.optLong("time")) return;
        prefs(c).edit().putString("mood", mood.toString()).apply();
    }

    static synchronized void clear(Context c) { prefs(c).edit().clear().apply(); }

    private static JSONObject read(Context c, String key) {
        String s = prefs(c).getString(key, null);
        try {
            return s == null ? null : new JSONObject(s);
        } catch (JSONException e) {
            return null;
        }
    }
}
