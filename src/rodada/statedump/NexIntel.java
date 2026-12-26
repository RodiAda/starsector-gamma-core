package rodada.statedump;

import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import exerelin.campaign.intel.fleets.OffensiveFleetIntel;
import org.json.JSONObject;

final class NexIntel {
    private NexIntel() {
    }

    static JSONObject describe(IntelInfoPlugin i) throws Exception {
        if (!(i instanceof OffensiveFleetIntel)) return null;
        OffensiveFleetIntel f = (OffensiveFleetIntel) i;
        JSONObject o = new JSONObject();
        o.put("action", f.getActionName());
        MarketAPI target = f.getTarget();
        if (target != null) o.put("target", target.getName());
        if (f.getTargetFaction() != null) o.put("targetFaction", f.getTargetFaction().getDisplayName());
        MarketAPI from = f.getMarketFrom();
        if (from != null) o.put("from", from.getName());
        o.put("fleetPoints", Math.round(f.getFP()));
        if (f.getOutcome() != null) o.put("outcome", String.valueOf(f.getOutcome()));
        if (f.isPlayerSpawned()) o.put("playerLaunched", true);
        return o;
    }

    static boolean policeRaidNotResisted(IntelInfoPlugin i) {
        return i instanceof exerelin.campaign.intel.hostileactivity.PoliceRaidFGI
                && !((exerelin.campaign.intel.hostileactivity.PoliceRaidFGI) i).getResist();
    }
}
