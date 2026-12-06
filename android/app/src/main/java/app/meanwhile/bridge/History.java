package app.meanwhile.bridge;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The History tab (automated change history): one short line for each change the app made
 * by itself, oldest first. Never a notification. Kept on the phone for {@link #KEEP_MS}.
 */
final class History {

    static final int MAX = 300;
    /** Lines older than this are dropped. */
    static final long KEEP_MS = 8 * 24 * 60 * 60_000L;
    private static final String PREFS = "history";
    private static final String KEY = "entries";

    private History() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static synchronized void add(Context c, String text) {
        add(c, System.currentTimeMillis(), text);
    }

    static synchronized void add(Context c, long at, String text) {
        final JSONArray old = entries(c, at);
        final JSONArray next = new JSONArray();
        for (int i = Math.max(0, old.length() - (MAX - 1)); i < old.length(); i++) next.put(old.opt(i));
        try {
            next.put(new JSONObject().put("t", at).put("text", text));
        } catch (JSONException e) {
            return;
        }
        prefs(c).edit().putString(KEY, next.toString()).commit();
        EventLog.log(c, "HISTORY", text);
    }

    /** [{"t": ms, "text": "..."}, ...], oldest first, the last {@link #KEEP_MS}. */
    static synchronized JSONArray entries(Context c) {
        return entries(c, System.currentTimeMillis());
    }

    static synchronized JSONArray entries(Context c, long now) {
        final JSONArray all;
        try {
            all = new JSONArray(prefs(c).getString(KEY, "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
        final JSONArray kept = new JSONArray();
        for (int i = 0; i < all.length(); i++) {
            final JSONObject e = all.optJSONObject(i);
            if (e != null && now - e.optLong("t") <= KEEP_MS) kept.put(e);
        }
        return kept;
    }

    static synchronized void clearForTests(Context c) {
        prefs(c).edit().clear().commit();
    }
}
