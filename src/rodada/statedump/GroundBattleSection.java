package rodada.statedump;

import exerelin.campaign.intel.groundbattle.GroundBattleIntel;
import exerelin.campaign.intel.groundbattle.GroundBattleSide;
import exerelin.campaign.intel.groundbattle.GroundUnit;
import exerelin.campaign.intel.groundbattle.IndustryForBattle;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Map;

final class GroundBattleSection {
    private GroundBattleSection() {
    }

    static JSONArray battles(com.fs.starfarer.api.campaign.SectorAPI sector) throws Exception {
        JSONArray a = new JSONArray();
        com.fs.starfarer.api.campaign.econ.MarketAPI here = null;
        try {
            com.fs.starfarer.api.campaign.SectorEntityToken t = sector.getCampaignUI().getCurrentInteractionDialog() == null ? null
                    : sector.getCampaignUI().getCurrentInteractionDialog().getInteractionTarget();
            if (t != null) here = t.getMarket();
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        for (GroundBattleIntel gb : GroundBattleIntel.getOngoing()) {
            boolean mine = gb.isPlayerAttacker() != null || gb.getMarket() == here;
            if (!mine) continue;
            a.put(one(gb, gb.getMarket() == here));
        }
        return a;
    }

    private static JSONObject one(GroundBattleIntel gb, boolean here) throws Exception {
        JSONObject o = new JSONObject();
        o.put("market", gb.getMarket().getName());
        if (here) o.put("atThisMarket", true);
        o.put("turn", gb.getTurnNum());
        Boolean pa = gb.isPlayerAttacker();
        o.put("player", pa == null ? "not involved" : pa ? "attacker" : "defender");
        if (gb.getOutcome() != null) o.put("outcome", gb.getOutcome().name());
        o.put("unitSize", gb.getUnitSize().name());
        if (gb.isCramped()) o.put("cramped", true);
        o.put("attacker", side(gb.getSide(true)));
        o.put("defender", side(gb.getSide(false)));
        JSONArray inds = new JSONArray();
        for (IndustryForBattle ifb : gb.getIndustries()) {
            JSONObject i = new JSONObject();
            i.put("name", ifb.getName());
            i.put("heldBy", ifb.heldByAttacker ? "attacker" : "defender");
            i.put("attackerStrength", Math.round(ifb.getStrength(true)));
            i.put("defenderStrength", Math.round(ifb.getStrength(false)));
            if (ifb.isContested()) i.put("contested", true);
            if (ifb.hasLootables() && !ifb.isLooted()) i.put("lootable", true);
            inds.put(i);
        }
        o.put("industries", inds);
        JSONObject st = new JSONObject();
        float as = gb.getSide(true).getStrength(), ds = gb.getSide(false).getStrength();
        st.put("attacker", Math.round(as));
        st.put("defender", Math.round(ds));
        if (ds > 0) st.put("attackerToDefenderRatio", Math.round(as / ds * 100f) / 100f);
        o.put("strength", st);
        o.put("note", "Nexerelin ground battle. Each turn units on an industry fight; the side with more strength there inflicts more casualties and morale damage; units below ~30% morale stop attacking and may rout. Holding an industry captures it; the attacker wins when it holds every industry or the defenders are gone, and loses when its units are gone or withdrawn. Movement points limit how many units can move per turn.");
        return o;
    }

    private static JSONObject side(GroundBattleSide s) throws Exception {
        JSONObject o = new JSONObject();
        if (s.getFaction() != null) o.put("faction", s.getFaction().getDisplayName());
        o.put("strength", Math.round(s.getStrength()));
        o.put("movementPointsLeft", s.getMovementPointsRemaining());
        JSONArray units = new JSONArray();
        int personnel = 0;
        for (GroundUnit u : s.getUnits()) {
            JSONObject j = new JSONObject();
            j.put("name", u.getName());
            j.put("type", u.getUnitDef() != null ? u.getUnitDef().id : String.valueOf(u.getType()));
            if (u.isPlayer()) j.put("player", true);
            j.put("personnel", u.getPersonnel());
            j.put("size", u.getSize());
            j.put("morale%", Math.round(u.getMorale() * 100f));
            j.put("attackStrength", Math.round(u.getAttackStrength()));
            if (u.getLocation() != null) j.put("at", u.getLocation().getName());
            else j.put("at", u.isDeployed() ? "?" : "not deployed (in fleet)");
            if (u.getDestination() != null) j.put("movingTo", u.getDestination().getName());
            if (u.isWithdrawing()) j.put("withdrawing", true);
            if (u.isReorganizing()) j.put("reorganizing", true);
            personnel += u.getPersonnel();
            units.put(j);
        }
        o.put("units", units);
        o.put("personnel", personnel);
        Map<String, Integer> losses = s.getLossesV2();
        if (losses != null && !losses.isEmpty()) o.put("losses", new JSONObject(losses));
        return o;
    }
}
