package rodada.statedump;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.intel.events.BaseEventIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.BaseHostileActivityFactor;
import com.fs.starfarer.api.impl.campaign.intel.events.HostileActivityEventIntel;
import com.fs.starfarer.api.impl.campaign.intel.group.GenericRaidFGI;
import com.fs.starfarer.api.impl.campaign.intel.raid.RaidIntel;
import com.fs.starfarer.api.util.Misc;

import java.util.ArrayList;
import java.util.List;

final class ColonyThreats {
    private static final int[] DAYS = {30, 14, 5};
    private static final float DAYS_PER_MONTH = 30f;
    private static final float ROUTE_MARGIN = 1.2f;

    private ColonyThreats() {
    }

    static void check(SectorAPI sector) {
        for (IntelInfoPlugin i : sector.getIntelManager().getIntel()) {
            try {
                if (i.isEnding() || i.isEnded() || i.isHidden()) continue;
                if (i instanceof HostileActivityEventIntel) {
                    if (Cfg.b("sd_al_crisis", true)) crisis(sector, (HostileActivityEventIntel) i);
                } else if (!Cfg.b("sd_al_raid", true)) {
                    continue;
                } else if (i instanceof GenericRaidFGI) {
                    GenericRaidFGI g = (GenericRaidFGI) i;
                    if (g.getParams() == null || !g.getParams().playerTargeted || g.isCurrent(GenericRaidFGI.RETURN_ACTION)) continue;
                    raid(sector, i, g.getParams().raidParams.where, g.getETAUntil(GenericRaidFGI.PAYLOAD_ACTION), g.isCurrent(GenericRaidFGI.PAYLOAD_ACTION));
                } else if (i instanceof RaidIntel) {
                    RaidIntel r = (RaidIntel) i;
                    if (r.getFaction() == null || !r.getFaction().isHostileTo(sector.getPlayerFaction())) continue;
                    raid(sector, i, r.getSystem(), r.getETA(), r.getETA() <= 0f);
                }
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
    }

    private static void raid(SectorAPI sector, IntelInfoPlugin i, StarSystemAPI target, float days, boolean arrived) {
        String colonies = colonies(target);
        if (colonies == null) return;
        String id = "raid:" + System.identityHashCode(i) + ":";
        String what = "EMERGENCY: " + i.getSmallDescriptionTitle() + " on " + colonies;
        String resist = ModSections.enabled("nexerelin") && NexIntel.policeRaidNotResisted(i)
                ? ". Tick \"Resist the raid\" in Intel!" : "";
        if (arrived) {
            Alerts.emergency(sector, id + "arrived", what + " HAS ARRIVED" + resist);
            return;
        }
        float way = daysTo(sector, target);
        if (tooLateSoon(days, way)) {
            Alerts.emergency(sector, id + "leave", what + " in " + Math.max(1, Math.round(days)) + " days, you are " + away(way)
                    + (days < way ? ": YOU WILL BE LATE, fly now" : ": FLY HOME NOW") + resist);
            return;
        }
        int step = 0;
        for (int d : DAYS) if (days <= d) step = d;
        Alerts.emergency(sector, id + step, what + " in " + Math.max(1, Math.round(days)) + " days" + (way > 1f ? ", you are " + away(way) : "") + resist);
    }

    private static boolean tooLateSoon(float daysLeft, float way) {
        return way > 2f && daysLeft <= way * ROUTE_MARGIN + Cfg.i("sd_al_homeBuffer", 10);
    }

    private static String away(float way) {
        return "about " + Math.round(way) + " days away";
    }

    private static float daysTo(SectorAPI sector, LocationAPI where) {
        CampaignFleetAPI pf = sector.getPlayerFleet();
        if (where == null || pf.getContainingLocation() == where) return 0f;
        float speed = Misc.getSpeedForBurnLevel(pf.getFleetData().getMinBurnLevel());
        if (speed <= 0f) return 0f;
        float units = Misc.getDistanceLY(pf.getLocationInHyperspace(), where.getLocation()) * Misc.getUnitsPerLightYear();
        return units / speed / sector.getClock().getSecondsPerDay();
    }

    private static MarketAPI nearestColony(SectorAPI sector) {
        MarketAPI best = null;
        float bestDays = Float.MAX_VALUE;
        for (MarketAPI m : Misc.getPlayerMarkets(true)) {
            if (m.getStarSystem() == null) continue;
            float d = daysTo(sector, m.getStarSystem());
            if (d < bestDays) {
                best = m;
                bestDays = d;
            }
        }
        return best;
    }

    private static String colonies(LocationAPI where) {
        if (where == null) return null;
        List<String> names = new ArrayList<String>();
        for (MarketAPI m : Misc.getPlayerMarkets(true)) if (m.getContainingLocation() == where) names.add(m.getName());
        return names.isEmpty() ? null : String.join(", ", names);
    }

    private static void crisis(SectorAPI sector, HostileActivityEventIntel e) {
        BaseEventIntel.EventStageData st = e.getDataFor(HostileActivityEventIntel.Stage.HA_EVENT);
        if (st == null) return;
        int max = e.getMaxProgress(), now = e.getProgress(), monthly = e.getMonthlyProgress();
        if (max <= 0) return;
        HostileActivityEventIntel.HAERandomEventData roll = st.rollData instanceof HostileActivityEventIntel.HAERandomEventData
                ? (HostileActivityEventIntel.HAERandomEventData) st.rollData : null;
        String who = roll != null && roll.factor instanceof BaseHostileActivityFactor ? ((BaseHostileActivityFactor) roll.factor).getDesc(e) : null;
        String threat = who == null ? "" : ". Threat: " + who;
        String id = "crisis:" + System.identityHashCode(roll == null ? e : roll) + ":";
        MarketAPI home = nearestColony(sector);
        float way = home == null ? 0f : daysTo(sector, home.getStarSystem());
        String homeText = way > 1f ? ", home (" + home.getName() + ") is " + away(way) : "";
        float daysLeft = monthly > 0 ? (max - now) * DAYS_PER_MONTH / monthly : Float.MAX_VALUE;
        String when = monthly > 0 ? ", about " + Json.round1(daysLeft / DAYS_PER_MONTH) + " months (" + Math.round(daysLeft) + " days) left" : "";
        if (tooLateSoon(daysLeft, way)) {
            Alerts.emergency(sector, id + "leave", "EMERGENCY: colony crisis " + now + "/" + max + when + homeText
                    + (daysLeft < way ? ": YOU WILL BE LATE, fly now" : ": FLY HOME NOW") + threat);
            return;
        }
        int percent = now * 100 / max, first = Cfg.i("sd_al_crisisAt", 80);
        if (roll == null || percent < first) return;
        Alerts.emergency(sector, id + (percent >= 95 ? 95 : first), "EMERGENCY: colony crisis " + now + "/" + max + when + homeText + threat);
    }
}
