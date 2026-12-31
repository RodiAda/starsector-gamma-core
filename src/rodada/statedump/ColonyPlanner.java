package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CommDirectoryEntryAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.characters.AdminData;
import com.fs.starfarer.api.characters.MutableCharacterStatsAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.ids.Commodities;
import com.fs.starfarer.api.impl.campaign.ids.Ranks;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;

final class ColonyPlanner {
    private ColonyPlanner() {
    }

    static JSONObject relay(MarketAPI m) throws Exception {
        StarSystemAPI sys = m.getStarSystem();
        if (sys == null) return null;
        JSONObject o = new JSONObject();
        JSONArray existing = new JSONArray();
        for (SectorEntityToken e : sys.getEntitiesWithTag(Tags.COMM_RELAY)) {
            existing.put(e.getName() + (e.hasTag(Tags.MAKESHIFT) ? " (makeshift)" : "") + ", owner " + e.getFaction().getDisplayName());
        }
        o.put("relaysInSystem", existing);
        int stable = sys.getEntitiesWithTag(Tags.STABLE_LOCATION).size();
        o.put("freeStableLocations", stable);
        if (ModSections.enabled("aotd_theory_of_toolbox")) {
            o.put("builtVia", "AoTD Theory of Toolbox: the vanilla 'Construct a makeshift comm relay' option at a stable location is replaced. "
                    + "Build it as a system structure (state.systemStructures for this system: price, progress, what is already ordered). "
                    + "A makeshift relay costs credits plus 80 Spaceframe Modules over 2 months, a Domain-era one 900. Makeshift +1 stability, Domain-era +2, and the -1 'no active comm relay' goes away");
            o.put("spaceframeModules", TotStructures.spaceframeSource());
            return o;
        }
        CargoAPI c = Global.getSector().getPlayerFleet().getCargo();
        JSONObject cost = new JSONObject();
        cost.put("Heavy Machinery", need(c, Commodities.HEAVY_MACHINERY, 15));
        cost.put("Metals", need(c, Commodities.METALS, 30));
        cost.put("Transplutonics", need(c, Commodities.RARE_METALS, 5));
        o.put("makeshiftBuildCost", cost);
        o.put("howTo", "Fly to a free stable location in the system, interact, choose 'Construct a makeshift comm relay'. Resources come from fleet cargo. A makeshift relay gives +1 stability to colonies in the system (a Domain relay +2) and removes the -1 'no active comm relay' penalty; it also lets you see remote prices in range. A sensor array or nav buoy can be built the same way instead.");
        return o;
    }

    private static String need(CargoAPI c, String id, int n) {
        int have = Math.round(c.getCommodityQuantity(id));
        return n + " (have " + have + ")";
    }

    static JSONObject admins(MarketAPI here) throws Exception {
        JSONObject o = new JSONObject();
        JSONArray mine = new JSONArray();
        for (AdminData ad : Global.getSector().getCharacterData().getAdmins()) {
            JSONObject a = person(ad.getPerson());
            a.put("assignedTo", ad.getMarket() == null ? "unassigned" : ad.getMarket().getName());
            mine.put(a);
        }
        o.put("yourAdmins", mine);
        o.put("adminLimit", Math.round(Global.getSector().getPlayerStats().getAdminNumber().getModifiedValue()));
        JSONArray hire = new JSONArray();
        if (here != null && here.getCommDirectory() != null) {
            for (CommDirectoryEntryAPI e : here.getCommDirectory().getEntriesCopy()) {
                if (e.isHidden() || !(e.getEntryData() instanceof PersonAPI)) continue;
                PersonAPI p = (PersonAPI) e.getEntryData();
                if (!Ranks.POST_FREELANCE_ADMIN.equals(p.getPostId())) continue;
                JSONObject a = person(p);
                a.put("market", here.getName());
                hire.put(a);
            }
        }
        o.put("hireableHere", hire);
        o.put("note", "Freelance administrators are hired in a market's comm directory; only the docked market is visible (as in game). Without an admin a colony uses your own skills; each colony beyond your limit without admins costs stability.");
        return o;
    }

    private static JSONObject person(PersonAPI p) throws Exception {
        JSONObject a = new JSONObject();
        a.put("name", p.getNameString());
        try {
            a.put("salaryPerMonth", Math.round(Misc.getAdminSalary(p)));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        JSONArray sk = new JSONArray();
        for (MutableCharacterStatsAPI.SkillLevelAPI s : p.getStats().getSkillsCopy()) {
            if (s.getLevel() <= 0 || s.getSkill() == null || s.getSkill().isAptitudeEffect()) continue;
            String d = "";
            try {
                for (com.fs.starfarer.api.characters.SkillSpecAPI.SkillEffectSpecAPI ef : s.getSkill().getEffectsAPI()) {
                    if (ef.getAsLevelBasedEffect() != null) d += ef.getAsLevelBasedEffect().getEffectDescription(s.getLevel()) + "; ";
                }
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            sk.put(s.getSkill().getName() + (d.isEmpty() ? "" : ": " + d.trim()));
        }
        a.put("skills", sk);
        return a;
    }

    static JSONArray preview(final Industry ind) {
        JSONArray a = new JSONArray();
        MarketGuard guard = new MarketGuard(ind.getMarket());
        String t;
        try {
            t = UiText.render(new UiText.Painter() {
                public void paint(TooltipMakerAPI tt) {
                    ind.createTooltip(Industry.IndustryTooltipMode.ADD_INDUSTRY, tt, false);
                }
            });
        } finally {
            guard.restore();
        }
        if (t != null) a.put(t);
        return a;
    }

    static JSONObject shipLine(FleetMemberAPI fm) throws Exception {
        JSONObject s = new JSONObject();
        s.put("ship", fm.getHullSpec().getHullName() + " \"" + fm.getShipName() + "\"");
        s.put("size", fm.getHullSpec().getHullSize().name());
        s.put("dp", Math.round(fm.getDeploymentPointsCost()));
        int d = com.fs.starfarer.api.impl.campaign.DModManager.getNumDMods(fm.getVariant());
        if (d > 0) s.put("dmods", d);
        s.put("crewMin", Math.round(fm.getHullSpec().getMinCrew()));
        s.put("cargo", Math.round(fm.getHullSpec().getCargo()));
        s.put("fuel", Math.round(fm.getHullSpec().getFuel()));
        if (fm.isCivilian()) s.put("civilian", true);
        s.put("captainSlot", ShipSection.captainSlot(fm));
        ShipSection.addStoredDetail(fm, s);
        return s;
    }
}
