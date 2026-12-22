package rodada.statedump;

import boggled.terraforming.*;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.characters.MarketConditionSpecAPI;
import org.json.JSONArray;
import org.json.JSONObject;

final class TerraformSection {
    private TerraformSection() {
    }

    static JSONArray projects(MarketAPI m) throws Exception {
        BoggledBaseTerraformingProject[] all;
        try {
            all = new BoggledBaseTerraformingProject[]{
                    new ConditionModificationAddHabitable(m), new ConditionModificationAddMildClimate(m),
                    new ConditionModificationRemoveAtmosphere(m), new ConditionModificationRemoveDenseAtmosphere(m),
                    new ConditionModificationRemoveExtremeWeather(m), new ConditionModificationRemoveIrradiated(m),
                    new ConditionModificationRemoveNoAtmosphere(m), new ConditionModificationRemoveThinAtmosphere(m),
                    new ConditionModificationRemoveToxicAtmosphere(m), new PlanetTypeChangeArid(m), new PlanetTypeChangeFrozen(m),
                    new PlanetTypeChangeJungle(m), new PlanetTypeChangeTerran(m), new PlanetTypeChangeTundra(m),
                    new PlanetTypeChangeWater(m), new ResourceImprovementFarmland(m), new ResourceImprovementOrganics(m),
                    new ResourceImprovementVolatiles(m)};
        } catch (Throwable t) { Diag.swallow(t);
            return null;
        }
        JSONArray a = new JSONArray();
        for (BoggledBaseTerraformingProject p : all) {
            try {
                JSONObject o = new JSONObject();
                o.put("project", p.getProjectName());
                o.put("days", p.getDaysRemaining());
                java.util.ArrayList<BoggledBaseTerraformingProject.TerraformingRequirementObject> req = p.getProjectRequirements();
                boolean ok = p.requirementsMet(req);
                o.put("canStart", ok);
                JSONArray missing = new JSONArray();
                for (BoggledBaseTerraformingProject.TerraformingRequirementObject r : req) {
                    if (!r.requirementMet) missing.put(r.tooltipDisplayText);
                }
                if (missing.length() > 0) o.put("missing", missing);
                o.put("adds", names(p.conditionsToAddUponCompletion()));
                o.put("removes", names(p.conditionsToRemoveUponCompletion()));
                a.put(o);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        return a;
    }

    private static JSONArray names(java.util.List<String> ids) {
        JSONArray a = new JSONArray();
        if (ids == null) return a;
        for (String id : ids) {
            MarketConditionSpecAPI s = Global.getSettings().getMarketConditionSpec(id);
            a.put(s == null ? id : s.getName());
        }
        return a;
    }
}
