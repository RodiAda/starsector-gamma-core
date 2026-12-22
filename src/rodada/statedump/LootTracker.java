package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.listeners.ShipRecoveryListener;
import com.fs.starfarer.api.campaign.listeners.ShowLootListener;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class LootTracker implements ShowLootListener, ShipRecoveryListener {
    private static CargoAPI currentLoot;
    private static String currentSource;
    private static JSONObject initial;
    private static Map<String, Long> playerBefore;
    private static long shownAtMillis;
    private static EventLog eventLog;

    LootTracker(EventLog events) {
        eventLog = events;
    }

    @Override
    public void reportAboutToShowLootToPlayer(CargoAPI loot, InteractionDialogAPI dialog) {
        finish();
        currentLoot = loot;
        currentSource = dialog != null && dialog.getInteractionTarget() != null ? dialog.getInteractionTarget().getName() : "unknown";
        shownAtMillis = System.currentTimeMillis();
        playerBefore = playerCargo();
        try {
            initial = new JSONObject();
            initial.put("items", Json.stacks(loot, 1000));
            eventLog.add("loot shown from " + currentSource, initial);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        StateDumper.dumpSafely("loot");
    }

    @Override
    public void reportShipsRecovered(List<FleetMemberAPI> ships, InteractionDialogAPI dialog) {
        StringBuilder sb = new StringBuilder();
        for (FleetMemberAPI m : ships) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(m.getHullSpec().getHullName()).append(" (").append(Json.countDMods(m)).append(" dmods)");
        }
        eventLog.add("ships recovered: " + sb, null);
    }

    private static Map<String, Long> playerCargo() {
        Map<String, Long> m = new LinkedHashMap<>();
        try {
            for (CargoStackAPI s : Global.getSector().getPlayerFleet().getCargo().getStacksCopy()) {
                if (s.getSize() <= 0) continue;
                m.merge(s.getDisplayName(), (long) Math.round(s.getSize()), Long::sum);
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        return m;
    }

    private static JSONObject diff(Map<String, Long> before, Map<String, Long> after) throws Exception {
        JSONObject o = new JSONObject();
        Set<String> names = new LinkedHashSet<>(before.keySet());
        names.addAll(after.keySet());
        for (String n : names) {
            long d = after.getOrDefault(n, 0L) - before.getOrDefault(n, 0L);
            if (d != 0) o.put(n, d);
        }
        return o;
    }

    private static void finish() {
        if (currentLoot == null || playerBefore == null) return;
        try {
            JSONObject d = diff(playerBefore, playerCargo());
            eventLog.add("loot closed at " + currentSource + ": player cargo change (+ taken, - dropped or used)", d);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        currentLoot = null;
        initial = null;
        playerBefore = null;
    }

    static JSONObject current() throws Exception {
        if (currentLoot == null) return null;
        if (Global.getSector().getCampaignUI().getCurrentInteractionDialog() == null) {
            finish();
            return null;
        }
        JSONObject o = new JSONObject();
        o.put("source", currentSource);
        o.put("note", "The game runs no scripts while the loot grid is open: 'remaining' is only current once the grid is closed. Compare playerCargoChangeSinceOpen, which is computed at dump time.");
        o.put("shownSecondsAgo", (System.currentTimeMillis() - shownAtMillis) / 1000);
        o.put("remaining", Json.stacks(currentLoot, 1000));
        o.put("credits", Math.round(currentLoot.getCredits().get()));
        if (initial != null) o.put("initiallyOffered", initial.get("items"));
        if (playerBefore != null) o.put("playerCargoChangeSinceOpen", diff(playerBefore, playerCargo()));
        return o;
    }
}
