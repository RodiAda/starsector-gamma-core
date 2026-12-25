package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.econ.CommodityMarketDataAPI;
import com.fs.starfarer.api.campaign.econ.CommodityOnMarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MonthlyReport;
import com.fs.starfarer.api.campaign.econ.SubmarketAPI;
import com.fs.starfarer.api.combat.MutableStat;
import com.fs.starfarer.api.impl.campaign.ids.Submarkets;
import com.fs.starfarer.api.impl.campaign.shared.SharedData;
import com.fs.starfarer.api.impl.campaign.submarkets.LocalResourcesSubmarketPlugin;
import com.fs.starfarer.api.plugins.SurveyPlugin;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

final class EconExtras {
    private EconExtras() {
    }

    static JSONObject hazard(MarketAPI m) throws Exception {
        JSONObject o = new JSONObject();
        MutableStat h = m.getHazard();
        o.put("total%", Math.round(m.getHazardValue() * 100f));
        o.put("base%", Math.round(h.getBaseValue() * 100f));
        JSONArray a = new JSONArray();
        for (MutableStat.StatMod mod : h.getFlatMods().values()) {
            if (Math.abs(mod.getValue()) < 0.001f) continue;
            String d = mod.getDesc() != null && !mod.getDesc().isEmpty() ? mod.getDesc() : mod.getSource();
            a.put(d + ": " + (mod.getValue() >= 0 ? "+" : "") + Math.round(mod.getValue() * 100f) + "%");
        }
        for (MutableStat.StatMod mod : h.getPercentMods().values()) {
            String d = mod.getDesc() != null && !mod.getDesc().isEmpty() ? mod.getDesc() : mod.getSource();
            a.put(d + ": " + (mod.getValue() >= 0 ? "+" : "") + Math.round(mod.getValue()) + "% of total");
        }
        for (MutableStat.StatMod mod : h.getMultMods().values()) {
            String d = mod.getDesc() != null && !mod.getDesc().isEmpty() ? mod.getDesc() : mod.getSource();
            a.put(d + ": x" + Json.round1(mod.getValue()));
        }
        o.put("sources", a);
        o.put("note", "hazard above 100% multiplies all upkeep by (hazard/100) and slows growth");
        return o;
    }

