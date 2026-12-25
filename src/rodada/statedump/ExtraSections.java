package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MonthlyReport;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.fleet.FleetLogisticsAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.intel.contacts.ContactIntel;
import com.fs.starfarer.api.impl.campaign.shared.SharedData;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

final class ExtraSections {
    private ExtraSections() {
    }

    static JSONObject logistics(SectorAPI sector) throws Exception {
        CampaignFleetAPI pf = sector.getPlayerFleet();
        FleetLogisticsAPI l = pf.getLogistics();
        JSONObject o = new JSONObject();
        float perDay = l.getTotalSuppliesPerDay();
        float supplies = pf.getCargo().getSupplies();
        float fuel = pf.getCargo().getFuel();
        float fuelLY = l.getFuelCostPerLightYear();
        o.put("suppliesPerDay", Json.round1(perDay));
        o.put("suppliesPerDayMaintenance", Json.round1(l.getShipMaintenanceSupplyCost()));
        o.put("suppliesPerDayRepairs", Json.round1(l.getTotalRepairAndRecoverySupplyCost()));
        if (perDay > 0) o.put("daysOfSupplies", Math.round(supplies / perDay));
        o.put("fuelPerLY", Json.round1(fuelLY));
        if (fuelLY > 0) o.put("rangeLY", Json.round1(fuel / fuelLY));
        o.put("burnLevel", Json.round1(pf.getFleetData().getBurnLevel()));
        o.put("currentBurn", Json.round1(pf.getCurrBurnLevel()));
        float worst = 0f;
        JSONArray cr = new JSONArray();
        for (FleetMemberAPI m : pf.getFleetData().getMembersListCopy()) {
            float cur = m.getRepairTracker().getCR();
            float max = m.getRepairTracker().getMaxCR();
            float rate = m.getRepairTracker().getRecoveryRate();
            float hullMissing = 1f - m.getStatus().getHullFraction();
            if (cur < max - 0.005f || hullMissing > 0.005f) {
                JSONObject s = new JSONObject();
                s.put("ship", m.getHullSpec().getHullName() + " \"" + m.getShipName() + "\"");
                s.put("cr", Math.round(cur * 100f) + "/" + Math.round(max * 100f));
                if (rate > 0 && cur < max) {
                    float days = (max - cur) / rate;
                    s.put("daysToFullCR", Json.round1(days));
                    worst = Math.max(worst, days);
                }
                float rep = m.getRepairTracker().getRemainingRepairTime();
                if (rep > 0) s.put("daysToRepairHull", Json.round1(rep));
                if (m.getRepairTracker().isSuspendRepairs()) s.put("repairsSuspended", true);
                cr.put(s);
            }
        }
        if (cr.length() > 0) o.put("recovering", cr);
        o.put("daysUntilFleetFullyReady", Json.round1(worst));
        return o;
    }

