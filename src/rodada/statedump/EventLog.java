package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BaseCampaignEventListener;
import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class EventLog extends BaseCampaignEventListener {
    static final String FILE_NAME = "claude_events.json";
    private static final int MAX_EVENTS = 800;
    private static final int TRIM_SLACK = 100;
    private static final int TAIL_MAX = 200;
    private static final int TAIL_KEEP = 50;
    private int archived;

    private final String playerName;
    private JSONArray events = new JSONArray();
    private boolean dirty = false;
    private Map<String, String> ships;
    private Map<String, String> marketOwners;
    private Set<String> colonies;
    private int level = -1;
    private JSONArray history = new JSONArray();
    private JSONArray monthly = new JSONArray();
    private String lastDay;
    private float lastCredits = -1f;
    private float lastSupplies = -1f;
    private float lastFuel = -1f;
    private int lastCrew = -1;

    EventLog() {
        super(false);
        playerName = Global.getSector().getPlayerPerson().getNameString();
        try {
            if (Global.getSettings().fileExistsInCommon(FILE_NAME)) {
                JSONObject old = Store.readSplit(FILE_NAME);
                if (playerName.equals(old.optString("player"))) {
                    events = old.getJSONArray("events");
                    JSONArray arch = old.optJSONArray("eventsArchive");
                    if (arch != null) {
                        JSONArray all = new JSONArray();
                        for (int i = 0; i < arch.length(); i++) all.put(arch.get(i));
                        for (int i = 0; i < events.length(); i++) all.put(events.get(i));
                        events = all;
                    }
                    if (old.has("dailyHistory")) history = old.getJSONArray("dailyHistory");
                    if (old.has("monthlyHistory")) monthly = old.getJSONArray("monthlyHistory");
                }
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        add("game loaded", null);
    }

    void add(String what, JSONObject details) {
        try {
            JSONObject e = new JSONObject();
            e.put("date", Global.getSector().getClock().getDateString());
            e.put("realMillis", System.currentTimeMillis());
            e.put("event", what);
            if (details != null) e.put("details", details);
            events.put(e);
            if (events.length() > MAX_EVENTS + TRIM_SLACK) {
                int cut = events.length() - MAX_EVENTS;
                JSONArray trimmed = new JSONArray();
                for (int i = cut; i < events.length(); i++) trimmed.put(events.get(i));
                events = trimmed;
                archived = Math.max(0, archived - cut);
            }
            dirty = true;
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }

    void poll(SectorAPI sector) {
        Map<String, String> nowShips = new HashMap<String, String>();
        for (FleetMemberAPI m : sector.getPlayerFleet().getFleetData().getMembersListCopy()) {
            nowShips.put(m.getId(), m.getHullSpec().getHullName() + " \"" + m.getShipName() + "\"");
        }
        if (ships != null) {
            for (Map.Entry<String, String> e : ships.entrySet()) {
                if (nowShips.containsKey(e.getKey())) continue;
                String place = null;
                try {
                    place = StorageSection.whereIsShip(sector, e.getKey());
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
                add(place == null ? "ship left fleet (lost or sold): " + e.getValue() : "ship stored at " + place + ": " + e.getValue(), null);
            }
            for (Map.Entry<String, String> e : nowShips.entrySet()) if (!ships.containsKey(e.getKey())) add("ship joined fleet: " + e.getValue(), null);
        }
        ships = nowShips;

        Map<String, String> nowOwners = new HashMap<String, String>();
        for (MarketAPI m : sector.getEconomy().getMarketsCopy()) {
            if (!m.isHidden()) nowOwners.put(m.getId(), m.getFactionId());
        }
        if (marketOwners != null) {
            for (Map.Entry<String, String> e : nowOwners.entrySet()) {
                String before = marketOwners.get(e.getKey());
                if (before != null && !before.equals(e.getValue())) {
                    MarketAPI m = sector.getEconomy().getMarket(e.getKey());
                    add("market changed hands: " + (m == null ? e.getKey() : m.getName()) + " " + Json.factionName(before) + " -> " + Json.factionName(e.getValue()), null);
                }
            }
            for (String id : marketOwners.keySet()) {
                if (!nowOwners.containsKey(id)) add("market gone or decivilized: " + id, null);
            }
        }
        marketOwners = nowOwners;

        Set<String> nowColonies = new HashSet<String>();
        for (MarketAPI m : Misc.getPlayerMarkets(true)) nowColonies.add(m.getName());
        if (colonies != null) {
            for (String c : nowColonies) if (!colonies.contains(c)) add("colony gained: " + c, null);
            for (String c : colonies) if (!nowColonies.contains(c)) add("colony lost: " + c, null);
        }
        colonies = nowColonies;

        com.fs.starfarer.api.campaign.CargoAPI cargo = sector.getPlayerFleet().getCargo();
        lastCredits = cargo.getCredits().get();
        lastSupplies = cargo.getSupplies();
        lastFuel = cargo.getFuel();
        lastCrew = cargo.getCrew();
        String day = sector.getClock().getDateString();
        if (!day.equals(lastDay)) {
            lastDay = day;
            try {
                JSONObject h = new JSONObject();
                h.put("date", day);
                h.put("credits", Math.round(lastCredits));
                h.put("supplies", Math.round(lastSupplies));
                h.put("fuel", Math.round(lastFuel));
                h.put("fleetPoints", sector.getPlayerFleet().getFleetPoints());
                h.put("level", sector.getPlayerPerson().getStats().getLevel());
                JSONObject cols = new JSONObject();
                for (MarketAPI cm : Misc.getPlayerMarkets(true)) {
                    JSONObject co = new JSONObject();
                    co.put("size", cm.getSize());
                    co.put("stability", Math.round(cm.getStabilityValue()));
                    co.put("net", Math.round(cm.getNetIncome()));
                    try {
                        co.put("income", Math.round(cm.getGrossIncome()));
                        co.put("upkeep", Math.round(cm.getIndustryUpkeep()));
                        co.put("accessibility%", Math.round(cm.getAccessibilityMod().computeEffective(0f) * 100f));
                        float min = com.fs.starfarer.api.impl.campaign.population.CoreImmigrationPluginImpl.getWeightForMarketSizeStatic(cm.getSize());
                        float max = com.fs.starfarer.api.impl.campaign.population.CoreImmigrationPluginImpl.getWeightForMarketSizeStatic(cm.getSize() + 1);
                        co.put("growth%", Math.round(100f * (cm.getPopulation().getWeightValue() - min) / Math.max(1f, max - min)));
                    } catch (Throwable ignored) { Diag.swallow(ignored);
                    }
                    cols.put(cm.getName(), co);
                }
                if (cols.length() > 0) h.put("colonies", cols);
                if (history.length() == 0 || !day.equals(history.getJSONObject(history.length() - 1).optString("date"))) history.put(h);
                recordMonth(sector, cols);
                if (history.length() > DAILY_DAYS) history = thin(history);
                dirty = true;
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }

        pollColonies();
        pollResearch();

        int nowLevel = sector.getPlayerPerson().getStats().getLevel();
        if (level >= 0 && nowLevel > level) add("player reached level " + nowLevel, null);
        level = nowLevel;
    }

    private Map<String, String> colonyFacts;
    private Set<String> researched;
    private Set<String> projects;

    private void pollColonies() {
        Map<String, String> now = new HashMap<String, String>();
        for (MarketAPI m : Misc.getPlayerMarkets(true)) {
            String c = m.getName() + ": ";
            now.put(c + "size", String.valueOf(m.getSize()));
            int st = Math.round(m.getStabilityValue());
            now.put(c + "stability band", st <= 2 ? "critical (0-2)" : st <= 4 ? "low (3-4)" : st <= 7 ? "ok (5-7)" : "high (8+)");
            for (com.fs.starfarer.api.campaign.econ.Industry ind : m.getIndustries()) {
                if (ind.isHidden()) continue;
                String state = ind.isBuilding() ? "building" : ind.isUpgrading() ? "upgrading" : ind.isDisrupted() ? "disrupted" : ind.isFunctional() ? "working" : "not functional";
                now.put(c + ind.getCurrentName(), state);
                if (ind.getAICoreId() != null) now.put(c + ind.getCurrentName() + " AI core", ind.getAICoreId());
            }
            for (com.fs.starfarer.api.campaign.econ.CommodityOnMarketAPI cm : m.getAllCommodities()) {
                if (cm.getMaxDemand() > 0 && cm.getAvailable() < cm.getMaxDemand()) now.put(c + "shortage of " + cm.getCommodity().getName(), "yes");
            }
        }
        if (colonyFacts != null) {
            for (Map.Entry<String, String> e : now.entrySet()) {
                String before = colonyFacts.get(e.getKey());
                if (before == null) add("colony: " + e.getKey() + " -> " + e.getValue(), null);
                else if (!before.equals(e.getValue())) add("colony: " + e.getKey() + " " + before + " -> " + e.getValue(), null);
            }
            for (String k : colonyFacts.keySet()) {
                if (!now.containsKey(k)) add("colony: " + k + " ended (" + colonyFacts.get(k) + " -> gone)", null);
            }
        }
        colonyFacts = now;
    }

    private void pollResearch() {
        Set<String> nowDone = new HashSet<String>();
        if (ModSections.enabled("aotd_vok")) {
            try {
                nowDone.addAll(AotdSection.researchedNames());
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        if (researched != null) {
            for (String r : nowDone) if (!researched.contains(r)) add("research finished: " + r, null);
        }
        researched = nowDone;
        Set<String> nowProj = new HashSet<String>();
        for (com.fs.starfarer.api.campaign.comm.IntelInfoPlugin i : Global.getSector().getIntelManager().getIntel()) {
            String n = i.getClass().getName().toLowerCase();
            if (i.isEnded() || !(n.contains("terraform") || n.contains("boggled"))) continue;
            try {
                nowProj.add(i.getSmallDescriptionTitle());
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        if (projects != null) {
            for (String p : nowProj) if (!projects.contains(p)) add("project started: " + p, null);
            for (String p : projects) if (!nowProj.contains(p)) add("project finished or cancelled: " + p, null);
        }
        projects = nowProj;
    }

    private void recordMonth(SectorAPI sector, JSONObject cols) {
        try {
            com.fs.starfarer.api.campaign.econ.MonthlyReport r = com.fs.starfarer.api.impl.campaign.shared.SharedData.getData().getPreviousReport();
            if (r == null || r.getTimestamp() == 0L) return;
            if (monthly.length() > 0 && monthly.getJSONObject(monthly.length() - 1).optLong("reportTimestamp") == r.getTimestamp()) return;
            JSONObject m = ExtraSections.report(r);
            m.put("reportTimestamp", r.getTimestamp());
            m.put("recordedOn", sector.getClock().getDateString());
            m.put("creditsAfter", Math.round(sector.getPlayerFleet().getCargo().getCredits().get()));
            if (cols.length() > 0) m.put("colonies", cols);
            monthly.put(m);
            if (monthly.length() > 36) {
                JSONArray t = new JSONArray();
                for (int i = monthly.length() - 36; i < monthly.length(); i++) t.put(monthly.get(i));
                monthly = t;
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }

    private static final int DAILY_DAYS = 90;
    private static final int WEEKLY_KEEP = 40;

    private static JSONArray thin(JSONArray h) throws Exception {
        int cut = h.length() - DAILY_DAYS;
        java.util.List<Object> older = new java.util.ArrayList<Object>();
        for (int i = 0; i < cut; i++) {
            String d = h.getJSONObject(i).optString("date");
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\w+ (\\d+),").matcher(d);
            if (m.find()) {
                int day = Integer.parseInt(m.group(1));
                if (day == 1 || day == 8 || day == 15 || day == 22) older.add(h.get(i));
            }
        }
        JSONArray t = new JSONArray();
        for (int i = Math.max(0, older.size() - WEEKLY_KEEP); i < older.size(); i++) t.put(older.get(i));
        for (int i = cut; i < h.length(); i++) t.put(h.get(i));
        return t;
    }

    void flush() throws Exception {
        flush(false);
    }

    void flush(boolean force) throws Exception {
        if (!dirty || (!force && !Store.due(FILE_NAME, 15f))) return;
        if (events.length() - archived > TAIL_MAX) archived = Math.max(0, events.length() - TAIL_KEEP);
        JSONArray archive = new JSONArray();
        JSONArray tail = new JSONArray();
        for (int i = 0; i < events.length(); i++) (i < archived ? archive : tail).put(events.get(i));
        JSONObject parts = new JSONObject();
        parts.put("eventsArchive", archive);
        parts.put("monthlyHistory", monthly);
        String daily = Store.partName(FILE_NAME, "dailyHistory");
        if (force || Store.due(daily, 60f)) parts.put("dailyHistory", history);
        JSONArray names = new JSONArray();
        boolean ok = true;
        java.util.Iterator<?> it = parts.keys();
        while (it.hasNext()) {
            String k = (String) it.next();
            ok &= Store.write(Store.partName(FILE_NAME, k), parts.get(k).toString(), force);
        }
        names.put("eventsArchive").put("monthlyHistory").put("dailyHistory");
        JSONObject root = new JSONObject();
        root.put("player", playerName);
        root.put("events", tail);
        root.put("eventsNote", "newest events; older ones are in eventsArchive (the loader puts them back in front)");
        root.put("parts", names);
        if (ok && Store.write(FILE_NAME, root.toString(), force) && parts.has("dailyHistory")) dirty = false;
    }

    private static JSONArray losses(java.util.List<CampaignFleetAPI> before, java.util.List<CampaignFleetAPI> after) {
        Set<String> alive = new HashSet<String>();
        for (CampaignFleetAPI f : after) for (FleetMemberAPI m : f.getFleetData().getMembersListCopy()) alive.add(m.getId());
        JSONArray a = new JSONArray();
        for (CampaignFleetAPI f : before) {
            for (FleetMemberAPI m : f.getFleetData().getMembersListCopy()) {
                if (!alive.contains(m.getId())) a.put(m.getHullSpec().getHullName() + " [" + m.getHullSpec().getHullSize().name().toLowerCase() + "]");
            }
        }
        return a;
    }

    @Override
    public void reportPlayerReputationChange(String factionId, float delta) {
        int points = Math.round(delta * 100f);
        if (points == 0) return;
        float now = Global.getSector().getFaction(factionId).getRelToPlayer().getRel();
        add("reputation " + (points > 0 ? "+" : "") + points + " with " + Json.factionName(factionId) + " (now " + Math.round(now * 100f) + ")", null);
    }

    @Override
    public void reportBattleFinished(CampaignFleetAPI primaryWinner, BattleAPI battle) {
        if (battle == null || !battle.isPlayerInvolved()) return;
        try {
            JSONObject d = new JSONObject();
            boolean won = primaryWinner != null && battle.getPlayerSide().contains(primaryWinner);
            JSONArray enemies = new JSONArray();
            for (CampaignFleetAPI f : battle.getNonPlayerSideSnapshot()) {
                enemies.put(f.getFullName() + " [" + f.getFaction().getDisplayName() + "]");
            }
            d.put("enemies", enemies);
            d.put("enemyLost", losses(battle.getNonPlayerSideSnapshot(), battle.getNonPlayerSide()));
            d.put("ownLost", losses(battle.getPlayerSideSnapshot(), battle.getPlayerSide()));
            com.fs.starfarer.api.campaign.CargoAPI cargo = Global.getSector().getPlayerFleet().getCargo();
            if (lastSupplies >= 0) d.put("suppliesUsed", Math.round(lastSupplies - cargo.getSupplies()));
            if (lastCrew >= 0) d.put("crewLost", lastCrew - cargo.getCrew());
            JSONArray cr = new JSONArray();
            for (FleetMemberAPI m : Global.getSector().getPlayerFleet().getFleetData().getMembersListCopy()) {
                cr.put(m.getHullSpec().getHullName() + " CR " + Math.round(m.getRepairTracker().getCR() * 100f) + "% hull " + Math.round(m.getStatus().getHullFraction() * 100f) + "%");
            }
            d.put("ownAfter", cr);
            add("battle " + (won ? "won" : "lost or disengaged"), d);
        } catch (Throwable t) { Diag.swallow(t);
            add("battle finished", null);
        }
    }
}
