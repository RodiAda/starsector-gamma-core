package rodada.statedump;

import com.fs.starfarer.api.Global;
import data.kaysaar.aotd.vok.campaign.econ.colonydevelopment.models.BaseColonyDevelopment;
import data.kaysaar.aotd.vok.campaign.econ.colonydevelopment.models.ColonyDevelopmentManager;
import data.kaysaar.aotd.vok.scripts.research.AoTDFactionResearchManager;
import data.kaysaar.aotd.vok.scripts.research.AoTDMainResearchManager;
import data.kaysaar.aotd.vok.scripts.research.models.ResearchOption;
import data.kaysaar.aotd.vok.scripts.research.models.ResearchRewardType;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Map;

final class AotdSection {
    private AotdSection() {
    }

    static String missingResearch(String industryId, com.fs.starfarer.api.campaign.econ.MarketAPI m) {
        AoTDMainResearchManager main = AoTDMainResearchManager.getInstance();
        if (main == null) return null;
        String missing = null;
        for (AoTDFactionResearchManager mgr : main.getFactionResearchManagers()) {
            if (mgr.getFaction() == null || !mgr.getFaction().isPlayerFaction()) continue;
            for (ResearchOption r : mgr.getResearchRepoOfFaction()) {
                if (r.Rewards == null || r.Rewards.get(industryId) != ResearchRewardType.INDUSTRY) continue;
                if (r.isResearched()) return null;
                missing = missing == null ? r.Name : missing + " or " + r.Name;
            }
        }
        return missing;
    }

    static String researchUnlocking(String rewardId) {
        AoTDMainResearchManager main = AoTDMainResearchManager.getInstance();
        if (main == null) return null;
        for (AoTDFactionResearchManager mgr : main.getFactionResearchManagers()) {
            if (mgr.getFaction() == null || !mgr.getFaction().isPlayerFaction()) continue;
            for (ResearchOption r : mgr.getResearchRepoOfFaction()) {
                if (r.Rewards != null && r.Rewards.containsKey(rewardId)) return r.Name + (r.isResearched() ? " (researched: add the ability to your bar)" : " (not researched)");
            }
        }
        return null;
    }

    static java.util.Set<String> researchedNames() {
        java.util.Set<String> out = new java.util.HashSet<String>();
        AoTDMainResearchManager main = AoTDMainResearchManager.getInstance();
        if (main == null) return out;
        for (AoTDFactionResearchManager m : main.getFactionResearchManagers()) {
            if (m.getFaction() == null || !m.getFaction().isPlayerFaction()) continue;
            for (ResearchOption r : m.getResearchRepoOfFaction()) if (r.isResearched()) out.add(r.Name);
        }
        return out;
    }