    static JSONObject route(SectorAPI sector) throws Exception {
        SectorEntityToken t = sector.getUIData().getCourseTarget();
        if (t == null) return null;
        CampaignFleetAPI pf = sector.getPlayerFleet();
        JSONObject o = new JSONObject();
        o.put("target", t.getName());
        if (t.getStarSystem() != null) o.put("system", t.getStarSystem().getName());
        if (t.getFaction() != null) o.put("faction", t.getFaction().getDisplayName());
        float ly = Misc.getDistanceLY(pf.getLocationInHyperspace(), t.getLocationInHyperspace());
        boolean sameSystem = pf.getContainingLocation() == t.getContainingLocation() && !pf.isInHyperspace();
        o.put("distanceLY", Json.round1(ly));
        if (sameSystem) o.put("distanceUnits", Math.round(Misc.getDistance(pf, t)));
        float fuelLY = pf.getLogistics().getFuelCostPerLightYear();
        float fuelNeeded = sameSystem ? 0f : ly * fuelLY;
        o.put("fuelNeededApprox", Math.round(fuelNeeded));
        o.put("fuelAfterArrival", Math.round(pf.getCargo().getFuel() - fuelNeeded));
        float speed = Misc.getSpeedForBurnLevel(pf.getFleetData().getBurnLevel());
        float secondsPerDay = sector.getClock().getSecondsPerDay();
        float units = sameSystem ? Misc.getDistance(pf, t) : ly * Misc.getUnitsPerLightYear();
        if (speed > 0) {
            float days = units / speed / secondsPerDay;
            o.put("daysApprox", Json.round1(days));
            float perDay = pf.getLogistics().getTotalSuppliesPerDay();
            o.put("suppliesNeededApprox", Math.round(days * perDay));
            o.put("suppliesAfterArrival", Math.round(pf.getCargo().getSupplies() - days * perDay));
        }
        if (fuelNeeded > pf.getCargo().getFuel()) o.put("WARNING", "not enough fuel to reach the target");
        if (!sameSystem) {
            try {
                o.put("terrainOnStraightLine", MoreSections.terrainAlong(pf.getLocationInHyperspace(), t.getLocationInHyperspace()));
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        o.put("note", "Straight-line estimate in hyperspace, ignores jump point detours; terrainOnStraightLine samples hyperspace along that line.");
        return o;
    }

    static JSONObject smuggling(SectorAPI sector) throws Exception {
        MarketAPI m = MarketSection.currentMarket(sector);
        if (m == null) return null;
        CampaignFleetAPI pf = sector.getPlayerFleet();
        JSONObject o = new JSONObject();
        o.put("market", m.getName());
        o.put("faction", m.getFaction().getDisplayName());
        o.put("freePort", m.isFreePort());
        o.put("relation", m.getFaction().getRelToPlayer().getLevel().getDisplayName());
        o.put("transponderOn", pf.isTransponderOn());
        boolean bm = false;
        for (com.fs.starfarer.api.campaign.econ.SubmarketAPI s : m.getSubmarketsCopy()) if (s.getPlugin() != null && s.getPlugin().isBlackMarket()) bm = true;
        o.put("hasBlackMarket", bm);
        JSONArray illegal = new JSONArray();
        for (CargoStackAPI st : pf.getCargo().getStacksCopy()) {
            if (!st.isCommodityStack()) continue;
            String id = st.getCommodityId();
            if (!m.isIllegal(id)) continue;
            JSONObject io = new JSONObject();
            io.put("commodity", st.getDisplayName());
            io.put("qty", Math.round(st.getSize()));
            io.put("sellPriceHereEach", Math.round(m.getDemandPrice(id, 1, true)));
            illegal.put(io);
        }
        o.put("illegalInYourCargo", illegal);
        JSONArray patrols = new JSONArray();
        for (CampaignFleetAPI f : pf.getContainingLocation().getFleets()) {
            if (f == pf || !f.isVisibleToPlayerFleet()) continue;
            boolean patrol = f.getMemoryWithoutUpdate().getBoolean(MemFlags.MEMORY_KEY_PATROL_FLEET);
            boolean customs = f.getMemoryWithoutUpdate().getBoolean(MemFlags.MEMORY_KEY_CUSTOMS_INSPECTOR);
            if (!patrol && !customs) continue;
            JSONObject po = new JSONObject();
            po.put("name", f.getFullName());
            po.put("faction", f.getFaction().getDisplayName());
            po.put("fleetPoints", f.getFleetPoints());
            po.put("distance", Math.round(Misc.getDistance(pf, f)));
            if (customs) po.put("customsInspector", true);
            patrols.put(po);
        }
        o.put("visiblePatrols", patrols);
        return o;
    }

    static JSONObject finances(SectorAPI sector) throws Exception {
        JSONObject o = new JSONObject();
        SharedData sd = SharedData.getData();
        if (sd == null) return null;
        if (sd.getCurrentReport() != null) o.put("thisMonthSoFar", report(sd.getCurrentReport()));
        if (sd.getPreviousReport() != null) o.put("lastMonth", report(sd.getPreviousReport()));
        Json.put(o, "monthForecast", new Json.Section() { public Object get() throws Exception { return MonthForecast.total(); } });
        return o;
    }

    static JSONObject report(MonthlyReport r) throws Exception {
        r.computeTotals();
        JSONObject o = new JSONObject();
        MonthlyReport.FDNode root = r.getRoot();
        o.put("income", Math.round(root.totalIncome));
        o.put("expenses", Math.round(root.totalUpkeep));
        o.put("net", Math.round(root.totalIncome - root.totalUpkeep));
        if (r.getDebt() > 0) o.put("debt", r.getDebt());
        JSONArray lines = new JSONArray();
        addLines(root, 0, lines);
        o.put("lines", lines);
        return o;
    }

    private static void addLines(MonthlyReport.FDNode n, int depth, JSONArray out) {
        for (MonthlyReport.FDNode c : n.getChildren().values()) {
            if (Math.abs(c.totalIncome) < 1f && Math.abs(c.totalUpkeep) < 1f) continue;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < depth; i++) sb.append("  ");
            sb.append(c.name == null ? "?" : c.name).append(": ");
            if (c.totalIncome >= 1f) sb.append("+").append(Math.round(c.totalIncome)).append(" ");
            if (c.totalUpkeep >= 1f) sb.append("-").append(Math.round(c.totalUpkeep));
            out.put(sb.toString().trim());
            if (depth < 4) addLines(c, depth + 1, out);
        }
    }

    static JSONObject contacts(SectorAPI sector) throws Exception {
        JSONObject o = new JSONObject();
        o.put("max", ContactIntel.getMaxContacts());
        o.put("current", ContactIntel.getCurrentContacts());
        JSONArray a = new JSONArray();
        for (IntelInfoPlugin i : sector.getIntelManager().getIntel(ContactIntel.class)) {
            ContactIntel c = (ContactIntel) i;
            PersonAPI p = c.getPerson();
            if (p == null) continue;
            JSONObject co = new JSONObject();
            co.put("name", p.getNameString());
            co.put("state", String.valueOf(c.getState()));
            if (p.getFaction() != null) co.put("faction", p.getFaction().getDisplayName());
            if (p.getPost() != null) co.put("post", p.getPost());
            if (p.getImportance() != null) co.put("importance", p.getImportance().getDisplayName());
            if (p.getRelToPlayer() != null) co.put("relation", p.getRelToPlayer().getLevel().getDisplayName() + " (" + Math.round(p.getRelToPlayer().getRel() * 100f) + ")");
            if (p.getMarket() != null) co.put("market", p.getMarket().getName());
            JSONArray tags = new JSONArray();
            for (String t : p.getTags()) if (t.startsWith("contact_")) tags.put(t.substring(8));
            if (tags.length() > 0) co.put("type", tags);
            co.put("daysSinceMissionsOpened", Math.round(com.fs.starfarer.api.impl.campaign.missions.hub.BaseMissionHub.getDaysSinceLastOpened(p)));
            a.put(co);
        }
        o.put("contacts", a);
        return o;
    }
}
