package rodada.statedump;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.JumpPointAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;

final class SystemSection {
    private SystemSection() {
    }

    static JSONObject system(SectorAPI sector) throws Exception {
        CampaignFleetAPI pf = sector.getPlayerFleet();
        if (!(pf.getContainingLocation() instanceof StarSystemAPI)) return null;
        StarSystemAPI sys = (StarSystemAPI) pf.getContainingLocation();
        JSONObject o = new JSONObject();
        o.put("name", sys.getName());
        if (sys.getStar() != null) o.put("star", sys.getStar().getTypeNameWithWorld());
        o.put("type", String.valueOf(sys.getType()));
        if (sys.getConstellation() != null) o.put("constellation", sys.getConstellation().getName());
        if (sys.getCenter() != null && SystemsSection.claim(sys.getCenter()) != null) o.put("claimedBy", SystemsSection.claim(sys.getCenter()));
        o.put("stableLocationsFree", Misc.getNumStableLocations(sys));
        JSONArray planets = new JSONArray();
        for (PlanetAPI p : sys.getPlanets()) {
            if (p.isStar()) continue;
            JSONObject po = new JSONObject();
            po.put("name", p.getName());
            po.put("type", p.getTypeNameWithWorld());
            po.put("distance", Math.round(Misc.getDistance(pf, p)));
            String claim = SystemsSection.claim(p);
            if (claim != null) po.put("claimedBy", claim);
            MarketAPI m = p.getMarket();
            if (m != null && !m.isPlanetConditionMarketOnly()) {
                po.put("owner", m.getFaction().getDisplayName());
                po.put("size", m.getSize());
            } else if (m != null) {
                po.put("survey", String.valueOf(m.getSurveyLevel()));
                po.put("hazard%", Math.round(m.getHazardValue() * 100f));
                JSONArray conds = new JSONArray();
                for (MarketConditionAPI c : m.getConditions()) {
                    if (c.isSurveyed() || m.getSurveyLevel() == MarketAPI.SurveyLevel.FULL) conds.put(c.getName());
                }
                if (conds.length() > 0) po.put("conditions", conds);
                if (m.getSurveyLevel() != MarketAPI.SurveyLevel.FULL) {
                    po.put("conditionsComplete", false);
                    po.put("conditionsNote", EconExtras.unknownNote());
                    JSONObject sc = EconExtras.surveyCost(p);
                    if (sc != null) po.put("fullSurveyCost", sc);
                }
            }
            planets.put(po);
        }
        o.put("planets", planets);
        JSONArray other = new JSONArray();
        for (SectorEntityToken e : sys.getAllEntities()) {
            if (e instanceof PlanetAPI || e instanceof CampaignFleetAPI) continue;
            String t = e.getCustomEntityType();
            if (e instanceof JumpPointAPI) t = "jump_point";
            if (t == null) continue;
            if (t.contains("debris") || t.contains("wreck") || t.contains("orbital_junk") || t.contains("asteroid")) continue;
            if (!e.isVisibleToPlayerFleet() && e.isDiscoverable()) continue;
            JSONObject eo = new JSONObject();
            eo.put("name", e.getName());
            eo.put("type", t);
            if (e.getFaction() != null && !"neutral".equals(e.getFaction().getId())) eo.put("faction", e.getFaction().getDisplayName());
            eo.put("distance", Math.round(Misc.getDistance(pf, e)));
            other.put(eo);
        }
        o.put("objects", other);
        return o;
    }
}
