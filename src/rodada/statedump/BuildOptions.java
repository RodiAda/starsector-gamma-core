package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.characters.AbilityPlugin;
import com.fs.starfarer.api.impl.campaign.ids.Commodities;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import org.json.JSONArray;
import org.json.JSONObject;

final class BuildOptions {
    private BuildOptions() {
    }

    private static final String[][] TYPES = {
            {"comm_relay", Tags.COMM_RELAY, "Comm relay", "Colonies in the system: makeshift +1 stability, Domain-tech +2; removes the -1 'no active comm relay' penalty. Shows remote market prices inside its range."},
            {"sensor_array", Tags.SENSOR_ARRAY, "Sensor array", "Same-faction fleets in the system: sensor range +400 (makeshift) or +700 (Domain-tech)."},
            {"nav_buoy", Tags.NAV_BUOY, "Nav buoy", "Same-faction fleets in the system: burn level +2 (makeshift) or +3 (Domain-tech)."}};

    static JSONObject inSystem(CampaignFleetAPI pf) throws Exception {
        if (pf.isInHyperspace() || !(pf.getContainingLocation() instanceof StarSystemAPI)) return null;
        StarSystemAPI sys = (StarSystemAPI) pf.getContainingLocation();
        CargoAPI c = pf.getCargo();
        boolean hasBoggled = ModSections.enabled("Terraforming & Station Construction");
        JSONObject o = new JSONObject();
        o.put("system", sys.getName());
        o.put("freeStableLocations", sys.getEntitiesWithTag(Tags.STABLE_LOCATION).size());
        JSONArray objs = new JSONArray();
        for (String[] t : TYPES) {
            JSONObject to = new JSONObject();
            to.put("type", t[2]);
            to.put("effect", t[3]);
            JSONArray existing = new JSONArray();
            for (SectorEntityToken e : sys.getEntitiesWithTag(t[1])) {
                existing.put((e.hasTag(Tags.MAKESHIFT) ? "makeshift" : "Domain-tech") + ", owner " + e.getFaction().getDisplayName());
            }
            to.put("alreadyInSystem", existing);
            to.put("makeshiftCost", cost(c, new String[]{Commodities.HEAVY_MACHINERY, Commodities.METALS, Commodities.RARE_METALS}, new int[]{15, 30, 5}));
            if (hasBoggled) {
                try {
                    if (BoggledCosts.getBooleanSetting("boggledDomainTechObjectivesEnabled")) {
                        int[] q = BoggledCosts.getQuantitiesForStableLocationConstruction(t[0]);
                        to.put("domainTechCost", cost(c, new String[]{Commodities.HEAVY_MACHINERY, Commodities.METALS, Commodities.RARE_METALS, "parts"}, q));
                        to.put("domainTechNote", "Terraforming & Station Construction: build on a stable location or upgrade an existing makeshift one from its dialog; upgrading a faction's objective changes relations by " + BoggledCosts.getIntSetting("boggledDomainTechObjectivesUpgradeRelationshipImpact"));
                    }
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
            }
            objs.put(to);
        }
        o.put("stableLocationObjectives", objs);
        if (hasBoggled) {
            try {
                if (BoggledCosts.getBooleanSetting("boggledDomainTechInactiveGateConstructionEnabled")) {
                    JSONObject g = new JSONObject();
                    g.put("cost", cost(c, new String[]{Commodities.HEAVY_MACHINERY, Commodities.METALS, Commodities.RARE_METALS, "parts"},
                            BoggledCosts.getQuantitiesForStableLocationConstruction("inactive_gate")));
                    g.put("requires", "main questline (gates) completed: " + BoggledCosts.getBooleanSetting("boggledDomainTechInactiveGateConstructionMainQuestCompletionRequired")
                            + "; your colony of size " + BoggledCosts.getIntSetting("boggledMarketSizeRequiredToBuildInactiveGate") + "+ in the system");
                    o.put("inactiveGate", g);
                }
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        if (ModSections.enabled("aotd_theory_of_toolbox")) o.put("OVERRIDDEN", "AoTD Theory of Toolbox replaces this: relays, buoys and arrays are built as system structures from the Command tab (state.systemStructures has the real prices). The costs below are the vanilla/Terraforming ones and do not apply.");
        o.put("howTo", "Stable location objectives: fly to a free stable location and interact. Resources come from fleet cargo, not colony stockpiles.");
        return o;
    }

    static JSONArray constructionAbilities(CampaignFleetAPI pf) throws Exception {
        JSONArray a = new JSONArray();
        for (String id : new String[]{"boggled_colonize_abandoned_station", "boggled_construct_astropolis_station", "boggled_construct_mining_station", "boggled_construct_siphon_station"}) {
            if (pf.getAbility(id) != null) continue;
            JSONObject o = new JSONObject();
            com.fs.starfarer.api.loading.AbilitySpecAPI spec = Global.getSettings().getAbilitySpec(id);
            o.put("name", spec == null ? id : spec.getName());
            o.put("playerHasAbility", false);
            if (ModSections.enabled("aotd_vok")) {
                try {
                    String r = AotdSection.researchUnlocking(id);
                    if (r != null) o.put("unlockedByResearch", r);
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
            }
            o.put("cost", stationCost(id));
            a.put(o);
        }
        for (final AbilityPlugin ab : pf.getAbilities().values()) {
            String id = ab.getId();
            if (id == null || !(id.startsWith("boggled_construct") || id.startsWith("boggled_colonize"))) continue;
            JSONObject o = new JSONObject();
            o.put("name", ab.getSpec().getName());
            o.put("usableHereNow", ab.isUsable());
            String t = UiText.render(new UiText.Painter() {
                public void paint(TooltipMakerAPI tt) {
                    ab.createTooltip(tt, true);
                }
            });
            if (t != null) o.put("tooltip", t);
            o.put("cost", stationCost(id));
            a.put(o);
        }
        return a;
    }

    private static JSONObject stationCost(String id) {
        JSONObject cost = new JSONObject();
        String key = id.contains("astropolis") ? "Astropolis" : id.contains("mining") ? "MiningStation" : id.contains("siphon") ? "SiphonStation" : null;
        if (key == null) return cost;
        try {
            String p = "boggled" + key + (key.equals("Astropolis") ? "StationBuild" : "Build");
            cost.put("credits", BoggledCosts.getIntSetting(p + "CreditCost"));
            cost.put("crew", BoggledCosts.getIntSetting(p + "CrewCost"));
            cost.put("heavyMachinery", BoggledCosts.getIntSetting(p + "HeavyMachineryCost"));
            cost.put("metals", BoggledCosts.getIntSetting(p + "MetalCost"));
            cost.put("transplutonics", BoggledCosts.getIntSetting(p + "TransplutonicsCost"));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        return cost;
    }

    private static JSONObject cost(CargoAPI c, String[] ids, int[] q) {
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i < ids.length && i < q.length; i++) {
                if (q[i] <= 0) continue;
                String name = Global.getSettings().getCommoditySpec(ids[i]).getName();
                o.put(name, q[i] + " (have " + Math.round(c.getCommodityQuantity(ids[i])) + ")");
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        return o;
    }
}
