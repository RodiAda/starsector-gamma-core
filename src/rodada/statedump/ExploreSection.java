package rodada.statedump;

import com.fs.starfarer.api.Global;

import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class ExploreSection {
    private static final Set<String> SPECIAL = new HashSet<String>(Arrays.asList(
            "derelict_cryosleeper", "coronal_tap", "inactive_gate", "derelict_gatehauler", "derelict_mothership",
            "station_research", "station_research_remnant", "station_mining", "station_mining_remnant",
            "orbital_habitat", "orbital_habitat_remnant", "derelict_survey_ship", "technology_cache", "large_cache",
            "spec_limbo_wormhole_cache", "wormhole",
            "IndEvo_GachaStation", "IndEvo_arsenalStation", "IndEvo_orbitalLaboratory", "IndEvo_abandonedPetCenter",
            "IndEvo_SubspaceStation", "IndEvo_crucible_bottom", "IndEvo_int_array", "IndEvo_pristine_int_array",
            "sotf_apromise_station", "sotf_apromise_omicron", "sotf_apromise_vena", "sotf_eradfragment", "sotf_askoniaprobe",
            "sotf_hypnosLab", "sotf_hypnosCryo", "sotf_bravoWormholeCache"));
    private static final String[] MOD_PREFIXES = {"aotd_", "bifrost_", "nid_", "rat_", "sotf_", "sms_", "wpnxt_", "ii_", "vayra_", "IndEvo_", "sc_scrapforge", "boggled_"};
    private static final String[] NOISE = {"overlay", "lights", "token", "particle", "renderer", "trail", "warning", "rock", "meteor", "dummy",
            "label", "makeshift", "scaffold", "missile", "smoke", "orbitfocus", "lightsource", "fleet_icon", "photosphere", "fracture", "drone",
            "development", "beacon", "astropolis", "gestalt", "barycenter", "vortex", "consumable", "splinter"};

    private static boolean special(String type) {
        if (SPECIAL.contains(type)) return true;
        if (type.equals("IndEvo_mine") || type.equals("IndEvo_Watchtower") || type.equals("IndEvo_Eye") || type.startsWith("IndEvo_artillery")) return false;
        boolean mod = false;
        for (String p : MOD_PREFIXES) if (type.startsWith(p)) mod = true;
        if (!mod) return false;
        String t = type.toLowerCase();
        for (String n : NOISE) if (t.contains(n)) return false;
        return true;
    }

    private static final Map<String, Integer> RES = new HashMap<String, Integer>();

    static {
        String[] tiers = {"sparse", "moderate", "abundant", "rich", "ultrarich"};
        for (int i = 0; i < tiers.length; i++) {
            RES.put("ore_" + tiers[i], i);
            RES.put("rare_ore_" + tiers[i], i + 1);
        }
        String[] t2 = {"trace", "diffuse", "abundant", "plentiful"};
        for (int i = 0; i < t2.length; i++) {
            RES.put("organics_" + t2[i], i);
            RES.put("volatiles_" + t2[i], i + 1);
        }
        String[] t3 = {"poor", "adequate", "rich", "bountiful"};
        for (int i = 0; i < t3.length; i++) RES.put("farmland_" + t3[i], i + 1);
        RES.put("ruins_scattered", 1);
        RES.put("ruins_widespread", 2);
        RES.put("ruins_extensive", 3);
        RES.put("ruins_vast", 4);
        RES.put("habitable", 2);
    }

    private ExploreSection() {
    }

    static JSONObject explore(SectorAPI sector, boolean omni) throws Exception {
        JSONObject o = new JSONObject();
        JSONArray specials = new JSONArray();
        JSONArray ruins = new JSONArray();
        JSONArray candidates = new JSONArray();
        JSONArray themed = new JSONArray();
        JSONArray unsurveyed = new JSONArray();
        for (StarSystemAPI sys : sector.getStarSystems()) {
            boolean entered = sys.isEnteredByPlayer();
            if (omni) {
                StringBuilder th = new StringBuilder();
                for (String t : sys.getTags()) if (t.startsWith("theme_")) th.append(t.substring(6)).append(' ');
                if (th.length() > 0 && (sys.hasTag(Tags.THEME_REMNANT) || sys.hasTag(Tags.THEME_DERELICT) || sys.hasTag(Tags.THEME_RUINS))) {
                    themed.put(sys.getName() + ": " + th.toString().trim() + (entered ? "" : " (never entered)"));
                }
            }
            for (SectorEntityToken e : sys.getAllEntities()) {
                String type = e.getCustomEntityType();
                if (type == null || !special(type)) continue;
                if (e.getMarket() != null && !e.getMarket().isPlanetConditionMarketOnly()) continue;
                boolean known = !e.isDiscoverable() && entered;
                if (known == omni) continue;
                JSONObject so = new JSONObject();
                so.put("name", e.getName());
                so.put("type", type);
                so.put("system", sys.getName());
                so.put("distanceLY", Json.round1(Misc.getDistanceLY(sector.getPlayerFleet().getLocationInHyperspace(), sys.getLocation())));
                if (e.hasTag(Tags.SALVAGEABLE)) so.put("salvageable", true);
                if (!SPECIAL.contains(type)) {
                    so.put("fromMod", true);
                    if (e.getFaction() != null && !"neutral".equals(e.getFaction().getId())) so.put("faction", e.getFaction().getDisplayName());
                    try {
                        com.fs.starfarer.api.loading.Description d = Global.getSettings().getDescription(e.getCustomDescriptionId() != null ? e.getCustomDescriptionId() : type, com.fs.starfarer.api.loading.Description.Type.CUSTOM);
                        if (d != null && d.hasText1() && !d.getText1().startsWith("No description")) so.put("description", d.getText1().length() > 400 ? d.getText1().substring(0, 400) + "..." : d.getText1());
                    } catch (Throwable ignored) { Diag.swallow(ignored);
                    }
                }
                specials.put(so);
            }
            for (PlanetAPI p : sys.getPlanets()) {
                if (p.isStar()) continue;
                MarketAPI m = p.getMarket();
                if (m == null || !m.isPlanetConditionMarketOnly()) continue;
                boolean surveyed = m.getSurveyLevel() == MarketAPI.SurveyLevel.FULL || m.getSurveyLevel() == MarketAPI.SurveyLevel.PRELIMINARY;
                if (!omni && !surveyed) {
                    JSONObject uo = promising(sector, sys, p, m);
                    if (uo != null) unsurveyed.put(uo);
                }
                if (surveyed == omni) continue;
                int score = 0;
                JSONArray res = new JSONArray();
                String ruinTier = null;
                for (MarketConditionAPI c : m.getConditions()) {
                    if (!omni && !c.isSurveyed() && m.getSurveyLevel() != MarketAPI.SurveyLevel.FULL) continue;
                    Integer v = RES.get(c.getId());
                    if (v != null) {
                        score += v * 10;
                        res.put(c.getName());
                    }
                    if (c.getId().startsWith("ruins_")) ruinTier = c.getName();
                }
                float hazard = m.getHazardValue();
                score -= Math.round((hazard - 1f) * 40f);
                double dist = Misc.getDistanceLY(sector.getPlayerFleet().getLocationInHyperspace(), p.getLocationInHyperspace());
                if (ruinTier != null) {
                    JSONObject ro = new JSONObject();
                    ro.put("planet", p.getName());
                    ro.put("system", sys.getName());
                    ro.put("ruins", ruinTier);
                    ro.put("explored", m.getMemoryWithoutUpdate().getBoolean("$ruinsExplored"));
                    ro.put("distanceLY", Json.round1((float) dist));
                    ruins.put(ro);
                }
                if (res.length() > 0) {
                    JSONObject co = new JSONObject();
                    co.put("planet", p.getName());
                    co.put("system", sys.getName());
                    co.put("type", p.getTypeNameWithWorld());
                    co.put("hazard%", Math.round(hazard * 100f));
                    String claim = SystemsSection.claim(p);
                    if (claim != null) co.put("claimedBy", claim);
                    co.put("resources", res);
                    co.put("score", score);
                    co.put("distanceLY", Json.round1((float) dist));
                    if (!omni) co.put("survey", m.getSurveyLevel().name());
                    candidates.put(co);
                }
            }
        }
        o.put("specialObjects", specials);
        o.put("ruins", ruins);
        o.put("colonyCandidates", top(candidates, omni ? 60 : 40));
        if (omni) o.put("themedSystems", themed);
        else {
            o.put("unsurveyedPromising", top(unsurveyed, 30));
            o.put("unsurveyedNote", "planets the player has seen but not surveyed, ranked by what the player can see: planet type, hazard, visible conditions, distance; likelyResources is what this planet type usually rolls, not a fact; a preliminary or full survey reveals the real resources");
        }
        o.put("scoreNote", "score = resource tiers x10 minus hazard above 100% x0.4; rough ranking, check conditions yourself");
        return o;
    }

    private static JSONArray top(JSONArray a, int n) throws Exception {
        java.util.List<JSONObject> l = new java.util.ArrayList<JSONObject>();
        for (int i = 0; i < a.length(); i++) l.add(a.getJSONObject(i));
        java.util.Collections.sort(l, new java.util.Comparator<JSONObject>() {
            public int compare(JSONObject x, JSONObject y) {
                return y.optInt("score") - x.optInt("score");
            }
        });
        JSONArray out = new JSONArray();
        for (int i = 0; i < Math.min(n, l.size()); i++) out.put(l.get(i));
        return out;
    }

    private static String likely(String t) {
        if (t == null) return null;
        if (t.contains("gas_giant") || t.contains("ice_giant")) return "volatiles; gas giant: no farmland, no ruins";
        if (t.startsWith("terran") || t.contains("jungle") || t.contains("water")) return "farmland, organics; often habitable";
        if (t.contains("arid") || t.contains("desert") || t.contains("tundra")) return "farmland, organics, some ore; often habitable";
        if (t.contains("rocky_metallic")) return "ore and rare ore, often rich";
        if (t.contains("lava") || t.contains("volcanic") && !t.contains("cryo")) return "ore and rare ore, often rich; high hazard";
        if (t.contains("cryovolcanic") || t.contains("frozen") || t.contains("rocky_ice")) return "volatiles, ore";
        if (t.contains("toxic")) return "organics, volatiles, ore";
        if (t.contains("irradiated")) return "ore, rare ore";
        if (t.contains("barren") || t.contains("rocky_unstable")) return "ore, rare ore";
        return null;
    }

    private static JSONObject promising(SectorAPI sector, StarSystemAPI sys, PlanetAPI p, MarketAPI m) throws Exception {
        float hazard = m.getHazardValue();
        JSONArray conds = new JSONArray();
        boolean habitable = false;
        boolean special = false;
        for (MarketConditionAPI c : m.getConditions()) {
            if (!c.isSurveyed()) continue;
            conds.put(c.getName());
            if ("habitable".equals(c.getId())) habitable = true;
            if (c.getId().startsWith("ruins_") || c.getId().contains("artillery") || c.getId().contains("solar_array") || c.getId().contains("cryosleeper") || c.getId().contains("hypershunt")) special = true;
        }
        String t = p.getTypeId();
        boolean giant = t != null && (t.contains("gas_giant") || t.contains("ice_giant"));
        if (hazard > 1.75f && !habitable && !special) return null;
        if (giant && hazard > 1.5f && !special) return null;
        int score = 0;
        if (habitable) score += 30;
        if (special) score += 20;
        if (t != null && (t.contains("rocky_metallic") || t.startsWith("terran") || t.contains("jungle") || t.contains("water"))) score += 15;
        score -= Math.round((hazard - 1f) * 40f);
        double dist = Misc.getDistanceLY(sector.getPlayerFleet().getLocationInHyperspace(), p.getLocationInHyperspace());
        score -= (int) Math.round(dist / 4.0);
        JSONObject o = new JSONObject();
        o.put("planet", p.getName());
        o.put("system", sys.getName());
        o.put("type", p.getTypeNameWithWorld());
        o.put("survey", m.getSurveyLevel().name());
        if (m.getSurveyLevel() != MarketAPI.SurveyLevel.NONE) o.put("hazard%", Math.round(hazard * 100f));
        if (conds.length() > 0) o.put("visibleConditions", conds);
        String l = likely(t);
        if (l != null) o.put("likelyResources", l);
        String claim = SystemsSection.claim(p);
        if (claim != null) o.put("claimedBy", claim);
        o.put("score", score);
        o.put("distanceLY", Json.round1((float) dist));
        JSONObject sc = EconExtras.surveyCost(p);
        if (sc != null) o.put("fullSurveyCost", sc);
        return o;
    }
}
