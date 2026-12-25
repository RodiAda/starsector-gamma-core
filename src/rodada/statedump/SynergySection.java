package rodada.statedump;

import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import data.kaysaar.aotd.vok.campaign.econ.synergies.impl.sources.BaseIndustrySynergySource;
import data.kaysaar.aotd.vok.campaign.econ.synergies.models.BaseIndustrySynergy;
import data.kaysaar.aotd.vok.campaign.econ.synergies.models.IndustrySynergiesManager;
import data.kaysaar.aotd.vok.campaign.econ.synergies.models.IndustrySynergySourceAPI;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Map;

final class SynergySection {
    private static final String MAGLEV = "aotd_maglev";

    private SynergySection() {
    }

    static JSONObject forMarket(final MarketAPI m) throws Exception {
        IndustrySynergiesManager mgr = IndustrySynergiesManager.getInstance();
        if (mgr == null || mgr.getSourcesOfSynergy() == null) return null;
        JSONObject o = new JSONObject();
        JSONObject sources = new JSONObject();
        float raw = 0f;
        float maglevNow = 0f;
        for (Map.Entry<String, IndustrySynergySourceAPI> e : mgr.getSourcesOfSynergy().entrySet()) {
            String id = e.getValue().getId();
            if (!m.hasIndustry(id)) continue;
            float v = e.getValue().calculateEfficiencyFromIndustry(m.getIndustry(id), true);
            raw += v;
            if (MAGLEV.equals(id)) maglevNow = v;
            if (v != 0f) sources.put(e.getKey(), percent(v));
        }
        final float now = mgr.calculateEfficiency(m);
        o.put("efficiency%", percent(now));
        o.put("efficiencySources%", sources);
        Float projected = null;
        IndustrySynergySourceAPI maglev = mgr.getSourcesOfSynergy().get(MAGLEV);
        if (maglevNow == 0f && maglev instanceof BaseIndustrySynergySource) {
            projected = Math.max(0f, raw + ((BaseIndustrySynergySource) maglev).baseEfficiency);
            o.put("efficiencyWithMaglev%", percent(projected));
        }
        JSONArray active = new JSONArray();
        JSONArray inactive = new JSONArray();
        for (final BaseIndustrySynergy s : mgr.getSynergyScripts()) {
            try {
                if (!s.canShowSynergyInUI(m)) continue;
                boolean met = s.doesSynergyMetReq(m);
                JSONObject so = new JSONObject();
                so.put("name", s.getSynergyName());
                so.put("requires", UiText.render(new UiText.Painter() {
                    public void paint(TooltipMakerAPI t) {
                        s.printReq(t, m);
                    }
                }));
                so.put("effectNow", effect(s, m, now));
                if (projected != null) so.put("effectWithMaglev", effect(s, m, projected));
                (met ? active : inactive).put(so);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        o.put("active", active);
        o.put("inactive", inactive);
        o.put("note", "the planet's Synergies panel: bonuses scale with efficiency; an inactive synergy's effectNow is what it would give at the current efficiency once its requirements are met");
        return o;
    }

    private static int percent(float v) {
        return Math.round(v * 100f);
    }

    private static String effect(final BaseIndustrySynergy s, final MarketAPI m, final float efficiency) {
        return UiText.render(new UiText.Painter() {
            public void paint(TooltipMakerAPI t) {
                s.printEffects(t, m, efficiency);
            }
        });
    }
}
