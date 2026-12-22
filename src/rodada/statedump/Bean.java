package rodada.statedump;

import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.Map;

final class Bean {
    private static final String[] SKIP = {"getClass", "getSprite", "getGlow", "getLights", "getJitter", "getTexture", "getColor", "getRender",
            "getIntel", "getManager", "getMananger", "getTooltip", "getIcon", "getParticle", "getLocation", "getLastJitter", "getFader"};

    private Bean() {
    }

    static Object dump(Object o, int depth) {
        return dump(o, depth, new IdentityHashMap<Object, Boolean>());
    }

    private static Object dump(Object o, int depth, IdentityHashMap<Object, Boolean> seen) {
        if (o == null) return JSONObject.NULL;
        if (o instanceof Boolean || o instanceof Number || o instanceof String) return o;
        if (o instanceof Enum) return ((Enum<?>) o).name();
        if (o instanceof SectorEntityToken) {
            SectorEntityToken e = (SectorEntityToken) o;
            return e.getName() + (e.getStarSystem() != null ? " (" + e.getStarSystem().getBaseName() + ")" : "");
        }
        if (o instanceof MarketAPI) return "market " + ((MarketAPI) o).getName();
        if (o instanceof PersonAPI) return "person " + ((PersonAPI) o).getNameString();
        if (o instanceof FactionAPI) return "faction " + ((FactionAPI) o).getDisplayName();
        if (o instanceof CargoAPI) {
            JSONArray a = new JSONArray();
            for (CargoStackAPI s : ((CargoAPI) o).getStacksCopy()) a.put(s.getDisplayName() + " " + Math.round(s.getSize()));
            return a;
        }
        if (depth <= 0 || seen.containsKey(o)) return o.getClass().getSimpleName();
        seen.put(o, true);
        try {
            if (o instanceof Collection) {
                JSONArray a = new JSONArray();
                for (Object x : (Collection<?>) o) {
                    a.put(dump(x, depth - 1, seen));
                    if (a.length() >= 40) break;
                }
                return a;
            }
            if (o instanceof Map) {
                JSONObject m = new JSONObject();
                for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet()) {
                    m.put(String.valueOf(dump(e.getKey(), 0, seen)), dump(e.getValue(), depth - 1, seen));
                    if (m.length() >= 40) break;
                }
                return m;
            }
            JSONObject j = new JSONObject();
            j.put("_type", o.getClass().getSimpleName());
            outer:
            for (Map.Entry<String, Object> e : Refl.getters(o).entrySet()) {
                String n = "get" + Character.toUpperCase(e.getKey().charAt(0)) + e.getKey().substring(1);
                for (String s : SKIP) if (n.startsWith(s)) continue outer;
                j.put(e.getKey(), dump(e.getValue(), depth - 1, seen));
                if (j.length() >= 60) break;
            }
            return j;
        } catch (Throwable t) { Diag.swallow(t);
            return o.getClass().getSimpleName();
        } finally {
            seen.remove(o);
        }
    }

    static Object kotlinObject(String className) {
        return Refl.staticGet(className, "INSTANCE");
    }

    static Object call(Object o, String method) {
        return Refl.call(o, method);
    }
}
