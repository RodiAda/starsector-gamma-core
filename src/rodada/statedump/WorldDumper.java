package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;


final class WorldDumper {
    static final String FILE_NAME = "claude_world.json";

    private WorldDumper() {
    }

    static void dump(final SectorAPI sector) throws Exception {
        UiText.newPass();
        JSONObject root = new JSONObject();
        root.put("dumpedAtMillis", System.currentTimeMillis());
        root.put("gameDate", sector.getClock().getDateString());
        Json.put(root, "surveyedPlanets", new Json.Section() { public Object get() throws Exception { return planets(sector); } });
        Json.put(root, "systems", new Json.Section() { public Object get() throws Exception { return SystemsSection.systems(sector); } });
        if (ModSections.enabled("shipmasterysystem")) Json.put(root, "shipMastery", new Json.Section() { public Object get() throws Exception { return ModExtras.shipMastery(); } });
        if (ModSections.enabled("assortment_of_things")) Json.put(root, "ratArtifacts", new Json.Section() { public Object get() throws Exception { return RatSection.artifacts(); } });
        Json.put(root, "colonyItems", new Json.Section() { public Object get() throws Exception { return ItemFit.catalog(); } });
        if (ModSections.enabled("aotd_theory_of_toolbox")) Json.put(root, "aotdEconomy", new Json.Section() { public Object get() throws Exception { return TotEconomy.dump(); } });
        Json.put(root, "hyperspace", new Json.Section() { public Object get() throws Exception { return HyperSection.hyperspace(sector); } });
        Json.put(root, "playerFactionMilitary", new Json.Section() { public Object get() throws Exception { return HyperSection.doctrine(sector); } });
        Json.put(root, "hostileBases", new Json.Section() { public Object get() throws Exception { return HyperSection.hostileBases(sector); } });
        Json.put(root, "modState", new Json.Section() { public Object get() throws Exception { return ModState.dump(sector); } });
        Json.put(root, "abilityTexts", new Json.Section() { public Object get() throws Exception { return PlayerExtras.abilityTexts(sector); } });
        Json.put(root, "skillTexts", new Json.Section() { public Object get() throws Exception { return PlayerExtras.skillTexts(sector); } });
        Json.put(root, "remotePrices", new Json.Section() { public Object get() throws Exception { return PlayerExtras.remotePrices(sector); } });
        Json.put(root, "intelDetails", new Json.Section() { public Object get() throws Exception { return IntelSection.details(sector); } });
        if (ModSections.enabled("aotd_sop")) Json.put(root, "aotdSeatsOfPower", new Json.Section() { public Object get() throws Exception { return SopSection.seatsOfPower(); } });
        if (ModSections.enabled("aotd_vok")) Json.put(root, "aotdDevelopmentPlans", new Json.Section() { public Object get() throws Exception { return AotdSection.developmentPlans(); } });
        if (ModSections.enabled("aotd_vok")) Json.put(root, "aotdResearch", new Json.Section() { public Object get() throws Exception { return AotdSection.research(); } });
        Json.put(root, "factionKnowledge", new Json.Section() { public Object get() throws Exception { return FactionKnowledge.dump(sector); } });
        Json.put(root, "markets", new Json.Section() { public Object get() throws Exception { return markets(sector); } });
        Json.put(root, "convoys", new Json.Section() { public Object get() throws Exception { return Convoys.own(); } });
        Json.put(root, "finances", new Json.Section() { public Object get() throws Exception { return ExtraSections.finances(sector); } });
        Json.put(root, "contacts", new Json.Section() { public Object get() throws Exception { return ExtraSections.contacts(sector); } });
        Json.put(root, "knownSalvage", new Json.Section() { public Object get() throws Exception { return SalvageSection.salvage(sector); } });
        Json.put(root, "exploration", new Json.Section() { public Object get() throws Exception { return ExploreSection.explore(sector, false); } });
        Json.put(root, "savedVariants", new Json.Section() { public Object get() throws Exception { return MoreSections.savedVariants(sector); } });
        Json.put(root, "customProduction", new Json.Section() { public Object get() throws Exception { return MoreSections.production(sector); } });
        Json.put(root, "storage", new Json.Section() { public Object get() throws Exception { return storage(sector); } });
        Store.writeSplit(FILE_NAME, root, false);
    }

