package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FleetEncounterContextPlugin;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MonthlyReport;
import com.fs.starfarer.api.characters.OfficerDataAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.FleetInteractionDialogPluginImpl;
import com.fs.starfarer.api.impl.campaign.shared.SharedData;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONObject;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class Checks {
    private static final String MONTH_KEY = "$gammacore_month";
    private static final long CHECK_MS = 500;
    private static final int NAMES = 6;
    private static final float LOW_CR = 0.5f;
    private static final float WORTH_SAYING = 0.3f;

    private static long lastCheck;
    private static boolean wasAtMarket;
    private static Object judged;

    private Checks() {
    }

    static void check(SectorAPI sector) {
        long now = System.currentTimeMillis();
        if (now - lastCheck < CHECK_MS || sector.getPlayerFleet() == null) return;
        lastCheck = now;
        InteractionDialogAPI d = sector.getCampaignUI().getCurrentInteractionDialog();
        try {
            if (Cfg.on("sd_chk_battle")) battle(sector, d);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        try {
            boolean atMarket = d != null && d.getInteractionTarget() != null && d.getInteractionTarget().getMarket() != null
                    && !d.getInteractionTarget().getMarket().isPlanetConditionMarketOnly();
            if (wasAtMarket && d == null && Cfg.on("sd_chk_fleet")) fleet(sector);
            if (d == null || atMarket) wasAtMarket = atMarket;
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        try {
            if (d == null && Cfg.on("sd_chk_month")) month(sector);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }

    private static void show(SectorAPI sector, String title, List<String> lines, float seconds) {
        Toast.show(Cfg.advisorName() + "  " + title, null, lines, null, seconds);
        for (String l : lines) sector.getCampaignUI().addMessage(l);
    }

    private static void fleet(SectorAPI sector) {
        CampaignFleetAPI pf = sector.getPlayerFleet();
        float crewNeeded = 0f;
        List<String> noCaptain = new ArrayList<String>(), lowCr = new ArrayList<String>();
        Set<PersonAPI> fighting = new HashSet<PersonAPI>();
        for (FleetMemberAPI m : pf.getFleetData().getMembersListCopy()) {
            if (m.isMothballed()) continue;
            crewNeeded += m.getMinCrew();
            if (m.isCivilian()) continue;
            PersonAPI cap = m.getCaptain();
            boolean manned = m.isFlagship() || cap != null && !cap.isDefault();
            if (manned) fighting.add(cap);
            else noCaptain.add(m.getShipName() + " (" + m.getHullSpec().getHullName() + ")" + (Misc.isAutomated(m) ? " needs an AI core" : ""));
            if (m.getRepairTracker() != null && m.getRepairTracker().getCR() < LOW_CR) lowCr.add(m.getShipName() + " " + Math.round(m.getRepairTracker().getCR() * 100f) + "%");
        }
        List<String> idle = new ArrayList<String>();
        for (OfficerDataAPI o : pf.getFleetData().getOfficersCopy()) {
            if (o.getPerson() != null && !fighting.contains(o.getPerson())) idle.add(o.getPerson().getNameString());
        }
        List<String> out = new ArrayList<String>();
        int crew = pf.getCargo().getCrew(), need = Math.round(crewNeeded);
        if (crew < need) out.add("CREW: " + crew + " aboard, " + need + " needed. Combat readiness will collapse, take " + (need - crew) + " more before leaving");
        if (!noCaptain.isEmpty() && (!idle.isEmpty() || hasAutomated(noCaptain))) {
            out.add("No captain: " + names(noCaptain));
            if (!idle.isEmpty()) out.add("Officers off the fighting ships: " + names(idle));
        }
        if (!lowCr.isEmpty()) out.add("Low combat readiness: " + names(lowCr));
        if (!out.isEmpty()) show(sector, "fleet check", out, 16f);
    }

    private static boolean hasAutomated(List<String> l) {
        for (String s : l) if (s.endsWith("AI core")) return true;
        return false;
    }

    private static String names(List<String> l) {
        return String.join(", ", l.subList(0, Math.min(NAMES, l.size()))) + (l.size() > NAMES ? " and " + (l.size() - NAMES) + " more" : "");
    }

    private static void month(SectorAPI sector) throws Exception {
        int month = sector.getClock().getCycle() * 12 + sector.getClock().getMonth();
        String raw = sector.getMemoryWithoutUpdate().getString(MONTH_KEY);
        JSONObject before = raw == null ? new JSONObject() : new JSONObject(raw);
        if (before.optInt("month") == month || raw != null && sector.getClock().getDay() < 2) return;
        List<MarketAPI> own = Misc.getPlayerMarkets(true);
        SharedData sd = SharedData.getData();
        if (own.isEmpty() || sd == null || sd.getPreviousReport() == null) return;
        MonthlyReport r = sd.getPreviousReport();
        r.computeTotals();
        JSONObject now = new JSONObject(), nets = new JSONObject(), old = before.optJSONObject("nets");
        long total = Math.round(r.getRoot().totalIncome - r.getRoot().totalUpkeep);
        now.put("month", month);
        now.put("total", total);
        MonthlyReport.FDNode outposts = r.getRoot().getChildren().get(MonthlyReport.OUTPOSTS);
        List<String> losing = new ArrayList<String>(), moved = new ArrayList<String>(), free = new ArrayList<String>();
        for (MarketAPI m : own) {
            MonthlyReport.FDNode n = outposts == null ? null : outposts.getChildren().get(m.getId());
            if (n != null) {
                long net = Math.round(n.totalIncome - n.totalUpkeep);
                nets.put(m.getId(), net);
                if (net < 0) losing.add(m.getName() + " " + money(net));
                if (old != null && old.has(m.getId())) {
                    long diff = net - old.getLong(m.getId());
                    if (Math.abs(diff) >= Math.max(10000L, Math.abs(old.getLong(m.getId())) / 5)) moved.add(m.getName() + " " + (diff > 0 ? "+" : "") + money(diff));
                }
            }
            int slots = Misc.getMaxIndustries(m) - Misc.getNumIndustries(m);
            if (slots > 0) free.add(m.getName());
        }
        now.put("nets", nets);
        sector.getMemoryWithoutUpdate().set(MONTH_KEY, now.toString());
        if (raw == null) return;
        List<String> out = new ArrayList<String>();
        out.add("Last month: " + money(total) + (before.has("total") ? " (" + (total >= before.getLong("total") ? "+" : "") + money(total - before.getLong("total")) + " to the month before)" : ""));
        if (!moved.isEmpty()) out.add("Changed most: " + names(moved));
        if (!losing.isEmpty()) out.add("Losing money: " + names(losing));
        if (!free.isEmpty()) out.add("Free industry slot: " + names(free));
        if (ModSections.enabled("aotd_vok") && AotdSection.researchIdle()) out.add("Research is idle: no project is chosen");
        show(sector, "monthly report", out, 18f);
    }

    private static String money(long v) {
        return String.format(java.util.Locale.US, "%,d", v);
    }

    private static void battle(SectorAPI sector, InteractionDialogAPI d) throws Exception {
        if (d == null) {
            judged = null;
            return;
        }
        if (judged == d || !(d.getPlugin() instanceof FleetInteractionDialogPluginImpl) || d.getTextPanel() == null) return;
        Object c = ((FleetInteractionDialogPluginImpl) d.getPlugin()).getContext();
        BattleAPI b = c instanceof FleetEncounterContextPlugin ? ((FleetEncounterContextPlugin) c).getBattle() : null;
        if (b == null || b.getNonPlayerSide() == null || b.getNonPlayerSide().isEmpty()) return;
        judged = d;
        Side own = new Side(b.getPlayerSide()), foe = new Side(b.getNonPlayerSide());
        if (own.dp <= 0 || foe.dp <= 0) return;
        float byDp = foe.dp / (float) own.dp, byStrength = foe.strength / Math.max(1f, own.strength), worst = Math.max(byDp, byStrength);
        if (worst < WORTH_SAYING) return;
        int danger = worst <= 0.5f ? 0 : worst <= 0.8f ? 1 : 2;
        List<String> why = new ArrayList<String>();
        if (foe.fleets > 1) why.add(foe.fleets + " fleets against you");
        if (foe.phase * 3 > foe.dp) why.add("many phase ships");
        if (foe.station) why.add("a station");
        if (own.unready > 0) why.add(own.unready + " of your ships below 50% CR");
        if (danger == 1 && (foe.phase * 3 > foe.dp || foe.station || own.unready * 4 > own.ships)) danger = 2;
        String verdict = danger == 0 ? "You should win this" : danger == 1 ? "Winnable, expect losses" : worst > 1.2f ? "They are STRONGER than you, better leave" : "An EVEN fight or worse, save before it";
        Color color = danger == 0 ? Misc.getPositiveHighlightColor() : danger == 1 ? Misc.getHighlightColor() : Misc.getNegativeHighlightColor();
        d.getTextPanel().addPara(Cfg.advisorName() + ": " + verdict + ". Fighting DP " + foe.dp + " against your " + own.dp + ", strength " + Math.round(foe.strength)
                + " against " + Math.round(own.strength) + (why.isEmpty() ? "" : "; " + String.join(", ", why)) + ".", color);
    }

    private static final class Side {
        int dp, phase, ships, unready, fleets;
        float strength;
        boolean station;

        Side(List<CampaignFleetAPI> l) throws Exception {
            for (CampaignFleetAPI f : l) {
                JSONObject o = ShipSection.combatForce(f);
                if (o.optInt("ships") > 0) fleets++;
                dp += o.optInt("dp");
                phase += o.optInt("phaseShipsDP");
                ships += o.optInt("ships");
                unready += o.optInt("shipsBelow50CR");
                strength += f.getEffectiveStrength();
                station |= f.isStationMode();
            }
        }
    }
}
