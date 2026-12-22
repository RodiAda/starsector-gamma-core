package rodada.statedump;

import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;

final class FactionKnowledge {
    private FactionKnowledge() {
    }

    static JSONObject dump(SectorAPI sector) throws Exception {
        Map<String, FactionAPI> factions = new LinkedHashMap<String, FactionAPI>();
        FactionAPI player = sector.getPlayerFaction();
        factions.put(player.getId(), player);
        for (MarketAPI m : sector.getEconomy().getMarketsCopy()) {
            if (m.isHidden() || m.getFaction() == null) continue;
            factions.put(m.getFaction().getId(), m.getFaction());
        }
        JSONObject out = new JSONObject();
        out.put("note", "live known blueprints per faction (ids; the only blueprint source, names come from the reference/ss-codex), including what the player learned and Nexerelin changes; only factions that own a visible market, plus the player faction");
        out.put("playerFaction", player.getId());
        JSONObject byFaction = new JSONObject();
        for (FactionAPI f : factions.values()) {
            JSONObject o = new JSONObject();
            o.put("name", f.getDisplayName());
            o.put("ships", ids(f.getKnownShips()));
            o.put("weapons", ids(f.getKnownWeapons()));
            o.put("fighters", ids(f.getKnownFighters()));
            o.put("hullmods", ids(f.getKnownHullMods()));
            o.put("industries", ids(f.getKnownIndustries()));
            o.put("priorityShips", ids(f.getPriorityShips()));
            o.put("priorityWeapons", ids(f.getPriorityWeapons()));
            o.put("priorityFighters", ids(f.getPriorityFighters()));
            byFaction.put(f.getId(), o);
        }
        out.put("factions", byFaction);
        return out;
    }

    private static JSONArray ids(Collection<String> c) {
        return new JSONArray(c == null ? new TreeSet<String>() : new TreeSet<String>(c));
    }
}
