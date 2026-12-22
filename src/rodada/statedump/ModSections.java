package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import exerelin.campaign.AllianceManager;
import exerelin.campaign.CovertOpsManager;
import exerelin.campaign.alliances.Alliance;
import exerelin.campaign.intel.agents.AgentIntel;
import org.json.JSONArray;
import org.json.JSONObject;
import second_in_command.SCData;
import second_in_command.SCUtils;
import second_in_command.specs.SCOfficer;
import second_in_command.specs.SCSkillSpec;
import starship_legends.LoyaltyLevel;
import starship_legends.RepRecord;
import starship_legends.Trait;

final class ModSections {
    private ModSections() {
    }

    static boolean enabled(String id) {
        return Global.getSettings().getModManager().isModEnabled(id);
    }

    static JSONObject starshipLegends(FleetMemberAPI m) throws Exception {
        if (!enabled("sun_starship_legends") || !RepRecord.existsFor(m)) return null;
        RepRecord rec = RepRecord.get(m);
        JSONObject o = new JSONObject();
        JSONArray good = new JSONArray();
        JSONArray bad = new JSONArray();
        for (Trait t : rec.getTraits()) {
            String name = t.getName(true, false);
            if (t.isMalus()) bad.put(name);
            else good.put(name);
        }
        o.put("traits", good);
        if (bad.length() > 0) o.put("flaws", bad);
        try {
            if (rec.getTier() != null) o.put("tier", rec.getTier().getDisplayName());
            o.put("xp", rec.getXp());
            if (rec.hasMaximumTraits()) o.put("maxTraits", true);
            else o.put("xpForNextTrait", RepRecord.getXpRequiredToLevelUp(m));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        PersonAPI cap = m.getCaptain();
        if (cap != null && !cap.isDefault()) {
            LoyaltyLevel ll = rec.getLoyalty(cap);
            if (ll != null) {
                o.put("crewLoyalty", ll.getName());
                try {
                    o.put("loyaltyXp", rec.getLoyaltyXp(cap));
                    if (ll.getXpToImprove() > 0) o.put("loyaltyXpToImprove", ll.getXpToImprove());
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
            }
        }
        return o;
    }

    static JSONArray secondInCommand() throws Exception {
        if (!enabled("second_in_command")) return null;
        SCData data = SCUtils.getPlayerData();
        JSONArray a = new JSONArray();
        for (SCOfficer off : data.getOfficersInFleet()) {
            JSONObject o = new JSONObject();
            o.put("name", off.getPerson().getNameString());
            o.put("aptitude", off.getAptitudeSpec().getName());
            o.put("level", off.getCurrentLevel() + "/" + off.getMaxLevel());
            o.put("xp", Math.round(off.getExperiencePoints()));
            o.put("active", data.getActiveOfficers().contains(off));
            o.put("unspentPoints", off.getSkillPoints());
            try {
                JSONArray cats = new JSONArray();
                for (second_in_command.specs.SCCategorySpec c : off.getAptitudeSpec().getCategories()) cats.put(c.getName());
                if (cats.length() > 0) o.put("category", cats);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            JSONArray skills = new JSONArray();
            for (SCSkillSpec s : off.getSkillSpecs()) {
                if (off.getActiveSkillIDs().contains(s.getId())) skills.put(s.getName());
            }
            o.put("skills", skills);
            try {
                second_in_command.specs.SCBaseAptitudePlugin pl = off.getAptitudePlugin();
                if (pl.getSections().isEmpty()) pl.createSections();
                JSONArray tree = new JSONArray();
                tree.put("origin (always active): " + pl.getOriginSkillSpec().getName());
                int taken = 0;
                for (second_in_command.specs.SCAptitudeSection sec : pl.getSections()) {
                    JSONArray names = new JSONArray();
                    for (String id : sec.getSkills()) {
                        String n = id;
                        try {
                            n = second_in_command.specs.SCSpecStore.getSkillSpec(id).getName();
                        } catch (Throwable ignored) { Diag.swallow(ignored);
                        }
                        boolean have = off.getActiveSkillIDs().contains(id);
                        names.put(n + (have ? " [taken]" : ""));
                    }
                    tree.put("needs " + sec.getRequiredPreviousSkills() + " skills taken before; " + (sec.getCanChooseMultiple() ? "any number" : "pick one") + ": " + names.join(", ").replace("\"", ""));
                }
                o.put("skillTree", tree);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            a.put(o);
        }
        return a;
    }

    @SuppressWarnings("unchecked")
    private static JSONObject resignForecast(String commissionId) throws Exception {
        JSONObject o = new JSONObject();
        Object raw = Global.getSector().getPersistentData().get(exerelin.campaign.PlayerFactionStore.PLAYER_RELATIONS_KEY);
        if (!(raw instanceof java.util.Map)) {
            o.put("note", "no relations stored at commission start");
            return o;
        }
        java.util.Map<String, Float> stored = (java.util.Map<String, Float>) raw;
        java.util.Map<String, Integer> atrocities = exerelin.campaign.intel.Nex_FactionCommissionIntel.getAtrocitiesByFaction();
        float penalty = Global.getSettings().getFloat("factionCommissionRestoredRelationshipPenalty");
        JSONArray rows = new JSONArray();
        for (com.fs.starfarer.api.campaign.FactionAPI f : Global.getSector().getAllFactions()) {
            if (f.getId().equals(commissionId) || f.isPlayerFaction() || !f.isShowInIntelTab()) continue;
            Float prev = stored.get(f.getId());
            if (prev == null) continue;
            float cur = f.getRelToPlayer().getRel();
            float after = cur;
            boolean blocked = atrocities.containsKey(f.getId());
            if (!blocked && cur < prev - penalty) after = prev - penalty;
            JSONObject r = new JSONObject();
            r.put("faction", f.getDisplayName());
            r.put("beforeCommission", Math.round(prev * 100f));
            r.put("now", Math.round(cur * 100f));
            r.put("afterResign", Math.round(after * 100f));
            r.put("afterResignLevel", com.fs.starfarer.api.campaign.RepLevel.getLevelFor(after).getDisplayName());
            if (blocked) r.put("noRestore", "player bombarded this faction's market");
            rows.put(r);
        }
        o.put("relations", rows);
        o.put("rule", "On resignation relations that fell during the commission rise back to the stored value minus " + Math.round(penalty * 100f) + "; improved ones stay. The commissioning faction keeps its current relation. Stipend and commission bounties stop; colonies stay the player's.");
        return o;
    }

    static JSONObject nexerelin() throws Exception {
        if (!enabled("nexerelin")) return null;
        JSONObject o = new JSONObject();
        JSONArray alliances = new JSONArray();
        for (Alliance al : AllianceManager.getAllianceList()) {
            JSONObject ao = new JSONObject();
            ao.put("name", al.getName());
            ao.put("alignment", String.valueOf(al.getAlignment()));
            JSONArray members = new JSONArray();
            for (String f : al.getMembersSorted()) members.put(Json.factionName(f));
            ao.put("members", members);
            alliances.put(ao);
        }
        o.put("alliances", alliances);
        try {
            o.put("playerAlignedFaction", Json.factionName(exerelin.campaign.PlayerFactionStore.getPlayerFactionId()));
            o.put("relationNote", "Nexerelin syncs the player's relations with playerAlignedFaction (commission or own faction): its wars and peace treaties become the player's, and the player's colonies share that standing.");
            String commissionId = com.fs.starfarer.api.util.Misc.getCommissionFactionId();
            if (commissionId != null) o.put("ifResignCommission", resignForecast(commissionId));
            if (commissionId != null) {
                com.fs.starfarer.api.campaign.FactionAPI cf = Global.getSector().getFaction(commissionId);
                JSONObject co = new JSONObject();
                co.put("faction", cf.getDisplayName());
                co.put("relation", Math.round(cf.getRelToPlayer().getRel() * 100f));
                co.put("relationLevel", cf.getRelToPlayer().getLevel().getDisplayName());
                o.put("commission", co);
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        JSONArray agents = new JSONArray();
        for (AgentIntel ag : CovertOpsManager.getAgentsStatic()) {
            JSONObject go = new JSONObject();
            go.put("name", ag.getAgent().getNameString());
            go.put("level", ag.getLevel());
            JSONArray spec = new JSONArray();
            for (Object s : ag.getSpecializationsCopy()) spec.put(String.valueOf(s));
            go.put("specializations", spec);
            MarketAPI mk = ag.getMarket();
            go.put("market", mk == null ? JSONObject.NULL : mk.getName());
            Object cur = Refl.field(ag, "currentAction");
            if (cur instanceof exerelin.campaign.intel.agents.CovertActionIntel) {
                exerelin.campaign.intel.agents.CovertActionIntel ca = (exerelin.campaign.intel.agents.CovertActionIntel) cur;
                JSONObject ao = new JSONObject();
                ao.put("action", ca.getActionName(true));
                Object left = Refl.field(ca, "daysRemaining");
                if (left != null) ao.put("daysRemaining", Math.round(((Number) left).floatValue()));
                ao.put("daysTotal", Math.round(ca.getTimeNeeded()));
                Object tm = Refl.field(ca, "market");
                if (tm instanceof MarketAPI) ao.put("target", ((MarketAPI) tm).getName());
                go.put("currentAction", ao);
            }
            Object queue = Refl.field(ag, "actionQueue");
            if (queue instanceof java.util.List) go.put("queuedActions", ((java.util.List<?>) queue).size());
            agents.put(go);
        }
        o.put("agents", agents);
        return o;
    }
}
