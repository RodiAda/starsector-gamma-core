package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.api.util.Pair;
import com.fs.starfarer.api.campaign.econ.CommodityOnMarketAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.combat.MutableStat;
import com.fs.starfarer.api.combat.MutableStatWithTempMods;
import data.kaysaar.aotd.tot.misc.AoTDToolboxMisc;
import data.kaysaar.aotd.tot.scripts.commoditydata.AoTDCommodityOnMarket;
import data.kaysaar.aotd.tot.scripts.commoditydata.AoTDExcDefData;
import data.kaysaar.aotd.tot.scripts.commoditydata.AoTDIndustryAmounts;
import data.kaysaar.aotd.tot.scripts.commoditydata.AoTDSupplyDemandData;
import data.kaysaar.aotd.tot.scripts.trade.AoTDIsolationUtils;
import data.kaysaar.aotd.tot.scripts.trade.contracts.AoTDTradeContract;
import data.kaysaar.aotd.tot.scripts.trade.contracts.AoTDTradeContractManager;
import data.kaysaar.aotd.tot.scripts.trade.manager.AoTDTradeManager;
import data.kaysaar.aotd.tot.scripts.trade.models.AoTDFactionTradeData;
import data.kaysaar.aotd.tot.scripts.trade.models.AoTDMarketData;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Map;

final class TotEconomy {
    private TotEconomy() {
    }