    static JSONObject research() throws Exception {
        AoTDMainResearchManager main = AoTDMainResearchManager.getInstance();
        if (main == null) return null;
        AoTDFactionResearchManager mgr = playerManager(main);
        if (mgr == null) return null;
        JSONObject o = new JSONObject();
        ResearchOption cur = mgr.getCurrentFocus();
        if (cur != null) o.put("current", option(cur, mgr));
        JSONArray queue = new JSONArray();
        try {
            for (ResearchOption q : mgr.getQueueManager().getQueuedResearchOptions()) queue.put(q.Name);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        o.put("queue", queue);
        try {
            float sp = mgr.getResearchSpeedBonus().getModifiedValue();
            if (sp != 0f) o.put("researchSpeedBonus", Json.round1(sp));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        JSONArray council = new JSONArray();
        try {
            for (final data.kaysaar.aotd.vok.scripts.research.scientist.models.ScientistPerson sp : mgr.getResearchCouncil()) {
                JSONObject so = new JSONObject();
                so.put("name", sp.getScientistPerson().getNameString());
                if (sp == mgr.currentHeadOfCouncil) so.put("head", true);
                so.put("salary", sp.getMonthlySalary());
                so.put("passive", sp.getPassiveSkillName());
                so.put("active", sp.getActiveSkillName());
                String pt = UiText.render(new UiText.Painter() {
                    public void paint(com.fs.starfarer.api.ui.TooltipMakerAPI t) {
                        sp.createPassiveSkillDescription(t);
                    }
                });
                String at = UiText.render(new UiText.Painter() {
                    public void paint(com.fs.starfarer.api.ui.TooltipMakerAPI t) {
                        sp.createActiveSkillDescription(t);
                    }
                });
                if (pt != null) so.put("passiveText", pt);
                if (at != null) so.put("activeText", at);
                council.put(so);
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        o.put("researchCouncil", council);
        o.put("howResearchWorks", "Pick a project in the research screen; its item cost (Research Databank etc.) is paid at start."
                + " Research progresses ONLY while the player owns at least one functional Research Facility or Black Site (AoTD code:"
                + " no facility = no progress at all); each extra facility (up to 8) adds +10% speed, scientists add more."
                + " Databank sources: reference/item_sources.md.");
        try {
            int fac = mgr.getAmountOfResearchFacilities();
            o.put("researchFacilities", fac);
            o.put("blackSites", mgr.getAmountOfBlackSites());
            if (fac == 0 && cur != null) o.put("researchStalled", "yes: no functional Research Facility or Black Site, so the current project does not progress");
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        if (cur != null) {
            try {
                o.put("currentDaysSpent", Json.round1(cur.daysSpentOnResearching));
                o.put("currentProgressPercent", cur.getPercentageProgress());
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        JSONArray done = new JSONArray();
        JSONArray available = new JSONArray();
        JSONArray locked = new JSONArray();
        for (ResearchOption r : mgr.getResearchRepoOfFaction()) {
            if (r.isResearched()) {
                done.put(r.Name);
                continue;
            }
            boolean ready = true;
            if (r.ReqTechsToResearchFirst != null) {
                for (String req : r.ReqTechsToResearchFirst) {
                    ResearchOption ro = mgr.getResearchOptionFromRepo(req);
                    if (ro != null && !ro.isResearched()) ready = false;
                }
            }
            (ready ? available : locked).put(option(r, mgr));
        }
        o.put("researched", done);
        o.put("available", available);
        o.put("locked", locked);
        return o;
    }

    private static JSONObject option(ResearchOption r, AoTDFactionResearchManager mgr) throws Exception {
        JSONObject o = new JSONObject();
        o.put("name", r.Name);
        if (r.Tier != null) o.put("tier", r.Tier.toString());
        o.put("days", Math.round(r.TimeToResearch));
        if (r.daysSpentOnResearching > 0) o.put("progress%", r.getPercentageProgress());
        JSONArray req = new JSONArray();
        if (r.ReqTechsToResearchFirst != null) {
            for (String id : r.ReqTechsToResearchFirst) {
                ResearchOption ro = mgr.getResearchOptionFromRepo(id);
                req.put(ro == null ? id : ro.Name + (ro.isResearched() ? " (done)" : ""));
            }
        }
        if (req.length() > 0) o.put("requires", req);
        if (r.ReqItemsToResearchFirst != null && !r.ReqItemsToResearchFirst.isEmpty() && !r.havePaidForResearch) {
            JSONObject items = new JSONObject();
            for (Map.Entry<String, Integer> e : r.ReqItemsToResearchFirst.entrySet()) items.put(itemName(e.getKey()), e.getValue());
            o.put("costItems", items);
        }
        if (r.otherReq != null && !r.metOtherReq) o.put("otherRequirement", String.valueOf(r.otherReq.two != null ? r.otherReq.two : r.otherReq.one));
        JSONArray rewards = new JSONArray();
        if (r.Rewards != null) {
            for (Map.Entry<String, ResearchRewardType> e : r.Rewards.entrySet()) rewards.put(rewardName(e.getKey(), e.getValue()));
        }
        if (rewards.length() > 0) o.put("unlocks", rewards);
        return o;
    }

    private static String itemName(String id) {
        try {
            if (Global.getSettings().getCommoditySpec(id) != null) return Global.getSettings().getCommoditySpec(id).getName();
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        try {
            if (Global.getSettings().getSpecialItemSpec(id) != null) return Global.getSettings().getSpecialItemSpec(id).getName();
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        return id;
    }

    private static String rewardName(String id, ResearchRewardType t) {
        try {
            switch (t) {
                case INDUSTRY:
                    return "industry " + Global.getSettings().getIndustrySpec(id).getName();
                case SHIP:
                    return "ship " + Global.getSettings().getHullSpec(id).getHullName();
                case WEAPON:
                    return "weapon " + Global.getSettings().getWeaponSpec(id).getWeaponName();
                default:
                    break;
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        return String.valueOf(t).toLowerCase() + " " + id;
    }

    private static final java.util.Map<String, String> planTexts = new java.util.HashMap<String, String>();

    static JSONObject developmentPlans() throws Exception {
        java.util.List<com.fs.starfarer.api.campaign.econ.MarketAPI> own = com.fs.starfarer.api.util.Misc.getPlayerMarkets(true);
        if (own.isEmpty()) return null;
        final com.fs.starfarer.api.campaign.econ.MarketAPI sample = own.get(0);
        java.util.List<com.fs.starfarer.api.campaign.PlanetAPI> free = new java.util.ArrayList<com.fs.starfarer.api.campaign.PlanetAPI>();
        com.fs.starfarer.api.campaign.LocationAPI here = Global.getSector().getPlayerFleet().getContainingLocation();
        if (here != null && !here.isHyperspace()) {
            for (com.fs.starfarer.api.campaign.PlanetAPI p : here.getPlanets()) {
                if (!p.isStar() && p.getMarket() != null && p.getMarket().isPlanetConditionMarketOnly()
                        && p.getMarket().getSurveyLevel() == com.fs.starfarer.api.campaign.econ.MarketAPI.SurveyLevel.FULL) free.add(p);
            }
        }
        JSONArray plans = new JSONArray();
        for (java.util.Map.Entry<String, BaseColonyDevelopment> e : ColonyDevelopmentManager.getInstance().getDevelopmentScripts().entrySet()) {
            final BaseColonyDevelopment d = e.getValue();
            JSONObject o = new JSONObject();
            o.put("id", e.getKey());
            o.put("name", d.getName());
            JSONArray used = new JSONArray();
            for (com.fs.starfarer.api.campaign.econ.MarketAPI m : own) {
                if (e.getKey().equals(ColonyDevelopmentManager.getColonyDevPlanIfPresent(m))) used.put(m.getName());
            }
            if (used.length() > 0) o.put("usedBy", used);
            JSONArray fits = new JSONArray();
            for (com.fs.starfarer.api.campaign.PlanetAPI p : free) {
                try {
                    if (d.canShowOnMarket(p.getMarket()) && d.canBeAppliedOnMarket(p.getMarket())) fits.put(p.getName());
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
            }
            if (fits.length() > 0) o.put("availableForPlanetsHere", fits);
            String text = planTexts.get(e.getKey());
            if (text == null) {
                text = UiText.render(new UiText.Painter() {
                    public void paint(com.fs.starfarer.api.ui.TooltipMakerAPI t) {
                        d.generateDetailingTooltip(sample, t);
                    }
                });
                if (text != null) planTexts.put(e.getKey(), text);
            }
            if (text != null) o.put("text", text);
            plans.put(o);
        }
        JSONObject o = new JSONObject();
        o.put("note", "the plan is chosen once, in the dialog shown when a colony is established; the mod has no way to change it on an existing colony, so weigh it before colonizing");
        o.put("plans", plans);
        return o;
    }

    private static AoTDFactionResearchManager playerManager(AoTDMainResearchManager main) {
        AoTDFactionResearchManager mgr = null;
        if (main == null) return null;
        for (AoTDFactionResearchManager m : main.getFactionResearchManagers()) {
            if (m.getFaction() != null && m.getFaction().isPlayerFaction()) mgr = m;
        }
        return mgr;
    }

    static boolean researchIdle() {
        try {
            AoTDFactionResearchManager mgr = playerManager(AoTDMainResearchManager.getInstance());
            return mgr != null && mgr.getCurrentFocus() == null && mgr.getAmountOfResearchFacilities() > 0;
        } catch (Throwable t) {
            Diag.swallow(t);
            return false;
        }
    }
}
