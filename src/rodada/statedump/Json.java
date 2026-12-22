package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.characters.MutableCharacterStatsAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.loading.HullModSpecAPI;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;

final class Json {
    private Json() {
    }

    interface Section {
        Object get() throws Exception;
    }

    static void put(JSONObject root, String key, Section section) throws Exception {
        try {
            Object v = section.get();
            if (v != null) root.put(key, v);
        } catch (Throwable t) {
            root.put(key, "error: " + t);
        }
    }

    static double round1(float v) {
        return Math.round(v * 10f) / 10.0;
    }

    static String factionName(String id) {
        if (id == null) return null;
        FactionAPI f = Global.getSector().getFaction(id);
        return f == null ? id : f.getDisplayName();
    }

    static String hullModName(String id) {
        HullModSpecAPI spec = Global.getSettings().getHullModSpec(id);
        return spec == null ? id : spec.getDisplayName();
    }

    static boolean isDMod(String id) {
        HullModSpecAPI spec = Global.getSettings().getHullModSpec(id);
        return spec != null && spec.hasTag("dmod");
    }

    static int countDMods(FleetMemberAPI m) {
        int n = 0;
        for (String id : m.getVariant().getHullMods()) if (isDMod(id)) n++;
        return n;
    }

    static JSONArray skills(MutableCharacterStatsAPI s) throws Exception {
        JSONArray a = new JSONArray();
        for (MutableCharacterStatsAPI.SkillLevelAPI sk : s.getSkillsCopy()) {
            if (sk.getLevel() <= 0 || sk.getSkill().isAptitudeEffect()) continue;
            String id = sk.getSkill().getId();
            String nm = sk.getSkill().getName();
            if (id == null || nm == null || id.startsWith("sc_") || id.toLowerCase().contains("debug") || nm.equalsIgnoreCase("debug")) continue;
            a.put(sk.getSkill().getName() + (sk.getLevel() >= 2 ? " (elite)" : ""));
        }
        return a;
    }

    static JSONArray stacks(CargoAPI cargo, int limit) throws Exception {
        JSONArray a = new JSONArray();
        if (cargo == null) return a;
        for (CargoStackAPI s : cargo.getStacksCopy()) {
            if (a.length() >= limit) {
                Diag.note("Json.stacks", "cargo list cut at " + limit + " of " + cargo.getStacksCopy().size() + " stacks");
                break;
            }
            if (s.getSize() <= 0) continue;
            JSONObject o = new JSONObject();
            o.put("name", s.getDisplayName());
            o.put("qty", Math.round(s.getSize()));
            String kind = s.isCommodityStack() ? "commodity" : s.isWeaponStack() ? "weapon" : s.isFighterWingStack() ? "fighter" : s.isSpecialStack() ? "special" : "other";
            o.put("kind", kind);
            String sid = stackId(s);
            if (sid != null) o.put("id", sid);
            o.put("unitValue", s.getBaseValuePerUnit());
            if (s.isWeaponStack() && s.getWeaponSpecIfWeapon() != null) {
                com.fs.starfarer.api.loading.WeaponSpecAPI ws = s.getWeaponSpecIfWeapon();
                o.put("slot", ws.getSize().name() + " " + ws.getType().name());
                o.put("op", Math.round(ws.getOrdnancePointCost(null)));
            }
            a.put(o);
        }
        return a;
    }

    private static String stackId(CargoStackAPI s) {
        try {
            if (s.isCommodityStack()) return s.getCommodityId();
            if (s.isWeaponStack() && s.getWeaponSpecIfWeapon() != null) return s.getWeaponSpecIfWeapon().getWeaponId();
            if (s.isFighterWingStack() && s.getFighterWingSpecIfWing() != null) return s.getFighterWingSpecIfWing().getId();
            if (s.getHullModSpecIfHullMod() != null) return s.getHullModSpecIfHullMod().getId();
            if (s.getSpecialDataIfSpecial() != null) return s.getSpecialDataIfSpecial().getId();
        } catch (Throwable ignored) {
        }
        return null;
    }

    static JSONObject where(SectorEntityToken e) throws Exception {
        JSONObject o = new JSONObject();
        if (e == null) return o;
        o.put("entity", e.getName());
        StarSystemAPI sys = e.getStarSystem();
        o.put("system", sys == null ? "hyperspace" : sys.getName());
        SectorEntityToken pf = Global.getSector().getPlayerFleet();
        if (pf != null) o.put("distanceLY", round1(Misc.getDistanceLY(pf.getLocationInHyperspace(), e.getLocationInHyperspace())));
        return o;
    }

    static com.fs.starfarer.api.campaign.StarSystemAPI nearestSystem(com.fs.starfarer.api.campaign.SectorAPI sector, org.lwjgl.util.vector.Vector2f hyperspaceLoc) {
        com.fs.starfarer.api.campaign.StarSystemAPI best = null;
        float bd = Float.MAX_VALUE;
        for (com.fs.starfarer.api.campaign.StarSystemAPI s : sector.getStarSystems()) {
            float d = com.fs.starfarer.api.util.Misc.getDistance(hyperspaceLoc, s.getLocation());
            if (d < bd) {
                bd = d;
                best = s;
            }
        }
        return best;
    }
}
