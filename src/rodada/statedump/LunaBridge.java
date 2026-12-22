package rodada.statedump;

import lunalib.lunaSettings.LunaSettings;

final class LunaBridge {
    private LunaBridge() {
    }

    static Object get(String mod, String id, Object def) {
        try {
            if (def instanceof Boolean) {
                Boolean v = LunaSettings.getBoolean(mod, id);
                return v == null ? def : v;
            }
            if (def instanceof Integer) {
                Integer v = LunaSettings.getInt(mod, id);
                return v == null ? def : v;
            }
            if (def instanceof Float) {
                Float v = LunaSettings.getFloat(mod, id);
                return v == null ? def : v;
            }
            String v = LunaSettings.getString(mod, id);
            return v == null ? def : v;
        } catch (Throwable t) { Diag.swallow(t);
            return def;
        }
    }
}
