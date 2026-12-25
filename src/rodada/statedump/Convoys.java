package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.econ.CommoditySpecAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.fleets.EconomyFleetAssignmentAI.CargoQuantityData;
import com.fs.starfarer.api.impl.campaign.fleets.EconomyFleetAssignmentAI.EconomyRouteData;
import com.fs.starfarer.api.impl.campaign.fleets.EconomyFleetRouteManager;
import com.fs.starfarer.api.impl.campaign.fleets.RouteManager;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

final class Convoys {
    private Convoys() {
    }

    static JSONObject own() throws Exception {
        JSONArray list = new JSONArray();
        for (RouteManager.RouteData r : RouteManager.getInstance().getRoutesForSource(EconomyFleetRouteManager.SOURCE_ID)) {
            if (r.isExpired() || !(r.getCustom() instanceof EconomyRouteData)) continue;
            EconomyRouteData d = (EconomyRouteData) r.getCustom();
            if (d.from == null || d.to == null || d.smuggling) continue;
            if (!d.from.isPlayerOwned() && !d.to.isPlayerOwned()) continue;
            try {
                list.put(convoy(r, d));
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        JSONObject o = new JSONObject();
        o.put("convoys", list);
        o.put("note", "legal trade fleets that start or end at the player's colonies; other factions' convoys and"
                + " smugglers are left out. A convoy lost on the way causes a temporary shortage at its destination");
        return o;
    }

    private static JSONObject convoy(RouteManager.RouteData r, EconomyRouteData d) throws Exception {
        JSONObject o = new JSONObject();
        o.put("from", place(d.from));
        o.put("to", place(d.to));
        o.put("faction", Global.getSector().getFaction(r.getFactionId()).getDisplayName());
        JSONObject there = cargo(d.cargoDeliver), back = cargo(d.cargoReturn);
        if (there.length() > 0) o.put("carriesThere", there);
        if (back.length() > 0) o.put("carriesBack", back);
        if (r.getDelay() > 0f) {
            o.put("stage", "preparing to depart");
            o.put("departsInDays", Math.round(r.getDelay()));
            return o;
        }
        RouteManager.RouteSegment cur = r.getCurrent();
        if (cur != null) {
            o.put("stage", stage(r.getCurrentSegmentId()));
            o.put("stageDaysLeft", Math.max(0, Math.round(cur.getDaysMax() - cur.getElapsed())));
        }
        CampaignFleetAPI f = r.getActiveFleet();
        if (f != null && f.isVisibleToPlayerFleet()) o.put("visibleNow", true);
        return o;
    }

    private static String stage(Integer id) {
        if (id == null) return "unknown";
        if (id.equals(EconomyFleetRouteManager.ROUTE_SRC_LOAD)) return "loading at the start";
        if (id.equals(EconomyFleetRouteManager.ROUTE_DST_UNLOAD)) return "unloading at the destination";
        if (id.equals(EconomyFleetRouteManager.ROUTE_DST_LOAD)) return "loading at the destination";
        if (id.equals(EconomyFleetRouteManager.ROUTE_SRC_UNLOAD)) return "back home, unloading";
        return id < EconomyFleetRouteManager.ROUTE_DST_UNLOAD ? "on the way to the destination" : "on the way back";
    }

    private static String place(MarketAPI m) {
        return m.getName() + (m.isPlayerOwned() ? " (yours)" : " (" + m.getFaction().getDisplayName() + ")");
    }

    private static JSONObject cargo(List<CargoQuantityData> l) throws Exception {
        JSONObject o = new JSONObject();
        if (l == null) return o;
        for (CargoQuantityData c : l) {
            CommoditySpecAPI spec = c.getCommodity();
            if (spec != null) o.put(spec.getName(), c.units);
        }
        return o;
    }
}