    static JSONObject shortageCountering(MarketAPI m) throws Exception {
        JSONObject o = new JSONObject();
        o.put("enabled", m.isUseStockpilesForShortages());
        SubmarketAPI sub = m.getSubmarket(Submarkets.LOCAL_RESOURCES);
        if (sub == null || !(sub.getPlugin() instanceof LocalResourcesSubmarketPlugin)) {
            o.put("note", "no local resources stockpile on this market");
            return o;
        }
        LocalResourcesSubmarketPlugin lr = (LocalResourcesSubmarketPlugin) sub.getPlugin();
        CargoAPI cargo = lr.getCargo();
        CargoAPI left = lr.getLeft();
        o.put("gameEstimateCostPerMonth", lr.getEstimatedShortageCounteringCostPerMonth());
        JSONArray covered = new JSONArray();
        for (CommodityOnMarketAPI com : m.getAllCommodities()) {
            if (com.getCommodity().isMeta()) continue;
            MutableStat.StatMod mod = com.getAvailableStat().getFlatMods().get(Submarkets.LOCAL_RESOURCES);
            if (mod == null || mod.getValue() <= 0f) continue;
            float units = LocalResourcesSubmarketPlugin.getDeficitMonthlyCommodityUnits(com);
            int price = LocalResourcesSubmarketPlugin.getStockpilingUnitPrice(com.getCommodity(), true);
            float free = left == null ? 0f : left.getCommodityQuantity(com.getId());
            JSONObject it = new JSONObject();
            it.put("commodity", com.getCommodity().getName());
            it.put("deficitCovered", Math.round(mod.getValue()));
            if (mod.getDesc() != null) it.put("game", mod.getDesc());
            it.put("unitsPerMonth", Math.round(units));
            it.put("unitPrice", price);
            it.put("costPerMonth", Math.round(Math.max(0f, units - free) * price));
            it.put("stockpile", Math.round(cargo.getCommodityQuantity(com.getId())));
            if (free >= 1f) it.put("freeUnitsDeposited", Math.round(free));
            covered.put(it);
        }
        o.put("coveredNow", covered);
        o.put("coveredNowNote", "vanilla only (with Theory of Toolbox this stays empty: see totCommodities[].coveredFromStockpile). Deficits the stockpile is filling right now; turning shortage countering off turns exactly these into real shortages. Actual billed amounts are in ledger.*.shortageCountering");
        JSONArray items = new JSONArray();
        JSONArray stock = new JSONArray();
        for (CommodityOnMarketAPI com : m.getAllCommodities()) {
            if (com.getCommodity().isMeta()) continue;
            float have = cargo.getCommodityQuantity(com.getId());
            if (com.getAvailableStat().getFlatMods().containsKey(Submarkets.LOCAL_RESOURCES)) continue;
            float units = LocalResourcesSubmarketPlugin.getDeficitMonthlyCommodityUnits(com);
            if (units > 0) {
                int price = LocalResourcesSubmarketPlugin.getStockpilingUnitPrice(com.getCommodity(), true);
                JSONObject it = new JSONObject();
                it.put("commodity", com.getCommodity().getName());
                it.put("demand", com.getMaxDemand());
                it.put("unitsPerMonth", Math.round(units));
                it.put("unitPrice", price);
                it.put("basePrice", Math.round(com.getCommodity().getBasePrice()));
                it.put("costPerMonthIfCovered", Math.round(units * price));
                it.put("stockpile", Math.round(have));
                if (left != null && left.getCommodityQuantity(com.getId()) >= 1f) it.put("freeUnitsDeposited", Math.round(left.getCommodityQuantity(com.getId())));
                it.put("monthsLeft", Json.round1(have / units));
                if (have < 1f) it.put("status", "stockpile empty: NOT covered and costs nothing; turning countering off saves nothing here");
                items.put(it);
            } else if (have >= 1f) {
                stock.put(com.getCommodity().getName() + " " + Math.round(have));
            }
        }
        o.put("uncoveredDeficits", items);
        o.put("otherStockpiled", stock);
        o.put("note", "the colony draws missing goods from its Local Resources stockpile at 10% of base price instead of suffering the shortage; units you deposit there yourself are drawn free first");
        return o;
    }

    static JSONObject ledger(MarketAPI m) throws Exception {
        SharedData sd = SharedData.getData();
        if (sd == null) return null;
        JSONObject o = new JSONObject();
        JSONObject cur = marketLedger(sd.getCurrentReport(), m);
        if (cur != null) {
            cur.put("dayOfMonth", Global.getSector().getClock().getDay());
            o.put("thisMonthSoFar", cur);
        }
        JSONObject prev = marketLedger(sd.getPreviousReport(), m);
        if (prev != null) o.put("lastMonth", prev);
        o.put("note", "real amounts billed in the game's monthly report for this colony: trust these over grossIncome, exports[].exportIncome and estimates. Most food and organics exports are paid at month end, so thisMonthSoFar understates them; monthForecast has the expected result. Shortage countering is billed only while a deficit exists, so a large thisMonthSoFar value can be a one-off (e.g. demand jumped when the colony grew) - compare with lastMonth and shortageCountering.coveredNow");
        return o;
    }

    private static MonthlyReport.FDNode child(MonthlyReport.FDNode n, String id) {
        return n == null ? null : n.getChildren().get(id);
    }