    private static JSONArray planets(SectorAPI sector) throws Exception {
        JSONArray a = new JSONArray();
        for (StarSystemAPI sys : sector.getStarSystems()) {
            for (PlanetAPI p : sys.getPlanets()) {
                if (p.isStar()) continue;
                MarketAPI m = p.getMarket();
                if (m == null || !m.isPlanetConditionMarketOnly()) continue;
                if (m.getSurveyLevel() != MarketAPI.SurveyLevel.FULL && m.getSurveyLevel() != MarketAPI.SurveyLevel.PRELIMINARY) continue;
                JSONObject o = new JSONObject();
                o.put("name", p.getName());
                o.put("system", sys.getName());
                o.put("type", p.getTypeNameWithWorld());
                o.put("survey", m.getSurveyLevel().name());
                String claim = SystemsSection.claim(p);
                if (claim != null) o.put("claimedBy", claim);
                o.put("hazard%", Math.round(m.getHazardValue() * 100f));
                o.put("distanceLY", Json.round1(Misc.getDistanceLY(sector.getPlayerFleet().getLocationInHyperspace(), p.getLocationInHyperspace())));
                JSONArray conds = new JSONArray();
                for (MarketConditionAPI c : m.getConditions()) {
                    if (c.isSurveyed() || m.getSurveyLevel() == MarketAPI.SurveyLevel.FULL) conds.put(c.getName());
                }
                o.put("conditions", conds);
                if (m.getSurveyLevel() != MarketAPI.SurveyLevel.FULL) {
                    o.put("conditionsComplete", false);
                    o.put("conditionsNote", EconExtras.unknownNote());
                    JSONObject sc = EconExtras.surveyCost(p);
                    if (sc != null) o.put("fullSurveyCost", sc);
                }
                a.put(o);
            }
        }
        return a;
    }

    private static JSONArray markets(SectorAPI sector) throws Exception {
        JSONArray a = new JSONArray();
        for (MarketAPI m : sector.getEconomy().getMarketsCopy()) {
            if (m.isHidden() || m.getPrimaryEntity() == null) continue;
            JSONObject o = new JSONObject();
            o.put("name", m.getName());
            o.put("id", m.getId());
            o.put("faction", m.getFaction().getDisplayName());
            o.put("system", m.getStarSystem() == null ? "hyperspace" : m.getStarSystem().getName());
            org.lwjgl.util.vector.Vector2f hl = m.getPrimaryEntity().getLocationInHyperspace();
            o.put("hyperLY", new JSONArray().put(Json.round1(hl.x / 2000f)).put(Json.round1(hl.y / 2000f)));
            o.put("size", m.getSize());
            o.put("stability", Json.round1(m.getStabilityValue()));
            o.put("distanceLY", Json.round1(Misc.getDistanceLY(sector.getPlayerFleet().getLocationInHyperspace(), m.getPrimaryEntity().getLocationInHyperspace())));
            o.put("hostile", m.getFaction().isHostileTo(sector.getPlayerFaction()));
            if (m.isFreePort()) o.put("freePort", true);
            JSONArray inds = new JSONArray();
            for (com.fs.starfarer.api.campaign.econ.Industry ind : m.getIndustries()) inds.put(ind.getCurrentName());
            o.put("industries", inds);
            a.put(o);
        }
        return a;
    }

    private static JSONArray storage(SectorAPI sector) throws Exception {
        JSONArray a = new JSONArray();
        for (MarketAPI m : sector.getEconomy().getMarketsCopy()) {
            CargoAPI c = Misc.getStorageCargo(m);
            if (c == null) continue;
            boolean hasShips = !c.getMothballedShips().getMembersListCopy().isEmpty();
            if (c.getStacksCopy().isEmpty() && !hasShips) continue;
            JSONObject o = new JSONObject();
            o.put("market", m.getName());
            o.put("system", m.getStarSystem() == null ? "hyperspace" : m.getStarSystem().getName());
            o.put("faction", m.getFaction().getDisplayName());
            if (m.getPrimaryEntity() != null) o.put("distanceLY", Json.round1(Misc.getDistanceLY(sector.getPlayerFleet().getLocationInHyperspace(), m.getPrimaryEntity().getLocationInHyperspace())));
            try {
                int fee = Misc.getStorageCostPerMonth(m);
                if (fee > 0 && !m.isPlayerOwned()) o.put("storageFeePerMonth", fee);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            o.put("items", Json.stacks(c, 2000));
            float value = 0f;
            for (com.fs.starfarer.api.campaign.CargoStackAPI st : c.getStacksCopy()) value += st.getBaseValuePerUnit() * st.getSize();
            o.put("itemsBaseValue", Math.round(value));
            JSONArray ships = new JSONArray();
            for (FleetMemberAPI fm : c.getMothballedShips().getMembersListCopy()) {
                try {
                    ships.put(ColonyPlanner.shipLine(fm));
                } catch (Throwable t) { Diag.swallow(t);
                    ships.put(fm.getHullSpec().getHullName() + " \"" + fm.getShipName() + "\"");
                }
            }
            if (ships.length() > 0) o.put("ships", ships);
            a.put(o);
        }
        for (MarketAPI m : Misc.getPlayerMarkets(true)) {
            CargoAPI lc = Misc.getLocalResourcesCargo(m);
            if (lc == null || lc.getStacksCopy().isEmpty()) continue;
            JSONObject o = new JSONObject();
            o.put("market", m.getName() + " (colony stockpiles: local resources usable for construction and defense)");
            o.put("items", Json.stacks(lc, 2000));
            a.put(o);
        }
        return a;
    }
}
