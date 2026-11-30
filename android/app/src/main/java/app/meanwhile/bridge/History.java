package app.meanwhile.bridge;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The History tab: a short line for each thing the app did by itself that the user asked to
 * see (the standing routines), newest last. Never a notification. Kept on the phone, the
 * newest {@link #MAX} lines.
 */
final class History {

    static final int MAX = 300;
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
        final JSONArray old = entries(c);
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

    /** [{"t": ms, "text": "..."}, ...], oldest first. */
    static synchronized JSONArray entries(Context c) {
        try {
            return new JSONArray(prefs(c).getString(KEY, "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    static synchronized void clearForTests(Context c) {
        prefs(c).edit().clear().commit();
    }
}
