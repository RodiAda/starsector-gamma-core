package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.listeners.FleetEventListener;
import com.fs.starfarer.api.impl.campaign.econ.impl.OrbitalStation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

final class PhantomListeners {
    private static final String SALVAGE_YARDS = "indevo.industries.salvageyards.industry.SalvageYards";

    private PhantomListeners() {
    }

    static void detach(Industry preview, MarketAPI market) {
        if (!(preview instanceof FleetEventListener)) return;
        LocationAPI loc = market.getContainingLocation();
        if (loc == null) return;
        for (CampaignFleetAPI f : new ArrayList<CampaignFleetAPI>(loc.getFleets())) {
            for (FleetEventListener l : new ArrayList<FleetEventListener>(f.getEventListeners())) {
                if (l == preview) f.removeEventListener(l);
            }
        }
    }

    static void purge() {
        try {
            int removed = 0;
            for (CampaignFleetAPI f : fleets()) {
                for (FleetEventListener l : new ArrayList<FleetEventListener>(f.getEventListeners())) {
                    if (!isPhantom(l)) continue;
                    f.removeEventListener(l);
                    removed++;
                }
            }
            if (removed > 0) Global.getLogger(PhantomListeners.class).info("removed phantom salvage yards listeners: " + removed);
        } catch (Throwable e) {
            Diag.swallow(e);
        }
    }

    private static Set<CampaignFleetAPI> fleets() {
        Set<CampaignFleetAPI> all = Collections.newSetFromMap(new IdentityHashMap<CampaignFleetAPI, Boolean>());
        for (LocationAPI loc : Global.getSector().getAllLocations()) all.addAll(loc.getFleets());
        for (MarketAPI m : Global.getSector().getEconomy().getMarketsCopy()) {
            for (Industry ind : m.getIndustries()) {
                if (!(ind instanceof OrbitalStation)) continue;
                CampaignFleetAPI station = ((OrbitalStation) ind).getStationFleet();
                if (station != null) all.add(station);
            }
        }
        return all;
    }

    static boolean isPhantom(Object listener) {
        if (!(listener instanceof Industry) || !SALVAGE_YARDS.equals(listener.getClass().getName())) return false;
        Industry ind = (Industry) listener;
        MarketAPI own = ind.getMarket();
        if (own == null) return true;
        MarketAPI real = Global.getSector().getEconomy().getMarket(own.getId());
        return !(real == null ? own : real).getIndustries().contains(ind);
    }
}
