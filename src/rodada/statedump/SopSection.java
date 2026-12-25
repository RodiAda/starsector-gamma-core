package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import data.scripts.factiongoals.BaseFactionGoal;
import data.scripts.factiongoals.ProsperityGoal;
import data.scripts.managers.AoTDFactionManager;
import data.scripts.managers.FactionPolicySpecManager;
import data.scripts.models.BaseFactionPolicy;
import data.scripts.models.FactionPolicySpec;
import data.scripts.models.TimelineEventType;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class SopSection {
    private static final int MONOPOLY_PERCENT = 30;

    private SopSection() {
    }

    static JSONObject seatsOfPower() throws Exception {
        AoTDFactionManager mgr = AoTDFactionManager.getInstance();
        if (mgr == null) return null;
        JSONObject o = new JSONObject();
        o.put("level", mgr.getEffectiveLevel());
        o.put("maxLevel", mgr.getMaxLevel());
        o.put("xp", mgr.getEffectiveXP());
        try {
            o.put("xpPerMonth", Math.round(mgr.getXpPointsPerMonth().getModifiedValue()));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        MarketAPI cap = mgr.getCapitalMarket();
        o.put("capital", cap == null ? "not declared" : cap.getName());
        try {
            o.put("policySlots", Math.round(mgr.availablePolicies.getModifiedValue()));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        Set<String> active = new HashSet<String>();
        JSONArray cur = new JSONArray();
        for (BaseFactionPolicy p : mgr.getCurrentFactionPolicies()) {
            if (p.getSpec() == null) continue;
            active.add(p.getSpec().getId());
            cur.put(policy(p.getSpec(), p, active));
        }
        o.put("activePolicies", cur);
        JSONArray all = new JSONArray();
        JSONArray locked = new JSONArray();
        for (FactionPolicySpec s : FactionPolicySpecManager.getFactionPolicySpecs().values()) {
            if (active.contains(s.getId())) continue;
            if (s.hasTag("hidden")) continue;
            BaseFactionPolicy p = null;
            boolean shown = true;
            try {
                p = s.getPlugin();
                shown = p == null || p.showInUI();
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            (shown ? all : locked).put(policy(s, p, active));
        }
        o.put("otherPolicies", all);
        if (locked.length() > 0) o.put("lockedPolicies", locked);
        try {
            o.put("monopolies", monopolies());
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        try {
            o.put("goals", goals(mgr));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        o.put("note", "monopolies count your share of the sector's PRODUCTION of every listed commodity, not the"
                + " export market share shown in colonies[].exports; lockedPolicies appear in the game only after the"
                + " goal that unlocks them (see goals[].thresholds[].reward) or the building they need");
        return o;
    }

    private static JSONArray monopolies() throws Exception {
        FactionAPI player = Global.getSector().getPlayerFaction();
        JSONArray out = new JSONArray();
        for (Map.Entry<String, HashSet<String>> e : ProsperityGoal.mapOfMonopolies.entrySet()) {
            JSONObject shares = new JSONObject();
            for (String id : e.getValue()) {
                double v = AoTDFactionManager.getMarketSharePercentage(id, player);
                shares.put(Global.getSettings().getCommoditySpec(id).getName(), Math.round(v * 10) / 10.0);
            }
            JSONObject o = new JSONObject();
            o.put("name", e.getKey());
            o.put("productionShare%", shares);
            o.put("need%Each", MONOPOLY_PERCENT);
            o.put("owned", AoTDFactionManager.doesHaveMonopolyOverCommodities(MONOPOLY_PERCENT,
                    e.getValue().toArray(new String[0])));
            out.put(o);
        }
        return out;
    }

    private static JSONArray goals(AoTDFactionManager mgr) throws Exception {
        JSONArray out = new JSONArray();
        for (TimelineEventType t : TimelineEventType.values()) {
            final BaseFactionGoal g = mgr.getScriptForGoal(t);
            if (g == null || g.goals == null || g.goals.isEmpty()) continue;
            JSONObject o = new JSONObject();
            o.put("name", AoTDFactionManager.getStringType(t));
            if (mgr.getGoalStat(t) != null) o.put("points", Math.round(mgr.getGoalStat(t).getModifiedValue()));
            JSONArray th = new JSONArray();
            for (final Map.Entry<String, Integer> e : g.goals.entrySet()) {
                JSONObject x = new JSONObject();
                x.put("atPoints", e.getValue());
                x.put("reached", g.reachedGoal(e.getKey()));
                String r = UiText.render(new UiText.Painter() {
                    public void paint(TooltipMakerAPI tt) {
                        g.createTooltipForSection(e.getKey(), tt);
                    }
                });
                if (r != null) x.put("reward", r);
                th.put(x);
            }
            o.put("thresholds", th);
            out.put(o);
        }
        return out;
    }

    private static JSONObject policy(FactionPolicySpec s, final BaseFactionPolicy p, Set<String> active) throws Exception {
        JSONObject o = new JSONObject();
        o.put("name", s.getName());
        if (s.getType() != null) o.put("type", s.getType().toString());
        if (!s.canBeRemoved()) o.put("permanent", true);
        if (p != null) {
            if (active.contains(s.getId())) o.put("daysActive", Math.round(p.getDaysTillPlaced()));
            try {
                o.put("canUse", p.canUsePolicy());
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            String t = UiText.render(new UiText.Painter() {
                public void paint(TooltipMakerAPI tt) {
                    p.createDetailedTooltipDescription(tt);
                }
            });
            if (t != null) o.put("text", t);
        }
        if (!s.getIncompatiblePolicyIds().isEmpty()) {
            JSONArray inc = new JSONArray();
            boolean blocked = false;
            for (String id : s.getIncompatiblePolicyIds()) {
                blocked |= active.contains(id);
                FactionPolicySpec o2 = FactionPolicySpecManager.getSpec(id);
                inc.put(o2 == null ? id : o2.getName());
            }
            o.put("incompatibleWith", inc);
            if (blocked) o.put("blockedByActivePolicy", true);
        }
        return o;
    }
}
