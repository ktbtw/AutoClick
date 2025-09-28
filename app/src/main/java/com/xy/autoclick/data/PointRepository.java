package com.xy.autoclick.data;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import com.xy.autoclick.model.PointRecord;
import com.xy.autoclick.model.RecordingSession;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class PointRepository {

    private static final String PREF = "points_repo";
    private static final String KEY = "points_json";
    private static final String KEY_SESSIONS = "sessions_json";
    private static final String KEY_SELECTED_SESSION_ID = "selected_session_id";
    private static final String KEY_SELECTED_POINT_INDEX = "selected_point_index";

    private final SharedPreferences sharedPreferences;

    public PointRepository(@NonNull Context context) {
        this.sharedPreferences = context.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public synchronized void save(@NonNull List<PointRecord> points) {
        JSONArray arr = new JSONArray();
        for (PointRecord p : points) {
            JSONObject o = new JSONObject();
            try {
                o.put("id", p.id);
                o.put("x", p.x);
                o.put("y", p.y);
                o.put("delay", p.delayMs);
            } catch (JSONException e) {
                // ignore this item
                continue;
            }
            arr.put(o);
        }
        sharedPreferences.edit().putString(KEY, arr.toString()).apply();
    }

    @NonNull
    public synchronized List<PointRecord> load() {
        String s = sharedPreferences.getString(KEY, "");
        List<PointRecord> list = new ArrayList<>();
        if (s == null || s.isEmpty()) return list;
        try {
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                long id = o.optLong("id", i);
                int x = o.optInt("x", 0);
                int y = o.optInt("y", 0);
                long delay = o.optLong("delay", 100);
                list.add(new PointRecord(id, x, y, delay));
            }
        } catch (JSONException e) {
            // ignore parse errors
        }
        return list;
    }

    public synchronized void saveSession(@NonNull List<PointRecord> points) {
        List<RecordingSession> sessions = loadSessions();
        long now = System.currentTimeMillis();
        sessions.add(new RecordingSession(now, now, "记录" + now, points));
        JSONArray arr = new JSONArray();
        try {
            for (RecordingSession session : sessions) {
                JSONObject so = new JSONObject();
                so.put("id", session.id);
                so.put("createdAt", session.createdAt);
                if (session.title != null) so.put("title", session.title);
                so.put("homeOnly", session.homeOnly);
                JSONArray ps = new JSONArray();
                for (PointRecord p : session.points) {
                    JSONObject o = new JSONObject();
                    o.put("id", p.id);
                    o.put("x", p.x);
                    o.put("y", p.y);
                    o.put("delay", p.delayMs);
                    ps.put(o);
                }
                so.put("points", ps);
                arr.put(so);
            }
        } catch (JSONException ignore) {}
        sharedPreferences.edit().putString(KEY_SESSIONS, arr.toString()).apply();
    }

    /** 保存会话并返回新建会话的 id */
    public synchronized long saveSessionReturnId(@NonNull List<PointRecord> points) {
        List<RecordingSession> sessions = loadSessions();
        long now = System.currentTimeMillis();
        sessions.add(new RecordingSession(now, now, "记录" + now, points));
        JSONArray arr = new JSONArray();
        try {
            for (RecordingSession session : sessions) {
                JSONObject so = new JSONObject();
                so.put("id", session.id);
                so.put("createdAt", session.createdAt);
                if (session.title != null) so.put("title", session.title);
                so.put("homeOnly", session.homeOnly);
                JSONArray ps = new JSONArray();
                for (PointRecord p : session.points) {
                    JSONObject o = new JSONObject();
                    o.put("id", p.id);
                    o.put("x", p.x);
                    o.put("y", p.y);
                    o.put("delay", p.delayMs);
                    ps.put(o);
                }
                so.put("points", ps);
                arr.put(so);
            }
        } catch (JSONException ignore) {}
        sharedPreferences.edit().putString(KEY_SESSIONS, arr.toString()).apply();
        return now;
    }

    @NonNull
    public synchronized List<RecordingSession> loadSessions() {
        String s = sharedPreferences.getString(KEY_SESSIONS, "");
        List<RecordingSession> list = new ArrayList<>();
        if (s == null || s.isEmpty()) return list;
        try {
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject so = arr.getJSONObject(i);
                long id = so.optLong("id");
                long createdAt = so.optLong("createdAt");
                String title = so.optString("title", "记录" + id);
                JSONArray ps = so.optJSONArray("points");
                List<PointRecord> points = new ArrayList<>();
                if (ps != null) {
                    for (int j = 0; j < ps.length(); j++) {
                        JSONObject o = ps.getJSONObject(j);
                        long pid = o.optLong("id", j);
                        int x = o.optInt("x", 0);
                        int y = o.optInt("y", 0);
                        long delay = o.optLong("delay", 100);
                        points.add(new PointRecord(pid, x, y, delay));
                    }
                }
                RecordingSession rec = new RecordingSession(id, createdAt, title, points);
                rec.homeOnly = so.optBoolean("homeOnly", false);
                list.add(rec);
            }
        } catch (JSONException ignore) {}
        return list;
    }

    public synchronized void updateSessionTitle(long id, @NonNull String title) {
        List<RecordingSession> sessions = loadSessions();
        for (RecordingSession s : sessions) {
            if (s.id == id) { s.title = title; break; }
        }
        // persist
        JSONArray arr = new JSONArray();
        try {
            for (RecordingSession session : sessions) {
                JSONObject so = new JSONObject();
                so.put("id", session.id);
                so.put("createdAt", session.createdAt);
                so.put("title", session.title);
                so.put("homeOnly", session.homeOnly);
                JSONArray ps = new JSONArray();
                for (PointRecord p : session.points) {
                    JSONObject o = new JSONObject();
                    o.put("id", p.id);
                    o.put("x", p.x);
                    o.put("y", p.y);
                    o.put("delay", p.delayMs);
                    ps.put(o);
                }
                so.put("points", ps);
                arr.put(so);
            }
        } catch (JSONException ignore) {}
        sharedPreferences.edit().putString(KEY_SESSIONS, arr.toString()).apply();
    }

    public synchronized void deleteSession(long id) {
        List<RecordingSession> sessions = loadSessions();
        List<RecordingSession> kept = new ArrayList<>();
        for (RecordingSession s : sessions) {
            if (s.id != id) kept.add(s);
        }
        JSONArray arr = new JSONArray();
        try {
            for (RecordingSession session : kept) {
                JSONObject so = new JSONObject();
                so.put("id", session.id);
                so.put("createdAt", session.createdAt);
                so.put("title", session.title);
                so.put("homeOnly", session.homeOnly);
                JSONArray ps = new JSONArray();
                for (PointRecord p : session.points) {
                    JSONObject o = new JSONObject();
                    o.put("id", p.id);
                    o.put("x", p.x);
                    o.put("y", p.y);
                    o.put("delay", p.delayMs);
                    ps.put(o);
                }
                so.put("points", ps);
                arr.put(so);
            }
        } catch (JSONException ignore) {}
        sharedPreferences.edit().putString(KEY_SESSIONS, arr.toString()).apply();
    }

    public synchronized void updateSessionPoints(long id, @NonNull List<PointRecord> points) {
        List<RecordingSession> sessions = loadSessions();
        for (RecordingSession s : sessions) {
            if (s.id == id) {
                s.points.clear();
                s.points.addAll(points);
                break;
            }
        }
        JSONArray arr = new JSONArray();
        try {
            for (RecordingSession session : sessions) {
                JSONObject so = new JSONObject();
                so.put("id", session.id);
                so.put("createdAt", session.createdAt);
                so.put("title", session.title);
                so.put("homeOnly", session.homeOnly);
                JSONArray ps = new JSONArray();
                for (PointRecord p : session.points) {
                    JSONObject o = new JSONObject();
                    o.put("id", p.id);
                    o.put("x", p.x);
                    o.put("y", p.y);
                    o.put("delay", p.delayMs);
                    ps.put(o);
                }
                so.put("points", ps);
                arr.put(so);
            }
        } catch (JSONException ignore) {}
        sharedPreferences.edit().putString(KEY_SESSIONS, arr.toString()).apply();
    }

    public synchronized void updateSessionHomeOnly(long id, boolean homeOnly) {
        List<RecordingSession> sessions = loadSessions();
        for (RecordingSession s : sessions) {
            if (s.id == id) { s.homeOnly = homeOnly; break; }
        }
        JSONArray arr = new JSONArray();
        try {
            for (RecordingSession session : sessions) {
                JSONObject so = new JSONObject();
                so.put("id", session.id);
                so.put("createdAt", session.createdAt);
                so.put("title", session.title);
                so.put("homeOnly", session.homeOnly);
                JSONArray ps = new JSONArray();
                for (PointRecord p : session.points) {
                    JSONObject o = new JSONObject();
                    o.put("id", p.id);
                    o.put("x", p.x);
                    o.put("y", p.y);
                    o.put("delay", p.delayMs);
                    ps.put(o);
                }
                so.put("points", ps);
                arr.put(so);
            }
        } catch (JSONException ignore) {}
        sharedPreferences.edit().putString(KEY_SESSIONS, arr.toString()).apply();
    }

    public synchronized void saveSelectedSessionId(long id) {
        sharedPreferences.edit().putLong(KEY_SELECTED_SESSION_ID, id).apply();
    }

    public synchronized long loadSelectedSessionId() {
        return sharedPreferences.getLong(KEY_SELECTED_SESSION_ID, -1L);
    }

    public synchronized void saveSelectedPointIndex(int index) {
        sharedPreferences.edit().putInt(KEY_SELECTED_POINT_INDEX, index).apply();
    }

    public synchronized int loadSelectedPointIndex() {
        return sharedPreferences.getInt(KEY_SELECTED_POINT_INDEX, -1);
    }
}


