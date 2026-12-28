package rodada.statedump;

import com.fs.starfarer.api.Global;

import java.util.HashMap;
import java.util.Map;

final class Cfg {
    private static final String MOD = "rodada_statedump";
    private static final Map<String, Object> cache = new HashMap<String, Object>();
    private static long loaded;
    private static Boolean luna;

    private Cfg() {
    }

    private static Object get(String id, Object def) {
        long now = System.currentTimeMillis();
        if (now - loaded > 1000) {
            cache.clear();
            loaded = now;
        }
        Object v = cache.get(id);
        if (v != null) return v;
        if (luna == null) luna = Global.getSettings().getModManager().isModEnabled("lunalib");
        v = luna ? LunaBridge.get(MOD, id, def) : def;
        cache.put(id, v);
        return v;
    }

    static boolean b(String id, boolean def) {
        Object v = get(id, def);
        return v instanceof Boolean ? (Boolean) v : def;
    }

    private static final String TOGGLES = "claude_toggles.json";
    private static final String[][] CHECKS = {
            {"fleet", "fleet check when leaving a market"}, {"month", "monthly report"}, {"battle", "fight verdict"},
            {"after", "battle summary"}, {"build", "finished construction"}, {"survey", "survey verdict"},
            {"system", "system summary on entry"}, {"market", "prices and restocking when docked"}};
    private static org.json.JSONObject toggles;

    private static org.json.JSONObject toggles() {
        if (toggles != null) return toggles;
        toggles = new org.json.JSONObject();
        try {
            if (Global.getSettings().fileExistsInCommon(TOGGLES)) toggles = new org.json.JSONObject(Global.getSettings().readTextFileFromCommon(TOGGLES));
        } catch (Throwable t) { Diag.swallow(t);
        }
        return toggles;
    }

    static boolean on(String id) {
        boolean menu = b(id, true);
        org.json.JSONObject t = toggles().optJSONObject(id);
        return t != null && t.optBoolean("menu") == menu ? t.optBoolean("on") : menu;
    }

    static java.util.List<String> toggle(String raw) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        try {
            org.json.JSONObject q = new org.json.JSONObject(raw);
            String name = q.optString("check");
            for (String[] c : CHECKS) {
                String id = "sd_chk_" + c[0];
                if (q.has("on") && (name.equals("all") || name.equals(c[0]))) {
                    toggles().put(id, new org.json.JSONObject().put("on", q.getBoolean("on")).put("menu", b(id, true)));
                }
                if (name.isEmpty() || name.equals("all") || name.equals(c[0])) out.add((on(id) ? "ON   " : "OFF  ") + c[0] + ": " + c[1]);
            }
            if (q.has("on")) Global.getSettings().writeTextFileToCommon(TOGGLES, toggles().toString());
            if (out.isEmpty()) out.add("No such check: " + name);
        } catch (Throwable t) {
            Diag.swallow(t);
            out.add("Checks: could not be changed");
        }
        return out;
    }

    static int i(String id, int def) {
        Object v = get(id, def);
        return v instanceof Number ? ((Number) v).intValue() : def;
    }

    static float f(String id, float def) {
        Object v = get(id, def);
        return v instanceof Number ? ((Number) v).floatValue() : def;
    }

    static String s(String id, String def) {
        Object v = get(id, def);
        return v instanceof String ? (String) v : def;
    }

    static String advisorName() {
        String n = s("sd_adv_name", "Gamma Core").trim();
        return n.isEmpty() ? "Gamma Core" : n;
    }

    static String advisorIconPath() {
        String n = advisorName().toLowerCase();
        String p = "graphics/icons/cargo/ai_core_gamma.png";
        if (n.contains("alpha")) p = "graphics/icons/cargo/ai_core_alpha.png";
        else if (n.contains("beta")) p = "graphics/icons/cargo/ai_core_beta.png";
        else if (n.contains("omega")) p = "graphics/icons/cargo/ai_omega_core.png";
        try {
            Global.getSettings().loadTexture(p);
        } catch (Throwable t) { Diag.swallow(t);
        }
        return p;
    }

    static com.fs.starfarer.api.graphics.SpriteAPI advisorIcon() {
        try {
            return Global.getSettings().getSprite(advisorIconPath());
        } catch (Throwable t) { Diag.swallow(t);
            return null;
        }
    }

    private static String legacyStyle;

    static boolean glowStyle() {
        if (legacyStyle == null) {
            legacyStyle = "glow";
            try {
                if (Global.getSettings().getSettingsJSON().has("rodadaHighlightStyle"))
                    legacyStyle = Global.getSettings().getString("rodadaHighlightStyle");
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        String v = s("sd_hl_style", "frame".equalsIgnoreCase(legacyStyle) ? "Frame" : "Glow");
        return !"frame".equalsIgnoreCase(v.trim());
    }

    static String keyName(int code) {
        try {
            String n = org.lwjgl.input.Keyboard.getKeyName(code);
            return n == null ? "?" : n;
        } catch (Throwable t) { Diag.swallow(t);
            return "?";
        }
    }

    static String markName() {
        return keyName(keyMark());
    }

    static String askName() {
        return keyName(keyAsk());
    }

    static String pinName() {
        return keyName(keyPin());
    }

    static int keyMark() {
        return i("sd_key_mark", 67);
    }

    static int keyAsk() {
        return i("sd_key_ask", 68);
    }

    static int keyPin() {
        return i("sd_key_pin", 87);
    }
}
