package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import org.json.JSONArray;
import org.json.JSONObject;
import shipmastery.ShipMastery;
import shipmastery.mastery.MasteryDescription;
import shipmastery.mastery.MasteryEffect;
import shipmastery.util.MasteryUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class ModExtras {
    private ModExtras() {
    }

    static JSONArray shipMastery() throws Exception {
        Map<String, FleetMemberAPI> hulls = new LinkedHashMap<String, FleetMemberAPI>();
        for (FleetMemberAPI m : Global.getSector().getPlayerFleet().getFleetData().getMembersListCopy()) {
            String id = m.getHullSpec().getBaseHullId() != null ? m.getHullSpec().getBaseHullId() : m.getHullSpec().getHullId();
            if (!hulls.containsKey(id)) hulls.put(id, m);
        }
        JSONArray a = new JSONArray();
        for (FleetMemberAPI m : hulls.values()) {
            ShipHullSpecAPI spec = m.getHullSpec();
            try {
                JSONObject o = new JSONObject();
                o.put("hull", spec.getHullName());
                int level = ShipMastery.getPlayerMasteryLevel(spec);
                int max = ShipMastery.getMaxMasteryLevel(spec);
                o.put("level", level + "/" + max);
                o.put("masteryPoints", Json.round1(ShipMastery.getPlayerMasteryPoints(spec)));
                try {
                    o.put("nextLevelCost", MasteryUtils.getUpgradeCost(spec));
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
                Map<Integer, String> active = ShipMastery.getPlayerActiveMasteriesCopy(spec);
                JSONArray levels = new JSONArray();
                for (int lvl = 1; lvl <= max; lvl++) {
                    JSONObject lo = new JSONObject();
                    lo.put("level", lvl);
                    lo.put("unlocked", lvl <= level);
                    JSONObject opts = new JSONObject();
                    List<String> ids = ShipMastery.getMasteryOptionIds(spec, lvl);
                    if (ids == null) continue;
                    for (String opt : ids) {
                        StringBuilder sb = new StringBuilder();
                        try {
                            for (MasteryEffect e : ShipMastery.getMasteryEffects(spec, lvl, opt)) {
                                MasteryDescription d = e.getDescription(m.getVariant(), m);
                                if (d == null || d.text == null) continue;
                                String t;
                                try {
                                    t = d.params == null ? d.text : String.format(d.text, d.params);
                                } catch (Throwable f) { Diag.swallow(f);
                                    t = d.text;
                                }
                                sb.append(t).append(' ');
                            }
                        } catch (Throwable ignored) { Diag.swallow(ignored);
                        }
                        String key = (opt == null || opt.isEmpty() ? "default" : opt) + (opt != null && opt.equals(active.get(lvl)) ? " (active)" : "");
                        opts.put(key, sb.toString().trim());
                    }
                    lo.put("options", opts);
                    levels.put(lo);
                }
                o.put("levels", levels);
                a.put(o);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        return a;
    }
}
