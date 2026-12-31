package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.econ.CommodityOnMarketAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MutableCommodityQuantity;
import com.fs.starfarer.api.loading.IndustrySpecAPI;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

final class BuildForecast {
    private static final int PLENTY = 100;

    private BuildForecast() {
    }

    static void addOutput(MarketAPI m, String industryId, JSONObject o) throws Exception {
        MarketGuard guard = new MarketGuard(m);
        MarketAPI copy = m.clone();
        copy.setSuppressedConditions(m.getSuppressedConditions());
        copy.setRetainSuppressedConditionsSetWhenEmpty(true);
        m.setRetainSuppressedConditionsSetWhenEmpty(true);
        Industry ind = copy.instantiateIndustry(industryId);
        boolean added = false;
        try {
            copy.getIndustries().add(ind);
            added = true;
            copy.clearCommodities();
            for (CommodityOnMarketAPI c : copy.getAllCommodities()) c.getAvailableStat().setBaseValue(PLENTY);
            copy.reapplyConditions();
            ind.reapply();
            JSONObject makes = amounts(ind, ind.getAllSupply(), true);
            JSONObject needs = amounts(ind, ind.getAllDemand(), false);
            if (makes.length() > 0) o.put("wouldProduce", makes);
            if (needs.length() > 0) o.put("wouldConsume", needs);
            int income = ind.getIncome().getModifiedInt();
            if (income > 0) o.put("wouldEarnFlat", income);
        } finally {
            if (added) {
                try {
                    ind.unapply();
                } finally {
                    copy.getIndustries().remove(ind);
                    PhantomListeners.detach(ind, m);
                }
            }
            m.setRetainSuppressedConditionsSetWhenEmpty(null);
            m.reapplyConditions();
            guard.restore();
        }
    }

    private static JSONObject amounts(Industry ind, List<MutableCommodityQuantity> list, boolean supply) throws Exception {
        JSONObject o = new JSONObject();
        boolean tot = ModSections.enabled("aotd_theory_of_toolbox");
        for (MutableCommodityQuantity q : list) {
            int units = q.getQuantity().getModifiedInt();
            if (units <= 0) continue;
            JSONObject e = new JSONObject();
            e.put("units", units);
            if (tot) {
                try {
                    e.put("perMonth", TotEconomy.rawAmount(ind, q.getCommodityId(), supply));
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
            }
            o.put(Global.getSettings().getCommoditySpec(q.getCommodityId()).getName(), e);
        }
        return o;
    }

    static void addMenuPlace(MarketAPI m, IndustrySpecAPI spec, JSONObject o) throws Exception {
        List<String> path = new ArrayList<String>();
        path.add(spec.getName());
        IndustrySpecAPI cur = spec;
        String replaces = null;
        for (int i = 0; i < 10 && cur != null && cur.getDowngrade() != null && !cur.getDowngrade().isEmpty(); i++) {
            IndustrySpecAPI base = Global.getSettings().getIndustrySpec(cur.getDowngrade());
            if (base == null || path.contains(base.getName())) break;
            if (replaces == null && m.hasIndustry(base.getId())) replaces = base.getName();
            path.add(0, base.getName());
            cur = base;
        }
        if (replaces != null) o.put("upgradeOf", replaces);
        if (path.size() < 2 || !(ModSections.enabled("bmo") || ModSections.enabled("aotd_vok"))) return;
        o.put("menuRow", path.get(0));
        o.put("menuPath", String.join(" > ", path));
    }

    private static List<IndustrySpecAPI> ancestors(IndustrySpecAPI spec) {
        List<IndustrySpecAPI> chain = new ArrayList<IndustrySpecAPI>();
        IndustrySpecAPI cur = spec;
        for (int i = 0; i < 10 && cur != null && cur.getDowngrade() != null && !cur.getDowngrade().isEmpty(); i++) {
            cur = Global.getSettings().getIndustrySpec(cur.getDowngrade());
            if (cur == null || chain.contains(cur) || cur == spec) break;
            chain.add(0, cur);
        }
        return chain;
    }

    static boolean alreadyUpgradedPast(MarketAPI m, IndustrySpecAPI spec) {
        for (Industry ind : m.getIndustries()) {
            for (IndustrySpecAPI a : ancestors(ind.getSpec())) {
                if (a.getId().equals(spec.getId())) return true;
            }
        }
        return false;
    }

    static boolean addMissingSteps(MarketAPI m, IndustrySpecAPI spec, Industry target, JSONObject o) throws Exception {
        List<IndustrySpecAPI> chain = ancestors(spec);
        int have = -1;
        for (int i = 0; i < chain.size(); i++) {
            if (m.hasIndustry(chain.get(i).getId())) have = i;
        }
        JSONArray first = new JSONArray();
        float cost = target.getBuildCost(), days = target.getBuildTime();
        for (int i = have + 1; i < chain.size(); i++) {
            Industry step = m.instantiateIndustry(chain.get(i).getId());
            if (step == null) continue;
            first.put(step.getCurrentName());
            cost += step.getBuildCost();
            days += step.getBuildTime();
        }
        if (first.length() == 0) return false;
        o.put("buildFirst", first);
        o.put("wholePathCost", Math.round(cost));
        o.put("wholePathDays", Math.round(days));
        return true;
    }

    static JSONArray cancelRefunds(MarketAPI m) throws Exception {
        JSONArray a = new JSONArray();
        float fraction = Global.getSettings().getFloat("industryRefundFraction");
        for (Industry ind : m.getIndustries()) {
            if (!ind.isBuilding()) continue;
            boolean upgrading = ind.isUpgrading();
            float cost = ind.getBuildCost();
            if (upgrading) {
                String up = ind.getSpec().getUpgrade();
                if (up == null || m.instantiateIndustry(up) == null) continue;
                cost = m.instantiateIndustry(up).getBuildCost();
            }
            if (cost <= 0f) continue;
            boolean started = ind.getBuildOrUpgradeProgress() > 0f;
            JSONObject o = new JSONObject();
            o.put("industry", ind.getCurrentName());
            o.put("action", upgrading ? "cancel upgrade" : "cancel construction");
            o.put("paid", Math.round(cost));
            o.put("refund", Math.round(started ? cost * fraction : cost));
            o.put("lost", Math.round(started ? cost * (1f - fraction) : 0f));
            a.put(o);
        }
        return a;
    }
}