    static JSONObject dump() throws Exception {
        JSONObject o = new JSONObject();
        AoTDTradeManager tm = AoTDTradeManager.getInstance();
        if (tm != null) {
            AoTDFactionTradeData pd = tm.getPlayerManager();
            JSONObject fac = new JSONObject();
            if (pd != null) {
                for (String c : tm.getPossibleCommoditiesDemandedOrSupplied()) {
                    int sup = pd.getFactionSupply(c), dem = pd.getFactionDemand(c);
                    if (sup == 0 && dem == 0) continue;
                    fac.put(name(c), "supply " + sup + ", demand " + dem + ", effective demand " + pd.getFactionEffectiveDemand(c));
                }
            }
            o.put("factionProduction", fac);
            JSONArray ms = new JSONArray();
            for (MarketAPI m : Misc.getPlayerMarkets(true)) {
                JSONObject mo = new JSONObject();
                mo.put("market", m.getName());
                try {
                    mo.put("isolated", AoTDIsolationUtils.isIsolated(m));
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
                AoTDMarketData md = tm.getMarketData(m);
                if (md != null) {
                    put(mo, "netProduction", md.netProductionValues);
                    put(mo, "sentToOwnColonies", md.internalSent);
                    put(mo, "receivedFromOwnColonies", md.internalReceived);
                    put(mo, "soldOutside", md.soldOutside);
                    put(mo, "remainingNet", md.remainingNet);
                    JSONObject ex = new JSONObject();
                    for (Map.Entry<String, java.util.LinkedHashMap<String, Integer>> e : md.exportedByContract.entrySet()) {
                        JSONObject x = new JSONObject();
                        for (Map.Entry<String, Integer> q : e.getValue().entrySet()) x.put(name(q.getKey()), q.getValue());
                        ex.put(e.getKey(), x);
                    }
                    if (ex.length() > 0) mo.put("exportedByContract", ex);
                }
                ms.put(mo);
            }
            o.put("colonies", ms);
        }
        AoTDTradeContractManager cm = AoTDTradeContractManager.getInstance();
        if (cm != null) {
            JSONArray act = new JSONArray();
            for (AoTDTradeContract c : cm.getActiveContracts().values()) act.put(contract(c));
            o.put("activeContracts", act);
            JSONArray off = new JSONArray();
            for (AoTDTradeContract c : cm.getCurrentlyGeneratedInBrowser().values()) off.put(contract(c));
            o.put("contractOffers", off);
        }
        try {
            o.put("productionLines", TotMarket.productionLines());
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        try {
            o.put("commodities", TotMarket.commodities());
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        o.put("note", "commodities: units per month for the whole sector and for the player, with production shares"
                + " (not export shares); productionLines: buildings of the player's colonies that have more than one"
                + " recipe, with what each recipe would make and use there at full supply; goodsValuePerMonth is"
                + " output minus input at base prices, not income");
        return o;
    }

    static JSONArray colonyCommodities(MarketAPI m) throws Exception {
        JSONArray a = new JSONArray();
        com.fs.starfarer.api.campaign.econ.SubmarketAPI lr = m.getSubmarket("local_resources");
        for (CommodityOnMarketAPI c : m.getAllCommodities()) {
            if (!(c instanceof AoTDCommodityOnMarket) || c.getCommodity().isMeta()) continue;
            AoTDCommodityOnMarket t = (AoTDCommodityOnMarket) c;
            AoTDSupplyDemandData sd = t.getSupplyDemandData();
            int sup = sd.getTotalRawUnitsFromSupply(), dem = sd.getTotalRawUnitsFromDemand();
            AoTDExcDefData ed = t.getExcDefData();
            int def = t.getDef(), exc = t.getExc();
            if (sup == 0 && dem == 0 && def == 0 && exc == 0) continue;
            JSONObject o = new JSONObject();
            o.put("commodity", c.getCommodity().getName());
            o.put("produced", sup);
            o.put("demanded", dem);
            o.put("netExport", sd.getRawNetExport());
            float trade = t.getTradeMod().getModifiedValue() + t.getTradeModPlus().getModifiedValue() + t.getTradeModMinus().getModifiedValue();
            if (Math.abs(trade) >= 1f) o.put("trade", Math.round(trade));
            if (def > 0) o.put("deficit", def);
            if (t.getDeficitQuantity() > 0) o.put("unmetAfterTrade", t.getDeficitQuantity());
            if (exc > 0) o.put("excess", exc);
            if (ed.getDeficitConsequtiveMonths() > 0) o.put("deficitMonthsInARow", ed.getDeficitConsequtiveMonths());
            int covered = 0;
            for (Map.Entry<String, MutableStat.StatMod> e : ed.deficit.getFlatMods().entrySet()) {
                if (e.getKey().contains("shortage_counter")) covered += Math.round(-e.getValue().getValue());
            }
            if (covered > 0) o.put("coveredFromStockpile", covered);
            JSONArray why = reasons(ed.deficit);
            if (why.length() > 0) o.put("deficitReasons", why);
            JSONArray ex = reasons(ed.excess);
            if (ex.length() > 0) o.put("excessReasons", ex);
            JSONObject byInd = new JSONObject();
            for (Industry ind : m.getIndustries()) {
                int d = sd.getRawDemandFromIndustry(ind), s2 = sd.getRawSupplyFromIndustry(ind), miss = sd.getRawDeficitFromIndustry(ind);
                if (d == 0 && s2 == 0) continue;
                byInd.put(ind.getCurrentName(), (s2 > 0 ? "makes " + s2 : "") + (d > 0 ? (s2 > 0 ? ", " : "") + "needs " + d + (miss > 0 ? " (missing " + miss + ")" : "") : ""));
            }
            if (byInd.length() > 0) o.put("industries", byInd);
            int add = sd.getTotalRawAdditionalDemand(m);
            if (add != 0) o.put("extraDemandFromEffects", add);
            int addp = sd.getTotalRawAdditionalProduction(m);
            if (addp != 0) o.put("extraProductionFromEffects", addp);
            if (lr != null && lr.getCargo() != null) {
                float q = lr.getCargo().getCommodityQuantity(c.getId());
                if (q >= 1f) o.put("localResources", Math.round(q));
            }
            if (t.getStocks() != 0) o.put("stocks", t.getStocks());
            a.put(o);
        }
        return a;
    }

    static int rawAmount(Industry ind, String commodity, boolean supply) {
        return supply ? AoTDIndustryAmounts.getProduction(ind, commodity) : AoTDIndustryAmounts.getDemand(ind, commodity);
    }

    static float expectedNet(MarketAPI m) {
        return AoTDToolboxMisc.getExpectedMonthlyNetIncomeFromMarket(m);
    }

    static JSONObject expectedExports(MarketAPI m) throws Exception {
        JSONObject o = new JSONObject();
        for (CommodityOnMarketAPI c : m.getAllCommodities()) {
            if (!(c instanceof AoTDCommodityOnMarket) || c.getCommodity().isMeta()) continue;
            int v = AoTDToolboxMisc.getExpectedMonthlyIncomeFromCommodity((AoTDCommodityOnMarket) c);
            if (v != 0) o.put(c.getCommodity().getName(), v);
        }
        return o;
    }

    private static JSONArray reasons(MutableStatWithTempMods st) throws Exception {
        JSONArray a = new JSONArray();
        for (Map.Entry<String, MutableStat.StatMod> e : st.getFlatMods().entrySet()) {
            MutableStat.StatMod mod = e.getValue();
            if (Math.abs(mod.getValue()) < 0.5f) continue;
            String line = e.getKey().contains("shortage_counter")
                    ? "covered from the Local Resources stockpile (billed monthly): " + Math.round(-mod.getValue())
                    : (mod.getDesc() == null ? e.getKey() : mod.getDesc()) + ": " + Math.round(mod.getValue());
            Object tm = st.getMods().get(e.getKey());
            if (tm != null) {
                Object left = Refl.field(tm, "timeRemaining");
                if (left instanceof Float) line += " (" + Math.round((Float) left) + " days left)";
            }
            a.put(line);
        }
        return a;
    }

    private static JSONObject contract(final AoTDTradeContract c) throws Exception {
        JSONObject o = new JSONObject();
        o.put("name", c.getNameOfContract());
        o.put("type", c.getContractType());
        try {
            o.put("subtype", c.getSubTypeOfContractString());
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        if (c.getFaction() != null) o.put("faction", c.getFaction().getDisplayName());
        if (c.getPerson() != null) o.put("person", c.getPerson().getNameString());
        o.put("duration", c.getDurationOfContractString());
        try {
            Pair<String, java.awt.Color> st = c.getCurrentContractStatus();
            if (st != null) o.put("status", st.one);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        if (c.isContractFrozen()) o.put("frozen", true);
        JSONObject goods = new JSONObject();
        for (Map.Entry<String, AoTDTradeContract.TradeContractData> e : c.getContractData().entrySet()) {
            AoTDTradeContract.TradeContractData d = e.getValue();
            goods.put(name(d.getCommodityId()), d.getReqMonthly() + "/month at " + Math.round(d.getCutFromBasePrice() * 100f) + "% of base price");
        }
        o.put("goodsMonthly", goods);
        JSONArray rw = new JSONArray();
        for (String k : c.getRewards().keySet()) rw.put(k);
        if (rw.length() > 0) o.put("rewards", rw);
        if (c.doesContractHavePenalty) o.put("penaltyIfBroken", true);
        o.put("allowedMissedMonths", c.getAllowedMissedTimes());
        if (c.hasCustomEffectSection()) {
            String t = UiText.render(new UiText.Painter() {
                public void paint(TooltipMakerAPI tt) {
                    c.printCustomSection(tt, 400f);
                }
            });
            if (t != null) o.put("details", t);
        }
        return o;
    }

    private static void put(JSONObject o, String key, Map<String, Integer> m) throws Exception {
        if (m == null || m.isEmpty()) return;
        JSONObject x = new JSONObject();
        for (Map.Entry<String, Integer> e : m.entrySet()) if (e.getValue() != null && e.getValue() != 0) x.put(name(e.getKey()), e.getValue());
        if (x.length() > 0) o.put(key, x);
    }

    private static String name(String id) {
        try {
            return Global.getSettings().getCommoditySpec(id).getName();
        } catch (Throwable t) { Diag.swallow(t);
            return id;
        }
    }
}
