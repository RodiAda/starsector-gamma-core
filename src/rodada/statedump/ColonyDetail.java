package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.SpecialItemData;
import com.fs.starfarer.api.campaign.econ.CommodityOnMarketAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.campaign.econ.SubmarketAPI;
import com.fs.starfarer.api.combat.MutableStat;
import com.fs.starfarer.api.combat.StatBonus;
import com.fs.starfarer.api.impl.campaign.ids.Commodities;
import com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathBaseManager;
import com.fs.starfarer.api.impl.campaign.intel.events.BaseEventIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.HostileActivityEventIntel;
import com.fs.starfarer.api.loading.IndustrySpecAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.impl.campaign.ids.Stats;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

final class ColonyDetail {
    private static final long HEAVY_TTL_MS = 180_000;
    private static final String[] CORES = {Commodities.GAMMA_CORE, Commodities.BETA_CORE, Commodities.ALPHA_CORE};
    private static final Map<String, Object[]> heavy = new HashMap<String, Object[]>();

    private ColonyDetail() {
    }

    static void add(final MarketAPI m, JSONObject o) throws Exception {
        Json.put(o, "stabilityBreakdown", new Json.Section() { public Object get() throws Exception { return stat(m.getStability()); } });
        Json.put(o, "accessibilityBreakdown", new Json.Section() { public Object get() throws Exception { return bonus(m.getAccessibilityMod()); } });
        Json.put(o, "growthBreakdown", new Json.Section() { public Object get() throws Exception { return stat(m.getIncoming().getWeight()); } });
        Json.put(o, "incomeMultBreakdown", new Json.Section() { public Object get() throws Exception { return stat(m.getIncomeMult()); } });
        Json.put(o, "upkeepMultBreakdown", new Json.Section() { public Object get() throws Exception { return stat(m.getUpkeepMult()); } });
        Json.put(o, "money", new Json.Section() { public Object get() throws Exception { return money(m); } });
        Json.put(o, "shortageSources", new Json.Section() { public Object get() throws Exception { return shortages(m); } });
        Json.put(o, "threats", new Json.Section() { public Object get() throws Exception { return threats(m); } });
        Json.put(o, "hazardBreakdown", new Json.Section() { public Object get() throws Exception { return EconExtras.hazard(m); } });
        Json.put(o, "shortageCountering", new Json.Section() { public Object get() throws Exception { return EconExtras.shortageCountering(m); } });
        if (ModSections.enabled("aotd_theory_of_toolbox")) Json.put(o, "totCommodities", new Json.Section() { public Object get() throws Exception { return TotEconomy.colonyCommodities(m); } });
        Json.put(o, "constructionQueue", new Json.Section() { public Object get() throws Exception {
            JSONArray q = new JSONArray();
            if (m.getConstructionQueue() != null) {
                for (com.fs.starfarer.api.impl.campaign.econ.impl.ConstructionQueue.ConstructionQueueItem it : m.getConstructionQueue().getItems()) {
                    IndustrySpecAPI sp = Global.getSettings().getIndustrySpec(it.id);
                    q.put((sp == null ? it.id : sp.getName()) + " (" + it.cost + " cr)");
                }
            }
            Object bmo = m.getMemoryWithoutUpdate().get("$bmo_queue");
            if (bmo != null) {
                JSONObject b = new JSONObject();
                b.put("queued", q);
                b.put("bmoUpgradeQueues", Bean.dump(bmo, 3));
                return b;
            }
            return q;
        } });
        Json.put(o, "cancelRefunds", new Json.Section() { public Object get() throws Exception { JSONArray r = BuildForecast.cancelRefunds(m); return r.length() == 0 ? null : r; } });
        Json.put(o, "monthForecast", new Json.Section() { public Object get() throws Exception { return MonthForecast.forMarket(m); } });
        Json.put(o, "ledger", new Json.Section() { public Object get() throws Exception { return EconExtras.ledger(m); } });
        Json.put(o, "exports", new Json.Section() { public Object get() throws Exception { return EconExtras.exports(m); } });
        try {
            o.put("groundDefenseStrength", Math.round(com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MarketCMD.getDefenderStr(m)));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        o.put("industrySlots", Misc.getNumIndustries(m) + "/" + Misc.getMaxIndustries(m));
    }

    static JSONObject plans() throws Exception {
        final String[] loggers = {"boggled", "boggled.campaign.econ.boggledTools"};
        org.apache.log4j.Level[] old = new org.apache.log4j.Level[loggers.length];
        for (int i = 0; i < loggers.length; i++) {
            org.apache.log4j.Logger l = org.apache.log4j.Logger.getLogger(loggers[i]);
            old[i] = l.getLevel();
            l.setLevel(org.apache.log4j.Level.WARN);
        }
        try {
            JSONObject out = new JSONObject();
            for (MarketAPI m : Misc.getPlayerMarkets(true)) out.put(m.getName(), plan(m));
            return out;
        } finally {
            for (int i = 0; i < loggers.length; i++) org.apache.log4j.Logger.getLogger(loggers[i]).setLevel(old[i]);
        }
    }

    private static String signature(MarketAPI m) {
        StringBuilder b = new StringBuilder();
        b.append(m.getSize()).append('|').append(m.getFactionId()).append('|');
        for (Industry ind : m.getIndustries()) {
            b.append(ind.getId()).append(ind.isBuilding() ? 'b' : '-').append(ind.isUpgrading() ? 'u' : '-')
                    .append(ind.getAICoreId()).append(ind.getSpecialItem() == null ? "" : ind.getSpecialItem().getId()).append(',');
        }
        b.append('|');
        for (com.fs.starfarer.api.campaign.econ.MarketConditionAPI c : m.getConditions()) b.append(c.getId()).append(',');
        if (m.getConstructionQueue() != null) b.append('|').append(m.getConstructionQueue().getItems().size());
        return b.toString();
    }

    private static JSONObject plan(final MarketAPI m) throws Exception {
        Object[] c = heavy.get(m.getId());
        long now = System.currentTimeMillis();
        String sig = signature(m);
        if (StateDumper.saving) return c == null ? new JSONObject() : (JSONObject) c[1];
        if (c == null || !sig.equals(c[2]) || now - (Long) c[0] > HEAVY_TTL_MS) {
            JSONObject h = new JSONObject();
            Json.put(h, "buildMenu", new Json.Section() { public Object get() throws Exception { return buildMenu(m); } });
            Json.put(h, "industryOptions", new Json.Section() { public Object get() throws Exception { return industryOptions(m); } });
            if (ModSections.enabled("Terraforming & Station Construction")) Json.put(h, "terraforming", new Json.Section() { public Object get() throws Exception { return TerraformSection.projects(m); } });
            Json.put(h, "commRelay", new Json.Section() { public Object get() throws Exception { return ColonyPlanner.relay(m); } });
            Json.put(h, "modStorages", new Json.Section() { public Object get() throws Exception { return modStorages(m); } });
            if (ModSections.enabled("IndEvo")) Json.put(h, "ruinedInfra", new Json.Section() { public Object get() throws Exception { return IndEvoSection.ruinedInfra(m); } });
            Json.put(h, "itemFit", new Json.Section() { public Object get() throws Exception { return ItemFit.forMarket(m); } });
            if (ModSections.enabled("aotd_vok")) Json.put(h, "synergies", new Json.Section() { public Object get() throws Exception { return SynergySection.forMarket(m); } });
            Json.put(h, "conditionTexts", new Json.Section() { public Object get() throws Exception { return conditionTexts(m); } });
            c = new Object[]{now, h, sig};
            heavy.put(m.getId(), c);
        }
        return (JSONObject) c[1];
    }

    static boolean addSizeLimit(MarketAPI m, JSONObject o, boolean growthFull) throws Exception {
        int limit = Misc.getMaxMarketSize(m);
        boolean capped = m.getSize() >= limit;
        o.put("maxSize", limit);
        o.put("atMaxSize", capped);
        StatBonus mods = m.getStats().getDynamic().getMod(Stats.MAX_MARKET_SIZE);
        if (!mods.isUnmodified()) {
            JSONArray a = new JSONArray();
            a.put("Base limit: " + Misc.MAX_COLONY_SIZE);
            for (MutableStat.StatMod mod : mods.getFlatBonuses().values()) a.put(line(mod, ""));
            for (MutableStat.StatMod mod : mods.getPercentBonuses().values()) a.put(line(mod, "%"));
            for (MutableStat.StatMod mod : mods.getMultBonuses().values()) a.put(line(mod, "x"));
            o.put("maxSizeBreakdown", a);
        }
        if (capped) {
            o.put("growthBlocked", "size " + m.getSize() + " is at or above this colony's limit of " + limit
                    + ": it will not grow further, whatever the growth percentage says; hazard pay brings no new size");
        } else if (growthFull) {
            o.put("growthBlocked", "growth is full but the size is below the limit of " + limit
                    + ": the size should rise on the next economy update");
        }
        return capped;
    }

    private static JSONArray stat(MutableStat s) throws Exception {
        JSONArray a = new JSONArray();
        if (s == null) return a;
        for (MutableStat.StatMod mod : s.getFlatMods().values()) a.put(line(mod, ""));
        for (MutableStat.StatMod mod : s.getPercentMods().values()) a.put(line(mod, "%"));
        for (MutableStat.StatMod mod : s.getMultMods().values()) a.put(line(mod, "x"));
        return a;
    }

    private static JSONArray bonus(StatBonus s) throws Exception {
        JSONArray a = new JSONArray();
        if (s == null) return a;
        for (MutableStat.StatMod mod : s.getFlatBonuses().values()) a.put(line(mod, "flat"));
        for (MutableStat.StatMod mod : s.getPercentBonuses().values()) a.put(line(mod, "%"));
        for (MutableStat.StatMod mod : s.getMultBonuses().values()) a.put(line(mod, "x"));
        return a;
    }

    private static String line(MutableStat.StatMod mod, String kind) {
        String d = mod.getDesc() != null && !mod.getDesc().isEmpty() ? mod.getDesc() : mod.getSource();
        float v = mod.getValue();
        String val;
        if ("x".equals(kind)) val = "x" + Json.round1(v);
        else if ("flat".equals(kind) && Math.abs(v) < 2f) val = (v >= 0 ? "+" : "") + Math.round(v * 100f) + "%";
        else val = (v >= 0 ? "+" : "") + Json.round1(v) + ("%".equals(kind) ? "%" : "");
        return d + ": " + val;
    }

    private static JSONObject money(MarketAPI m) throws Exception {
        JSONObject o = new JSONObject();
        float gross = m.getGrossIncome();
        float upkeep = m.getIndustryUpkeep();
        float net = m.getNetIncome();
        o.put("grossIncome", Math.round(gross));
        o.put("industryUpkeep", Math.round(upkeep));
        if (m.isImmigrationIncentivesOn()) o.put("immigrationIncentives", -Math.round(m.getImmigrationIncentivesCost()));
        o.put("other", Math.round(net - gross + upkeep + (m.isImmigrationIncentivesOn() ? m.getImmigrationIncentivesCost() : 0f)));
        o.put("net", Math.round(net));
        o.put("incentivesCostIfOn", Math.round(m.getImmigrationIncentivesCost()));
        o.put("note", "live game estimates; grossIncome can miss export income. For what was actually paid see ledger");
        return o;
    }

    private static JSONArray shortages(MarketAPI m) throws Exception {
        JSONArray a = new JSONArray();
        for (CommodityOnMarketAPI c : m.getAllCommodities()) {
            int demand = c.getMaxDemand();
            int avail = c.getAvailable();
            if (demand <= 0 || avail >= demand) continue;
            JSONObject o = new JSONObject();
            o.put("commodity", c.getCommodity().getName());
            o.put("demand", demand);
            o.put("available", avail);
            o.put("sources", stat(c.getAvailableStat()));
            a.put(o);
        }
        return a;
    }

    private static JSONObject threats(MarketAPI m) throws Exception {
        JSONObject o = new JSONObject();
        try {
            o.put("luddicPathInterest", Json.round1(LuddicPathBaseManager.getLuddicPathMarketInterest(m)));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        try {
            HostileActivityEventIntel ha = HostileActivityEventIntel.get();
            if (ha != null) {
                JSONObject h = new JSONObject();
                h.put("progress", ((BaseEventIntel) ha).getProgress());
                h.put("max", ((BaseEventIntel) ha).getMaxProgress());
                String text = UiText.intel(ha, true, 5);
                if (text != null) h.put("text", text);
                o.put("hostileActivity", h);
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        return o;
    }

    private static JSONObject buildMenu(MarketAPI m) throws Exception {
        JSONArray can = new JSONArray();
        JSONArray cannot = new JSONArray();
        JSONArray later = new JSONArray();
        java.util.Set<String> seen = new java.util.HashSet<String>();
        boolean aotd = ModSections.enabled("aotd_vok");
        for (IndustrySpecAPI spec : Global.getSettings().getAllIndustrySpecs()) {
            if (m.hasIndustry(spec.getId())) continue;
            Industry ind;
            try {
                ind = m.instantiateIndustry(spec.getId());
            } catch (Throwable t) { Diag.swallow(t);
                continue;
            }
            if (ind == null) continue;
            boolean ok;
            boolean show;
            try {
                ok = ind.isAvailableToBuild();
                show = ok || ind.showWhenUnavailable();
            } catch (Throwable t) { Diag.swallow(t);
                continue;
            }
            if (!show || spec.hasTag("hidden") || ind.isHidden()) continue;
            if (BuildForecast.alreadyUpgradedPast(m, spec)) continue;
            String research = null;
            if (aotd) {
                try {
                    research = AotdSection.missingResearch(spec.getId(), m);
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
            }
            if (research != null) ok = false;
            if (!seen.add(ind.getCurrentName() + ok)) continue;
            JSONObject o = new JSONObject();
            o.put("name", ind.getCurrentName());
            o.put("kind", ind.isIndustry() ? "industry" : "structure");
            try {
                o.put("cost", Math.round(ind.getBuildCost()));
                o.put("days", Math.round(ind.getBuildTime()));
                o.put("upkeepApprox", Math.round(spec.getUpkeep() * m.getUpkeepMult().getModifiedValue()));
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            try {
                BuildForecast.addMenuPlace(m, spec, o);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            if (ok) {
                try {
                    BuildForecast.addOutput(m, spec.getId(), o);
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
                try {
                    JSONArray pv = ColonyPlanner.preview(ind);
                    if (pv.length() > 0) {
                        String txt = pv.getString(0);
                        o.put("preview", txt);
                        java.util.regex.Matcher mu = java.util.regex.Pattern.compile("Monthly upkeep: ([0-9,]+)").matcher(txt);
                        if (mu.find()) {
                            o.remove("upkeepApprox");
                            o.put("upkeep", Integer.parseInt(mu.group(1).replace(",", "")));
                        }
                    }
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
                boolean steps = false;
                try {
                    steps = BuildForecast.addMissingSteps(m, spec, ind, o);
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
                (steps ? later : can).put(o);
            } else {
                if (research != null) {
                    o.put("reason", "AoTD research needed: " + research);
                } else {
                    try {
                        o.put("reason", ind.getUnavailableReason());
                    } catch (Throwable ignored) { Diag.swallow(ignored);
                    }
                }
                cannot.put(o);
            }
        }
        JSONObject o = new JSONObject();
        o.put("note", "wouldProduce/wouldConsume: output with all inputs supplied at the current size (perMonth = real units with Theory of Toolbox); menuPath: where the build menu hides it, expand the row menuRow; upgradeOf: takes that building's slot instead of a new one; onlyAsUpgrade: cannot be built directly, buildFirst lists the buildings that must be finished before it, in order, wholePathCost and wholePathDays include them");
        o.put("canBuild", can);
        if (later.length() > 0) o.put("onlyAsUpgrade", later);
        o.put("shownButLocked", cannot);
        return o;
    }

    private static JSONArray industryOptions(final MarketAPI m) throws Exception {
        JSONArray a = new JSONArray();
        for (final Industry ind : m.getIndustries()) {
            if (ind.isHidden()) continue;
            JSONObject o = new JSONObject();
            o.put("industry", ind.getCurrentName());
            if (ind.canInstallAICores()) {
                JSONObject cores = new JSONObject();
                for (final String core : CORES) {
                    String t = UiText.render(new UiText.Painter() {
                        public void paint(TooltipMakerAPI tt) {
                            ind.addAICoreSection(tt, core, Industry.AICoreDescriptionMode.MANAGE_CORE_DIALOG_LIST);
                        }
                    });
                    if (t != null) cores.put(Global.getSettings().getCommoditySpec(core).getName(), t);
                }
                o.put("aiCoreEffects", cores);
            }
            if (ind.canImprove() && !ind.isImproved()) o.put("canImproveWithStoryPoint", true);
            String tip = industryTooltip(ind);
            if (tip != null) o.put("tooltip", tip);
            a.put(o);
        }
        return a;
    }

    static final java.util.Set<String> VANILLA_SUBMARKETS = new java.util.HashSet<String>(java.util.Arrays.asList(
            "open_market", "black_market", "generic_military", "storage", "local_resources"));

    static JSONArray modStorages(MarketAPI m) throws Exception {
        JSONArray a = new JSONArray();
        for (com.fs.starfarer.api.campaign.econ.SubmarketAPI s : m.getSubmarketsCopy()) {
            if (s.getSpecId() == null || VANILLA_SUBMARKETS.contains(s.getSpecId())) continue;
            if (s.getCargoNullOk() == null) continue;
            JSONObject o = new JSONObject();
            o.put("name", s.getNameOneLine());
            o.put("id", s.getSpecId());
            JSONArray items = new JSONArray();
            for (com.fs.starfarer.api.campaign.CargoStackAPI st : s.getCargo().getStacksCopy()) {
                if (st.getSize() <= 0) continue;
                items.put(st.getDisplayName() + " x" + Math.round(st.getSize()));
            }
            if (items.length() > 0) o.put("cargo", items);
            JSONArray ships = new JSONArray();
            if (s.getCargo().getMothballedShips() != null) {
                for (com.fs.starfarer.api.fleet.FleetMemberAPI fm : s.getCargo().getMothballedShips().getMembersListCopy()) {
                    JSONObject so = new JSONObject();
                    so.put("ship", fm.getShipName());
                    so.put("hull", fm.getHullSpec().getHullName());
                    so.put("dMods", Json.countDMods(fm));
                    ships.put(so);
                }
            }
            if (ships.length() > 0) o.put("ships", ships);
            if (items.length() == 0 && ships.length() == 0) o.put("empty", true);
            a.put(o);
        }
        return a;
    }

    private static final java.util.Map<Industry, Object[]> tooltipCache = new java.util.IdentityHashMap<Industry, Object[]>();

    private static String industryTooltip(final Industry ind) {
        long now = System.currentTimeMillis();
        Object[] c = tooltipCache.get(ind);
        if (c != null && now - (Long) c[0] < 30_000L) return (String) c[1];
        MarketGuard guard = new MarketGuard(ind.getMarket());
        String t;
        try {
            t = UiText.render(new UiText.Painter() {
                public void paint(TooltipMakerAPI tt) {
                    ind.createTooltip(Industry.IndustryTooltipMode.NORMAL, tt, true);
                }
            });
        } finally {
            guard.restore();
        }
        if (tooltipCache.size() > 200) tooltipCache.clear();
        tooltipCache.put(ind, new Object[]{now, t});
        return t;
    }

    private static JSONArray conditionTexts(MarketAPI m) throws Exception {
        JSONArray a = new JSONArray();
        for (final MarketConditionAPI c : m.getConditions()) {
            if (c.getPlugin() == null) continue;
            String t = UiText.render(new UiText.Painter() {
                public void paint(TooltipMakerAPI tt) {
                    c.getPlugin().createTooltip(tt, true);
                }
            });
            if (t == null || t.trim().equals(c.getName())) continue;
            JSONObject o = new JSONObject();
            o.put("condition", c.getName());
            o.put("text", t);
            a.put(o);
        }
        return a;
    }
}
