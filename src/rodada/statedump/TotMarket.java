package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.econ.CommodityOnMarketAPI;
import com.fs.starfarer.api.campaign.econ.CommoditySpecAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.util.Misc;
import data.kaysaar.aotd.tot.events.AoTDTradeDemandEvent;
import data.kaysaar.aotd.tot.events.AoTDTradeDemandIntel;
import data.kaysaar.aotd.tot.misc.AoTDToolboxMisc;
import data.kaysaar.aotd.tot.recipes.AoTDIndustryRecipeManager;
import data.kaysaar.aotd.tot.recipes.AoTDIndustryRecipePlugin;
import data.kaysaar.aotd.tot.recipes.AoTDProductionLine;
import data.kaysaar.aotd.tot.recipes.AoTDProductionLineManager;
import data.kaysaar.aotd.tot.scripts.commoditydata.AoTDCommodityOnMarket;
import data.kaysaar.aotd.tot.scripts.commoditydata.AoTDSupplyDemandData;
import data.kaysaar.aotd.tot.scripts.trade.manager.AoTDTradeManager;
import data.kaysaar.aotd.tot.scripts.trade.models.AoTDFactionTradeData;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class TotMarket {
    private static final int TOP = 4;
    private static final int HISTORY = 6;
    private static final long LINE_TTL_MS = 300_000;

    private static final Map<String, Object[]> lineCache = new HashMap<String, Object[]>();

    private TotMarket() {
    }

    static JSONArray commodities() throws Exception {
        AoTDTradeManager tm = AoTDTradeManager.getInstance();
        if (tm == null) return null;
        AoTDFactionTradeData own = tm.getPlayerManager();
        List<MarketAPI> markets = Global.getSector().getEconomy().getMarketsCopy();
        Map<String, JSONArray> events = demandEvents();
        JSONArray out = new JSONArray();
        for (String id : tm.getPossibleCommoditiesDemandedOrSupplied()) {
            CommoditySpecAPI spec = Global.getSettings().getCommoditySpec(id);
            if (spec == null || spec.isMeta()) continue;
            Sums s = new Sums();
            for (MarketAPI m : markets) s.add(m, id);
            if (s.made == 0 && s.needed == 0) continue;
            JSONObject o = new JSONObject();
            o.put("commodity", spec.getName());
            o.put("basePrice", Math.round(spec.getBasePrice()));
            o.put("sectorProduces", s.made);
            o.put("sectorNeeds", s.needed);
            o.put("sectorBalance", s.made - s.needed);
            o.put("youProduce", s.ownMade);
            o.put("youNeed", s.ownNeeded);
            if (s.made > 0) o.put("yourProductionShare%", Math.round(1000.0 * s.ownMade / s.made) / 10.0);
            if (s.ownIncome != 0) o.put("yourExportIncomeEstimate", s.ownIncome);
            if (s.ownUnmet.length() > 0) o.put("yourUnmetDemand", s.ownUnmet);
            if (s.ownStock > 0) o.put("inYourLocalResources", s.ownStock);
            JSONArray top = s.top();
            if (top.length() > 0) o.put("topProducers", top);
            if (own != null) {
                JSONArray h = tail(own.getProductionFromMonths(id));
                if (h.length() > 0) o.put("yourProductionByMonth", h);
            }
            if (events.containsKey(id)) o.put("demandEvents", events.get(id));
            out.put(o);
        }
        return out;
    }

    private static final class Sums {
        long made, needed, ownMade, ownNeeded, ownIncome, ownStock;
        final JSONObject ownUnmet = new JSONObject();
        final Map<FactionAPI, Long> byFaction = new HashMap<FactionAPI, Long>();

        void add(MarketAPI m, String id) throws Exception {
            CommodityOnMarketAPI c = m.getCommodityData(id);
            if (!(c instanceof AoTDCommodityOnMarket)) return;
            AoTDCommodityOnMarket t = (AoTDCommodityOnMarket) c;
            AoTDSupplyDemandData sd = t.getSupplyDemandData();
            int sup = sd.getTotalRawUnitsFromSupply(), dem = sd.getTotalRawUnitsFromDemand();
            made += sup;
            needed += dem;
            if (sup > 0 && !m.isHidden()) byFaction.merge(m.getFaction(), (long) sup, Long::sum);
            if (!m.isPlayerOwned()) return;
            ownMade += sup;
            ownNeeded += dem;
            ownIncome += AoTDToolboxMisc.getExpectedMonthlyIncomeFromCommodity(t);
            if (t.getDef() > 0) ownUnmet.put(m.getName(), t.getDef());
            if (m.hasSubmarket("local_resources") && m.getSubmarket("local_resources").getCargo() != null) {
                ownStock += Math.round(m.getSubmarket("local_resources").getCargo().getCommodityQuantity(id));
            }
        }

        JSONArray top() {
            List<Map.Entry<FactionAPI, Long>> l = new ArrayList<Map.Entry<FactionAPI, Long>>(byFaction.entrySet());
            l.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
            JSONArray a = new JSONArray();
            for (int i = 0; i < l.size() && i < TOP; i++) {
                a.put(l.get(i).getKey().getDisplayName() + ": " + Math.round(100.0 * l.get(i).getValue() / made) + "%");
            }
            return a;
        }
    }

    private static JSONArray tail(List<Integer> l) {
        JSONArray a = new JSONArray();
        if (l == null) return a;
        for (int i = Math.max(0, l.size() - HISTORY); i < l.size(); i++) a.put(l.get(i));
        return a;
    }

    private static Map<String, JSONArray> demandEvents() {
        Map<String, JSONArray> out = new HashMap<String, JSONArray>();
        for (IntelInfoPlugin i : Global.getSector().getIntelManager().getIntel(AoTDTradeDemandIntel.class)) {
            try {
                AoTDTradeDemandIntel in = (AoTDTradeDemandIntel) i;
                AoTDTradeDemandEvent.Target t = in.getEventData();
                if (t == null || in.isEnded() || in.isEnding()) continue;
                String where = t.marketName != null ? t.marketName
                        : t.factionId != null ? Global.getSector().getFaction(t.factionId).getDisplayName() : "whole sector";
                String line = where + ": demand +" + t.percent + "%";
                if (in.getOrder() != null) line += ", " + in.getOrder().monthsRemaining + " months left";
                out.computeIfAbsent(t.commodityId, k -> new JSONArray()).put(line);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        return out;
    }

    static JSONArray productionLines() throws Exception {
        AoTDIndustryRecipeManager rm = AoTDIndustryRecipeManager.getInstance();
        JSONArray out = new JSONArray();
        if (rm == null) return out;
        for (MarketAPI m : Misc.getPlayerMarkets(true)) {
            for (Industry ind : m.getIndustries()) {
                List<AoTDIndustryRecipePlugin> recipes = rm.getRecipesForIndustry(ind.getSpec().getId());
                if (recipes.isEmpty()) continue;
                try {
                    out.put(line(rm, m, ind, recipes));
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
            }
        }
        return out;
    }

    private static JSONObject line(AoTDIndustryRecipeManager rm, MarketAPI m, Industry ind,
                                   List<AoTDIndustryRecipePlugin> recipes) throws Exception {
        AoTDIndustryRecipePlugin active = rm.getActiveRecipe(ind);
        JSONObject o = new JSONObject();
        o.put("market", m.getName());
        o.put("industry", ind.getCurrentName());
        o.put("activeRecipe", active == null ? "Default" : active.getName());
        if (AoTDProductionLineManager.isAwaitingAllocation(ind)) o.put("changeWaitsForNextAllocation", true);
        JSONArray opts = new JSONArray();
        opts.put(option(m, ind, null));
        for (AoTDIndustryRecipePlugin r : recipes) {
            if (r.isVisibleInListOfRecipes(ind)) opts.put(option(m, ind, r));
        }
        o.put("recipes", opts);
        return o;
    }

    private static JSONObject option(MarketAPI m, Industry ind, AoTDIndustryRecipePlugin r) throws Exception {
        String recipeId = r == null ? null : r.getId();
        String key = m.getId() + "|" + m.getSize() + "|" + ind.getSpec().getId() + "|" + recipeId;
        long now = System.currentTimeMillis();
        Object[] c = lineCache.get(key);
        if (c == null || now - (Long) c[1] > LINE_TTL_MS) {
            c = new Object[]{new AoTDProductionLine(ind.getSpec(), recipeId, ind), now};
            if (lineCache.size() > 200) lineCache.clear();
            lineCache.put(key, c);
        }
        AoTDProductionLine l = (AoTDProductionLine) c[0];
        JSONObject o = new JSONObject();
        o.put("name", r == null ? "Default" : r.getName());
        if (r != null) {
            String why = AoTDProductionLineManager.getUnavailableReason(r, ind);
            if (why != null) o.put("unavailable", why);
        }
        if (l.error != null) {
            o.put("error", l.error);
            return o;
        }
        o.put("produces", named(l.production));
        o.put("consumes", named(l.demand));
        o.put("goodsValuePerMonth", Math.round(l.getValue(false) - l.getValue(true)));
        return o;
    }

    private static JSONObject named(Map<String, Integer> q) throws Exception {
        JSONObject o = new JSONObject();
        for (Map.Entry<String, Integer> e : q.entrySet()) {
            CommoditySpecAPI s = Global.getSettings().getCommoditySpec(e.getKey());
            o.put(s == null ? e.getKey() : s.getName(), e.getValue());
        }
        return o;
    }
}