    private static JSONObject marketLedger(MonthlyReport r, MarketAPI m) throws Exception {
        if (r == null) return null;
        r.computeTotals();
        MonthlyReport.FDNode mn = child(child(r.getRoot(), MonthlyReport.OUTPOSTS), m.getId());
        if (mn == null) return null;
        JSONObject o = new JSONObject();
        o.put("income", Math.round(mn.totalIncome));
        o.put("expenses", Math.round(mn.totalUpkeep));
        o.put("net", Math.round(mn.totalIncome - mn.totalUpkeep));
        for (Map.Entry<String, MonthlyReport.FDNode> e : mn.getChildren().entrySet()) {
            MonthlyReport.FDNode c = e.getValue();
            if (Math.abs(c.totalIncome) < 1f && Math.abs(c.totalUpkeep) < 1f) continue;
            String key = e.getKey();
            if (MonthlyReport.STOCKPILING.equals(key)) key = "shortageCountering";
            else if (MonthlyReport.INCENTIVES.equals(key)) key = "immigrationIncentives";
            else if (MonthlyReport.INDUSTRIES.equals(key)) key = "industries";
            else if (MonthlyReport.EXPORTS.equals(key)) key = "exports";
            else if (MonthlyReport.ADMIN.equals(key)) key = "admin";
            else key = c.name == null ? key : c.name;
            JSONObject n = new JSONObject();
            if (c.totalIncome >= 1f) n.put("income", Math.round(c.totalIncome));
            if (c.totalUpkeep >= 1f) n.put("cost", Math.round(c.totalUpkeep));
            if (c.name != null && !c.name.equals(key)) n.put("label", c.name);
            JSONArray items = new JSONArray();
            for (MonthlyReport.FDNode g : c.getChildren().values()) {
                if (Math.abs(g.totalIncome) < 1f && Math.abs(g.totalUpkeep) < 1f) continue;
                StringBuilder sb = new StringBuilder(g.name == null ? "?" : g.name).append(":");
                if (g.totalIncome >= 1f) sb.append(" +").append(Math.round(g.totalIncome));
                if (g.totalUpkeep >= 1f) sb.append(" -").append(Math.round(g.totalUpkeep));
                items.put(sb.toString());
            }
            if (items.length() > 0) n.put("items", items);
            o.put(key, n);
        }
        return o;
    }

    static JSONArray exports(final MarketAPI m) throws Exception {
        JSONArray a = new JSONArray();
        for (CommodityOnMarketAPI com : m.getAllCommodities()) {
            if (com.getCommodity().isMeta() || com.getMaxSupply() <= 0) continue;
            JSONObject o = new JSONObject();
            o.put("commodity", com.getCommodity().getName());
            o.put("supply", com.getMaxSupply());
            o.put("localDemand", com.getMaxDemand());
            o.put("exportIncomeLive", com.getExportIncome());
            final CommodityMarketDataAPI md = com.getCommodityMarketData();
            if (md != null) {
                o.put("marketSharePercent", md.getExportMarketSharePercent(m));
                o.put("sectorMarketValue", Math.round(md.getMarketValue()));
                o.put("factionSharePercent", md.getMarketSharePercent(m.getFaction()));
                List<MarketAPI> prod = new ArrayList<MarketAPI>();
                for (MarketAPI x : md.getMarkets()) {
                    if (x != m && md.getExportMarketSharePercent(x) > 0) prod.add(x);
                }
                Collections.sort(prod, new Comparator<MarketAPI>() {
                    public int compare(MarketAPI p, MarketAPI q) {
                        return md.getExportMarketSharePercent(q) - md.getExportMarketSharePercent(p);
                    }
                });
                JSONArray top = new JSONArray();
                for (int i = 0; i < Math.min(5, prod.size()); i++) {
                    MarketAPI x = prod.get(i);
                    top.put(x.getName() + " (" + x.getFaction().getDisplayName() + ", size " + x.getSize() + "): " + md.getExportMarketSharePercent(x) + "%");
                }
                o.put("topCompetitors", top);
            }
            a.put(o);
        }
        return a;
    }

    static JSONObject surveyCost(PlanetAPI p) {
        try {
            CampaignFleetAPI fleet = Global.getSector().getPlayerFleet();
            SurveyPlugin sp = (SurveyPlugin) Global.getSettings().getNewPluginInstance("surveyPlugin");
            sp.init(fleet, p);
            JSONObject o = new JSONObject();
            JSONObject need = new JSONObject();
            boolean enough = true;
            for (Map.Entry<String, Integer> e : sp.getRequired().entrySet()) {
                int have = Math.round(fleet.getCargo().getCommodityQuantity(e.getKey()));
                if (Global.getSettings().getCommoditySpec(e.getKey()) == null) continue;
                need.put(Global.getSettings().getCommoditySpec(e.getKey()).getName(), e.getValue() + " (have " + have + ")");
                if (have < e.getValue()) enough = false;
            }
            o.put("required", need);
            o.put("canAfford", enough);
            o.put("xp", sp.getXP());
            return o;
        } catch (Throwable t) { Diag.swallow(t);
            return null;
        }
    }

    static String unknownNote() {
        return "not fully surveyed: ruins, Pre Collapse Facility and resource conditions may be hidden; their absence here means unknown, not none";
    }
}
