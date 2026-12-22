package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CustomCampaignEntityPlugin;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import indevo.config.Setting;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class IndEvoSection {
    private static final String RUINED_INFRA = "IndEvo_RuinedInfra";
    private static final String CHAMELION = "IndEvo_ChamelionIndustry";
    private static final String UPGRADE_KEY = "$IndEvo_RuinedInfraIndId";
    private static final Set<String> ARTILLERY = new HashSet<String>(Arrays.asList("IndEvo_ArtilleryStation"));
    private static final Set<String> SPOTTERS = new HashSet<String>(Arrays.asList("IndEvo_Watchtower", "IndEvo_Lighthouse", "IndEvo_Searchlight"));
    private static final Set<String> DEFENSES = new HashSet<String>(Arrays.asList(
            "IndEvo_ArtilleryStation", "IndEvo_DestroyedArtilleryStation", "IndEvo_Watchtower", "IndEvo_Lighthouse",
            "IndEvo_Searchlight", "IndEvo_DroneNest"));
    private static final Map<SectorEntityToken, Object[]> tooltipCache = new HashMap<SectorEntityToken, Object[]>();

    private IndEvoSection() {
    }

    static JSONObject ruinedInfra(MarketAPI m) throws Exception {
        if (!m.hasIndustry(RUINED_INFRA)) return null;
        JSONObject o = new JSONObject();
        String target = m.getMemoryWithoutUpdate().getString(UPGRADE_KEY);
        if (target == null || Global.getSettings().getIndustrySpec(target) == null) {
            o.put("restoresTo", JSONObject.NULL);
            o.put("note", "the building it restores to is not picked yet");
            return o;
        }
        o.put("restoresTo", Global.getSettings().getIndustrySpec(target).getName());
        o.put("restoresToId", target);
        Industry ruin = m.getIndustry(RUINED_INFRA);
        if (ruin != null && ruin.isBuilding()) {
            o.put("restoring", ruin.getBuildOrUpgradeProgressText());
            return o;
        }
        Industry ch = m.instantiateIndustry(CHAMELION);
        o.put("how", "Upgrade the Ruined Infrastructure building in the colony screen; it turns into the restored building");
        o.put("cost", Math.round(ch.getBuildCost()));
        o.put("days", Math.round(ch.getBuildTime()));
        o.put("isIndustry", ch.isIndustry());
        if (ch.isIndustry()) o.put("needsFreeIndustrySlot", Misc.getNumIndustries(m) >= Misc.getMaxIndustries(m));
        boolean ok = ch.isAvailableToBuild();
        o.put("availableNow", ok);
        if (!ok) o.put("reason", ch.getUnavailableReason());
        o.put("restoredUpkeep", Math.round(ch.getUpkeep().getModifiedValue()));
        return o;
    }

    static JSONObject defenses(CampaignFleetAPI pf) throws Exception {
        LocationAPI loc = pf.getContainingLocation();
        if (loc == null) return null;
        float spotRange = Setting.ARTILLERY_WATCHTOWER_RANGE.value();
        JSONArray list = new JSONArray();
        boolean hostileArtillery = false, spotted = false;
        for (SectorEntityToken e : loc.getAllEntities()) {
            String type = e.getCustomEntityType();
            if (type == null || !DEFENSES.contains(type)) continue;
            boolean hostile = e.getFaction() != null && e.getFaction().isHostileTo(pf.getFaction());
            float dist = Misc.getDistance(e, pf);
            JSONObject o = new JSONObject();
            o.put("name", e.getName());
            o.put("type", type);
            if (e.getFaction() != null) o.put("owner", e.getFaction().getDisplayName());
            o.put("hostileToPlayer", hostile);
            o.put("distance", Math.round(dist));
            if (SPOTTERS.contains(type)) {
                o.put("spotRange", Math.round(spotRange));
                if (hostile && dist < spotRange) {
                    o.put("seesPlayerNow", true);
                    spotted = true;
                }
            }
            if (ARTILLERY.contains(type) && hostile) hostileArtillery = true;
            String tip = mapTooltip(e);
            if (tip != null) o.put("tooltip", tip);
            list.put(o);
        }
        if (list.length() == 0) return null;
        JSONObject r = new JSONObject();
        r.put("objects", list);
        r.put("hostileArtilleryInSystem", hostileArtillery);
        r.put("playerSpottedByHostileTower", spotted);
        r.put("artilleryMinRange", Math.round(Setting.ARTILLERY_MIN_RANGE.value()));
        r.put("rule", "Hostile artillery fires at fleets anywhere in the system once a hostile watchtower, lighthouse or lit searchlight sees them (spotRange); it does not fire near inhabited areas or closer than artilleryMinRange.");
        return r;
    }

    private static String mapTooltip(final SectorEntityToken e) {
        long now = System.currentTimeMillis();
        Object[] c = tooltipCache.get(e);
        if (c != null && now - (Long) c[0] < 30_000L) return (String) c[1];
        String t = null;
        final CustomCampaignEntityPlugin p = e.getCustomPlugin();
        if (p != null) {
            try {
                if (p.hasCustomMapTooltip()) {
                    t = UiText.render(new UiText.Painter() {
                        public void paint(TooltipMakerAPI tt) {
                            p.createMapTooltip(tt, true);
                        }
                    });
                }
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        if (tooltipCache.size() > 100) tooltipCache.clear();
        tooltipCache.put(e, new Object[]{now, t});
        return t;
    }
}
