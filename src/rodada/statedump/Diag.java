package rodada.statedump;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class Diag {
    private static final int MAX_SITES = 500;
    private static final Map<String, Site> sites = new HashMap<String, Site>();
    private static final long sessionStart = System.currentTimeMillis();

    private static final class Site {
        final String where;
        final String error;
        long count;
        long first;
        long last;

        Site(String where, String error, long now) {
            this.where = where;
            this.error = error;
            this.first = now;
        }
    }

    private Diag() {
    }

    static void swallow(Throwable t) {
        try {
            String where = "?";
            for (StackTraceElement e : t.getStackTrace()) {
                if (e.getClassName().startsWith("rodada.statedump")) {
                    where = e.getClassName().substring("rodada.statedump.".length()) + "." + e.getMethodName() + ":" + e.getLineNumber();
                    break;
                }
            }
            String msg = String.valueOf(t.getMessage());
            if (msg.length() > 160) msg = msg.substring(0, 160);
            String error = t.getClass().getName() + ": " + msg;
            String key = where + "|" + t.getClass().getName();
            synchronized (sites) {
                Site s = sites.get(key);
                long now = System.currentTimeMillis();
                if (s == null) {
                    if (sites.size() >= MAX_SITES) return;
                    s = new Site(where, error, now);
                    sites.put(key, s);
                }
                s.count++;
                s.last = now;
            }
        } catch (Throwable ignored) {
        }
    }

    static void note(String where, String message) {
        synchronized (sites) {
            String key = where + "|note";
            Site s = sites.get(key);
            long now = System.currentTimeMillis();
            if (s == null) {
                if (sites.size() >= MAX_SITES) return;
                s = new Site(where, message, now);
                sites.put(key, s);
            }
            s.count++;
            s.last = now;
        }
    }

    static JSONObject dump() throws Exception {
        List<Site> list;
        synchronized (sites) {
            list = new ArrayList<Site>(sites.values());
        }
        Collections.sort(list, new Comparator<Site>() {
            public int compare(Site a, Site b) {
                return Long.compare(b.count, a.count);
            }
        });
        JSONArray a = new JSONArray();
        long now = System.currentTimeMillis();
        for (Site s : list) {
            JSONObject o = new JSONObject();
            o.put("where", s.where);
            o.put("error", s.error);
            o.put("count", s.count);
            o.put("firstSecondsAgo", (now - s.first) / 1000);
            o.put("lastSecondsAgo", (now - s.last) / 1000);
            a.put(o);
        }
        JSONObject root = new JSONObject();
        root.put("note", "exceptions State Dump caught and skipped since the game started; each one is a value or item missing from a dump");
        root.put("sessionSeconds", (now - sessionStart) / 1000);
        root.put("sites", a);
        root.put("writeBudgetUsed%", Store.usedPercent());
        root.put("topWriters", Store.topWriters(12));
        return root;
    }

    static void write() {
        try {
            JSONObject d = dump();
            if (d.getJSONArray("sites").length() == 0 && Store.usedPercent() < 20) return;
            Store.write("claude_diag.json", d.toString(), false);
        } catch (Throwable ignored) {
        }
    }
}
