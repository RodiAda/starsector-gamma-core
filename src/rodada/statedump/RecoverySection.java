package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FleetEncounterContextPlugin;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.DerelictShipEntityPlugin;
import com.fs.starfarer.api.impl.campaign.FleetEncounterContext;
import com.fs.starfarer.api.impl.campaign.FleetInteractionDialogPluginImpl;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.special.ShipRecoverySpecial;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

final class RecoverySection {
    private static final int MAX_SALVAGE = 40;

    private RecoverySection() {
    }

    static JSONObject postBattle(SectorAPI sector) throws Exception {
        InteractionDialogAPI dialog = sector.getCampaignUI().getCurrentInteractionDialog();
        if (dialog == null || !(dialog.getPlugin() instanceof FleetInteractionDialogPluginImpl)) return null;
        Object ctxObj = ((FleetInteractionDialogPluginImpl) dialog.getPlugin()).getContext();
        if (!(ctxObj instanceof FleetEncounterContext)) return null;
        final FleetEncounterContext ctx = (FleetEncounterContext) ctxObj;
        CampaignFleetAPI pf = sector.getPlayerFleet();
        JSONObject o = new JSONObject();
        if (ctx.getWinner() != null) o.put("winner", ctx.getWinner() == pf ? "player" : ctx.getWinner().getFullName());
        float contrib = 1f;
        try {
            contrib = ctx.computePlayerContribFraction();
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        o.put("playerContribution%", Math.round(contrib * 100f));
        JSONArray enemyDisabled = new JSONArray();
        JSONArray enemyDestroyed = new JSONArray();
        JSONArray ownLost = new JSONArray();
        if (ctx.getBattle() != null) {
            for (CampaignFleetAPI f : ctx.getBattle().getBothSides()) {
                FleetEncounterContextPlugin.DataForEncounterSide data = ctx.getDataFor(f);
                if (data == null) continue;
                boolean own = ctx.getBattle().getPlayerSide().contains(f);
                for (FleetMemberAPI m : data.getDisabledInLastEngagement()) {
                    (own ? ownLost : enemyDisabled).put(member(m, own ? "disabled" : null));
                }
                for (FleetMemberAPI m : data.getDestroyedInLastEngagement()) {
                    (own ? ownLost : enemyDestroyed).put(member(m, own ? "destroyed" : null));
                }
            }
        }
        o.put("enemyDisabled", enemyDisabled);
        o.put("enemyDestroyed", enemyDestroyed);
        Json.put(o, "battleLoot", new Json.Section() { public Object get() throws Exception { return ctx.getLoot() == null ? null : Json.stacks(ctx.getLoot(), 300); } });
        if (ownLost.length() > 0) o.put("ownShipsDown", ownLost);
        JSONArray story = new JSONArray();
        List<FleetMemberAPI> storyList = ctx.getStoryRecoverableShips();
        if (storyList != null) for (FleetMemberAPI m : storyList) story.put(member(m, null));
        if (story.length() > 0) o.put("storyPointRecoverable", story);
        o.put("note", "storyPointRecoverable is exact once the recovery screen was prepared.");
        return o;
    }

    static JSONArray predicted(SectorAPI sector) throws Exception {
        InteractionDialogAPI dialog = sector.getCampaignUI().getCurrentInteractionDialog();
        if (dialog == null || !(dialog.getPlugin() instanceof FleetInteractionDialogPluginImpl)) return null;
        Object ctxObj = ((FleetInteractionDialogPluginImpl) dialog.getPlugin()).getContext();
        if (!(ctxObj instanceof FleetEncounterContext)) return null;
        FleetEncounterContext ctx = (FleetEncounterContext) ctxObj;
        if (ctx.getBattle() == null || ctx.getBattle().getPlayerSide() == null) return null;
        CampaignFleetAPI pf = sector.getPlayerFleet();
        float contrib = 1f;
        try {
            contrib = ctx.computePlayerContribFraction();
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        JSONArray likely = new JSONArray();
        for (CampaignFleetAPI f : ctx.getBattle().getBothSides()) {
            if (ctx.getBattle().getPlayerSide().contains(f)) continue;
            FleetEncounterContextPlugin.DataForEncounterSide data = ctx.getDataFor(f);
            if (data == null) continue;
            for (FleetMemberAPI m : data.getDisabledInLastEngagement()) if (recoverable(m, pf, contrib)) likely.put(member(m, "disabled"));
            for (FleetMemberAPI m : data.getDestroyedInLastEngagement()) if (recoverable(m, pf, contrib * 0.5f)) likely.put(member(m, "destroyed"));
        }
        return likely.length() == 0 ? null : likely;
    }

    private static boolean recoverable(FleetMemberAPI m, CampaignFleetAPI pf, float mult) {
        try {
            if (Misc.isUnboardable(m)) return false;
            return Misc.isShipRecoverable(m, pf, false, false, mult);
        } catch (Throwable t) { Diag.swallow(t);
            return false;
        }
    }

    private static JSONObject member(FleetMemberAPI m, String state) throws Exception {
        JSONObject o = new JSONObject();
        o.put("hull", m.getHullSpec().getHullName());
        o.put("size", m.getHullSpec().getHullSize().name());
        o.put("variant", m.getVariant().getDisplayName());
        o.put("dmods", Json.countDMods(m));
        o.put("baseValue", Math.round(m.getBaseValue()));
        if (m.getShipName() != null) o.put("name", m.getShipName());
        if (state != null) o.put("state", state);
        return o;
    }

    static JSONArray salvageNearby(SectorAPI sector) throws Exception {
        final CampaignFleetAPI pf = sector.getPlayerFleet();
        List<SectorEntityToken> list = new ArrayList<SectorEntityToken>();
        for (SectorEntityToken e : pf.getContainingLocation().getAllEntities()) {
            if (e.hasTag(Tags.SALVAGEABLE) && (e.isVisibleToPlayerFleet() || e.isDiscoverable() == false)) list.add(e);
        }
        Collections.sort(list, new Comparator<SectorEntityToken>() {
            public int compare(SectorEntityToken a, SectorEntityToken b) {
                return Float.compare(Misc.getDistance(pf, a), Misc.getDistance(pf, b));
            }
        });
        JSONArray a = new JSONArray();
        for (SectorEntityToken e : list) {
            if (a.length() >= MAX_SALVAGE) { Diag.note("RecoverySection:132", "list cut at " + MAX_SALVAGE); break; }
            JSONObject o = new JSONObject();
            o.put("name", e.getName());
            o.put("type", e.getCustomEntityType());
            o.put("distance", Math.round(Misc.getDistance(pf, e)));
            if (e.getCustomPlugin() instanceof DerelictShipEntityPlugin) {
                DerelictShipEntityPlugin.DerelictShipData d = ((DerelictShipEntityPlugin) e.getCustomPlugin()).getData();
                if (d != null && d.ship != null) {
                    ShipRecoverySpecial.PerShipData ps = d.ship;
                    ShipVariantAPI v = ps.variant != null ? ps.variant : (ps.variantId != null ? Global.getSettings().getVariant(ps.variantId) : null);
                    if (v != null) {
                        o.put("hull", v.getHullSpec().getHullName());
                        o.put("size", v.getHullSpec().getHullSize().name());
                    }
                    if (ps.condition != null) o.put("condition", ps.condition.name());
                }
            }
            a.put(o);
        }
        return a;
    }
}
