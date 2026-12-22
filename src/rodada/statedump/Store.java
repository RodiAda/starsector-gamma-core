package rodada.statedump;

import com.fs.starfarer.api.Global;
import org.apache.log4j.Logger;

import java.util.HashMap;
import java.util.Map;

final class Store {
    private static final Logger LOG = Global.getLogger(Store.class);
    private static final long LIMIT = 524_288_000L;
    private static final Map<String, Integer> lastHash = new HashMap<String, Integer>();
    private static final Map<String, Long> lastAt = new HashMap<String, Long>();
    private static final Map<String, long[]> byFile = new HashMap<String, long[]>();
    private static long total;
    private static int warnedTier;

    private Store() {
    }

    static long written() {
        return total;
    }

    static org.json.JSONArray topWriters(int n) throws Exception {
        java.util.List<Map.Entry<String, long[]>> l = new java.util.ArrayList<Map.Entry<String, long[]>>(byFile.entrySet());
        java.util.Collections.sort(l, new java.util.Comparator<Map.Entry<String, long[]>>() {
            public int compare(Map.Entry<String, long[]> a, Map.Entry<String, long[]> b) {
                return Long.compare(b.getValue()[0], a.getValue()[0]);
            }
        });
        org.json.JSONArray a = new org.json.JSONArray();
        for (int i = 0; i < l.size() && i < n; i++) {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("file", l.get(i).getKey());
            o.put("mb", Math.round(l.get(i).getValue()[0] / 100000.0) / 10.0);
            o.put("writes", l.get(i).getValue()[1]);
            a.put(o);
        }
        return a;
    }

    static int usedPercent() {
        return (int) (100L * total / LIMIT);
    }

    static int factor() {
        if (total < LIMIT * 4 / 10) return 1;
        if (total < LIMIT * 6 / 10) return 3;
        if (total < LIMIT * 8 / 10) return 10;
        if (total < LIMIT * 9 / 10) return 40;
        return -1;
    }

    static boolean due(String name, float baseSeconds) {
        int f = factor();
        if (f < 0) return false;
        Long at = lastAt.get(name);
        return at == null || System.currentTimeMillis() - at >= (long) (baseSeconds * 1000f * f) - 250L;
    }

    private static final int SPLIT_MIN = 3000;

    static String partName(String name, String key) {
        String base = name.endsWith(".json") ? name.substring(0, name.length() - 5) : name;
        return base + "_part_" + key.replaceAll("[^A-Za-z0-9]", "") + ".json";
    }

    static boolean writeSplit(String name, org.json.JSONObject root, boolean important) throws Exception {
        org.json.JSONArray parts = new org.json.JSONArray();
        java.util.List<String> keys = new java.util.ArrayList<String>();
        java.util.Iterator<?> it = root.keys();
        while (it.hasNext()) keys.add(String.valueOf(it.next()));
        for (String k : keys) {
            Object v = root.opt(k);
            if (!(v instanceof org.json.JSONObject) && !(v instanceof org.json.JSONArray)) continue;
            String text = v.toString();
            if (text.length() < SPLIT_MIN) continue;
            String pn = partName(name, k);
            if (!write(pn, text, important)) return false;
            root.remove(k);
            parts.put(k);
        }
        root.put("parts", parts);
        return write(name, root.toString(), important);
    }

    static org.json.JSONObject readSplit(String name) throws Exception {
        org.json.JSONObject root = new org.json.JSONObject(Global.getSettings().readTextFileFromCommon(name));
        org.json.JSONArray parts = root.optJSONArray("parts");
        if (parts == null) return root;
        root.remove("parts");
        for (int i = 0; i < parts.length(); i++) {
            String k = parts.getString(i);
            String pn = partName(name, k);
            try {
                if (!Global.getSettings().fileExistsInCommon(pn)) continue;
                String text = Global.getSettings().readTextFileFromCommon(pn).trim();
                root.put(k, text.startsWith("[") ? new org.json.JSONArray(text) : new org.json.JSONObject(text));
            } catch (Throwable t) {
                Diag.swallow(t);
            }
        }
        return root;
    }

    static void touch(String name) {
        lastAt.put(name, System.currentTimeMillis());
    }

    static boolean write(String name, String text, boolean important) {
        if (text == null) return false;
        int f = factor();
        if (f > 1 && f != warnedTier) {
            warnedTier = f;
            LOG.warn("State Dump write budget " + usedPercent() + "% used, periodic dumps slowed x" + (f < 0 ? "stop" : f));
        }
        if (f < 0 && !important) return false;
        if (total + text.length() > LIMIT - 2_000_000L) {
            if (!important || total + text.length() > LIMIT - 64_000L) return false;
        }
        lastAt.put(name, System.currentTimeMillis());
        int h = text.hashCode();
        Integer old = lastHash.get(name);
        if (old != null && old == h) return true;
        try {
            Global.getSettings().writeTextFileToCommon(name, text);
        } catch (Throwable t) {
            LOG.warn("Write failed: " + name, t);
            return false;
        }
        total += text.length();
        long[] c = byFile.get(name);
        if (c == null) byFile.put(name, c = new long[2]);
        c[0] += text.length();
        c[1]++;
        lastHash.put(name, h);
        return true;
    }
}
