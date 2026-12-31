package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.ModSpecAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.characters.MutableCharacterStatsAPI;
import com.fs.starfarer.api.characters.OfficerDataAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.util.Misc;
import org.apache.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class StateDumper {
    public static final String FILE_NAME = "claude_state.json";
    public static final String MARK_FILE_NAME = "claude_mark.json";
    private static final Logger LOG = Global.getLogger(StateDumper.class);
    private static final float NEARBY_RANGE = 4000f;
    private static boolean errorLogged = false;
    static boolean saving;

    private StateDumper() {
    }

    public static void dumpSafely(String reason) {
        dumpSafely(reason, FILE_NAME);
    }

    public static void dumpSafely(String reason, String fileName) {
        saving = "save".equals(reason);
        try {
            SectorAPI sector = Global.getSector();
            if (sector == null || sector.getPlayerFleet() == null) return;
            boolean important = !fileName.equals(FILE_NAME);
            if (!important && !Store.due(fileName, 3f)) return;
            JSONObject root = build(sector, reason);
            root.put("writeBudgetUsed%", Store.usedPercent());
            if (!Store.writeSplit(fileName, root, important) && important) LOG.warn("Dump not written: " + fileName);
            errorLogged = false;
        } catch (Throwable t) {
            if (!errorLogged) {
                LOG.error("State dump failed", t);
                errorLogged = true;
            }
        } finally {
            saving = false;
        }
    }

    private static JSONObject build(final SectorAPI sector, String reason) throws Exception {
        UiText.newPass();
        JSONObject root = new JSONObject();
        root.put("dumpedAtMillis", System.currentTimeMillis());
        root.put("reason", reason);
        root.put("gameDate", sector.getClock().getDateString());
        root.put("paused", sector.isPaused());
        Json.put(root, "screen", new Json.Section() { public Object get() throws Exception { return screen(sector); } });
        Json.put(root, "player", new Json.Section() { public Object get() throws Exception { return player(sector); } });
        Json.put(root, "location", new Json.Section() { public Object get() throws Exception { return location(sector); } });
        Json.put(root, "fleet", new Json.Section() { public Object get() throws Exception { return fleet(sector.getPlayerFleet()); } });
        Json.put(root, "cargo", new Json.Section() { public Object get() throws Exception { return Json.stacks(sector.getPlayerFleet().getCargo(), 300); } });
        Json.put(root, "currentMarket", new Json.Section() { public Object get() throws Exception { return MarketSection.market(sector); } });
        Json.put(root, "dialog", new Json.Section() { public Object get() throws Exception { return DialogSection.dialog(sector); } });
        Json.put(root, "bountyTargetsInSight", new Json.Section() { public Object get() throws Exception { return MoreSections.bountyTargets(sector, false); } });
        Json.put(root, "logistics", new Json.Section() { public Object get() throws Exception { return ExtraSections.logistics(sector); } });
        Json.put(root, "route", new Json.Section() { public Object get() throws Exception { return ExtraSections.route(sector); } });
        Json.put(root, "plannedRoute", new Json.Section() { public Object get() throws Exception { return Route.dump(sector); } });
        Json.put(root, "smuggling", new Json.Section() { public Object get() throws Exception { return ExtraSections.smuggling(sector); } });
        Json.put(root, "missionOffers", new Json.Section() { public Object get() throws Exception { return BarSection.missions(sector); } });
        Json.put(root, "loot", new Json.Section() { public Object get() throws Exception { return LootTracker.current(); } });
        Json.put(root, "postBattle", new Json.Section() { public Object get() throws Exception { return RecoverySection.postBattle(sector); } });
        Json.put(root, "crises", new Json.Section() { public Object get() throws Exception { return CrisisSection.events(); } });
        Json.put(root, "dmodRestoration", new Json.Section() { public Object get() throws Exception { return MoreSections.restoration(sector); } });
        Json.put(root, "raidCheck", new Json.Section() { public Object get() throws Exception { return MoreSections.raid(sector); } });
        if (ModSections.enabled("aotd_theory_of_toolbox")) Json.put(root, "systemStructures", new Json.Section() { public Object get() throws Exception { return TotStructures.systems(); } });
        Json.put(root, "buildInSystem", new Json.Section() { public Object get() throws Exception { return BuildOptions.inSystem(Global.getSector().getPlayerFleet()); } });
        if (ModSections.enabled("Terraforming & Station Construction")) Json.put(root, "stationConstruction", new Json.Section() { public Object get() throws Exception { return BuildOptions.constructionAbilities(Global.getSector().getPlayerFleet()); } });
        Json.put(root, "admins", new Json.Section() { public Object get() throws Exception { return ColonyPlanner.admins(MarketSection.currentMarket(sector)); } });
        Json.put(root, "storyPointUses", new Json.Section() { public Object get() throws Exception { return PlayerExtras.storyPoints(sector); } });
        Json.put(root, "colonyRules", new Json.Section() { public Object get() throws Exception { return SystemsSection.colonyRules(sector); } });
        Json.put(root, "colonies", new Json.Section() { public Object get() throws Exception { return colonies(); } });
        Json.put(root, "colonyPlans", new Json.Section() { public Object get() throws Exception { JSONObject p = ColonyDetail.plans(); return p.length() == 0 ? null : p; } });
        Json.put(root, "factions", new Json.Section() { public Object get() throws Exception { return factions(sector); } });
        Json.put(root, "nexerelin", new Json.Section() { public Object get() throws Exception { return ModSections.nexerelin(); } });
        if (ModSections.enabled("nexerelin")) Json.put(root, "groundBattle", new Json.Section() { public Object get() throws Exception { JSONArray g = GroundBattleSection.battles(sector); return g.length() == 0 ? null : g; } });
        Json.put(root, "intel", new Json.Section() { public Object get() throws Exception { return IntelSection.intel(sector); } });
        Json.put(root, "mods", new Json.Section() { public Object get() throws Exception { return mods(); } });
        return root;
    }

    static final String[] SIC_PLAYER_SKILLS = {"helmsmanship", "combat_endurance", "impact_mitigation", "damage_control",
            "field_modulation", "target_analysis", "systems_expertise", "point_defense", "energy_weapon_mastery",
            "ballistic_mastery", "gunnery_implants", "ordnance_expert", "polarized_armor", "missile_specialization"};

    static JSONArray sicSkillTree(com.fs.starfarer.api.characters.MutableCharacterStatsAPI s) throws Exception {
        int points = s.getPoints();
        int taken = 0;
        JSONArray list = new JSONArray();
        for (String id : SIC_PLAYER_SKILLS) {
            com.fs.starfarer.api.characters.SkillSpecAPI sp = Global.getSettings().getSkillSpec(id);
            if (sp == null) continue;
            int cost = "systems_expertise".equals(id) || "missile_specialization".equals(id) ? 2 : 1;
            float lvl = s.getSkillLevel(id);
            String state;
            if (lvl >= 2) state = "taken, elite";
            else if (lvl > 0) state = "taken";
            else state = points >= cost ? "can take now" : "needs " + cost + " skill point" + (cost > 1 ? "s" : "") + ", has " + points;
            if (lvl > 0) taken++;
            list.put(sp.getName() + " (cost " + cost + "): " + state);
        }
        JSONObject a = new JSONObject();
        a.put("aptitude", "Combat");
        a.put("skillsTaken", taken);
        a.put("skills", list);
        a.put("rules", "Second-in-Command: this is the player's whole skill tree. No tiers and no prerequisites: any skill in any order."
                + " Each costs 1 skill point, Systems Expertise and Missile Specialization cost 2. 1 skill point every 2nd level."
                + " Elite costs a story point and is refunded when removed; all combat skills can be refunded for 1 story point (R over the Combat icon)."
                + " The vanilla Leadership, Technology and Industry skills do not exist for the player: their effects come only from executive officers' aptitudes.");
        a.put("levelPerks", "Player level perks (automatic): 6 = +10% XO experience, 8 = +20% XO experience, 10 = +2 officers,"
                + " 12 = +1 officer max level, 14 = +1 officer max elite skills, 15 = +1 Nexerelin operative.");
        JSONArray out = new JSONArray();
        out.put(a);
        return out;
    }

    static JSONArray skillTree(com.fs.starfarer.api.characters.MutableCharacterStatsAPI s) throws Exception {
        if (ModSections.enabled("second_in_command")) return sicSkillTree(s);
        java.util.Map<String, java.util.List<com.fs.starfarer.api.characters.SkillSpecAPI>> byApt = new java.util.LinkedHashMap<String, java.util.List<com.fs.starfarer.api.characters.SkillSpecAPI>>();
        for (String id : Global.getSettings().getSortedSkillIds()) {
            com.fs.starfarer.api.characters.SkillSpecAPI sp = Global.getSettings().getSkillSpec(id);
            if (sp == null || sp.isAptitudeEffect() || sp.getTier() <= 0 || sp.getGoverningAptitudeId() == null) continue;
            if (sp.hasTag("npc_only") || id.startsWith("sc_") || sp.getName() == null) continue;
            if (!byApt.containsKey(sp.getGoverningAptitudeId())) byApt.put(sp.getGoverningAptitudeId(), new java.util.ArrayList<com.fs.starfarer.api.characters.SkillSpecAPI>());
            byApt.get(sp.getGoverningAptitudeId()).add(sp);
        }
        JSONArray out = new JSONArray();
        for (java.util.Map.Entry<String, java.util.List<com.fs.starfarer.api.characters.SkillSpecAPI>> e : byApt.entrySet()) {
            int spent = 0;
            java.util.Map<Integer, Integer> takenAtTier = new java.util.HashMap<Integer, Integer>();
            for (com.fs.starfarer.api.characters.SkillSpecAPI sp : e.getValue()) {
                if (s.getSkillLevel(sp.getId()) > 0) {
                    spent++;
                    Integer t = takenAtTier.get(sp.getTier());
                    takenAtTier.put(sp.getTier(), t == null ? 1 : t + 1);
                }
            }
            JSONObject a = new JSONObject();
            a.put("aptitude", e.getValue().get(0).getGoverningAptitudeName());
            a.put("skillsTaken", spent);
            JSONArray list = new JSONArray();
            for (com.fs.starfarer.api.characters.SkillSpecAPI sp : e.getValue()) {
                float lvl = s.getSkillLevel(sp.getId());
                String state;
                if (lvl >= 2) state = "taken, elite";
                else if (lvl > 0) state = "taken";
                else {
                    Integer t = takenAtTier.get(sp.getTier());
                    int need = sp.getReqPoints() + sp.getReqPointsPer() * (t == null ? 0 : t);
                    state = spent >= need ? "can take now" : "locked: needs " + need + " skills in this aptitude, has " + spent;
                }
                list.put("tier " + sp.getTier() + " " + sp.getName() + ": " + state);
            }
            a.put("skills", list);
            out.put(a);
        }
        return out;
    }

    static JSONObject screen(SectorAPI sector) throws Exception {
        JSONObject o = new JSONObject();
        com.fs.starfarer.api.campaign.CampaignUIAPI ui = sector.getCampaignUI();
        com.fs.starfarer.api.campaign.CoreUITabId tab = ui.getCurrentCoreTab();
        o.put("coreTab", tab == null ? JSONObject.NULL : tab.name());
        com.fs.starfarer.api.campaign.InteractionDialogAPI d = ui.getCurrentInteractionDialog();
        boolean chat = d != null && d.getPlugin() instanceof ChatHostDialog;
        o.put("inDialog", d != null && !chat);
        if (d != null && !chat && d.getInteractionTarget() != null) {
            o.put("dialogTarget", d.getInteractionTarget().getName());
            com.fs.starfarer.api.campaign.econ.MarketAPI m = d.getInteractionTarget().getMarket();
            o.put("atMarket", m != null && !m.isPlanetConditionMarketOnly());
        }
        o.put("lootOpen", LootTracker.current() != null);
        if (tab == com.fs.starfarer.api.campaign.CoreUITabId.REFIT) {
            JSONObject r = CoreHook.refit();
            if (r != null) o.put("refitShip", r);
        }
        return o;
    }

    private static JSONObject player(SectorAPI sector) throws Exception {
        PersonAPI p = sector.getPlayerPerson();
        MutableCharacterStatsAPI s = p.getStats();
        JSONObject o = new JSONObject();
        o.put("name", p.getNameString());
        o.put("level", s.getLevel());
        o.put("xp", s.getXP());
        o.put("skillPoints", s.getPoints());
        o.put("storyPoints", s.getStoryPoints());
        o.put("skills", Json.skills(s));
        try {
            o.put("skillTree", skillTree(s));
        } catch (Throwable t) {
            o.put("skillTree", "failed: " + t);
        }
        String commission = Misc.getCommissionFactionId();
        o.put("commission", commission == null ? JSONObject.NULL : Json.factionName(commission));
        CargoAPI cargo = sector.getPlayerFleet().getCargo();
        o.put("credits", Math.round(cargo.getCredits().get()));
        try {
            long next = Global.getSettings().getLevelupPlugin().getXPForLevel(s.getLevel() + 1);
            o.put("xpToNextLevel", Math.max(0, next - s.getXP()));
            o.put("maxLevel", Global.getSettings().getLevelupPlugin().getMaxLevel());
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        o.put("bonusXp", s.getBonusXp());
        o.put("officerLimit", s.getOfficerNumber().getModifiedInt());
        o.put("adminLimit", s.getAdminNumber().getModifiedInt());
        return o;
    }

    private static JSONObject location(SectorAPI sector) throws Exception {
        CampaignFleetAPI pf = sector.getPlayerFleet();
        LocationAPI loc = pf.getContainingLocation();
        JSONObject o = new JSONObject();
        o.put("where", loc.getNameWithLowercaseType());
        o.put("inHyperspace", pf.isInHyperspace());
        StarSystemAPI nearest = Misc.getNearestStarSystem(pf);
        if (nearest != null) {
            o.put("nearestSystem", nearest.getNameWithLowercaseType());
            o.put("nearestSystemDistanceLY", Json.round1(Misc.getDistanceLY(pf.getLocationInHyperspace(), nearest.getLocation())));
        }
        InteractionDialogAPI dialog = sector.getCampaignUI().getCurrentInteractionDialog();
        if (dialog != null && dialog.getInteractionTarget() != null) {
            o.put("interactingWith", dialog.getInteractionTarget().getName());
        }
        JSONArray markets = new JSONArray();
        JSONArray fleets = new JSONArray();
        for (SectorEntityToken e : loc.getAllEntities()) {
            MarketAPI m = e.getMarket();
            if (m == null || m.isPlanetConditionMarketOnly() || m.getPrimaryEntity() != e) continue;
            JSONObject mo = new JSONObject();
            mo.put("name", e.getName());
            mo.put("faction", m.getFaction().getDisplayName());
            mo.put("size", m.getSize());
            mo.put("hostile", m.getFaction().isHostileTo(sector.getPlayerFaction()));
            mo.put("distance", Math.round(Misc.getDistance(pf, e)));
            markets.put(mo);
        }
        for (CampaignFleetAPI f : loc.getFleets()) {
            if (f == pf || !f.isVisibleToPlayerFleet()) continue;
            float d = Misc.getDistance(pf, f);
            if (d > NEARBY_RANGE) continue;
            JSONObject fo = ShipSection.fleetSummary(f, false);
            fo.put("hostile", f.isHostileTo(pf));
            fo.put("distance", Math.round(d));
            JSONArray ms = PersonLinks.missionsFor(f.getCommander() != null && !f.getCommander().isDefault() ? f.getCommander() : null, f);
            if (ms.length() > 0) fo.put("missions", ms);
            fleets.put(fo);
        }
        o.put("marketsHere", markets);
        o.put("visibleFleetsNearby", fleets);
        Json.put(o, "salvageNearby", new Json.Section() { public Object get() throws Exception { return RecoverySection.salvageNearby(Global.getSector()); } });
        Json.put(o, "system", new Json.Section() { public Object get() throws Exception { return SystemSection.system(Global.getSector()); } });
        if (dialog != null && dialog.getInteractionTarget() instanceof CampaignFleetAPI) {
            final CampaignFleetAPI target = (CampaignFleetAPI) dialog.getInteractionTarget();
            Json.put(o, "dialogFleet", new Json.Section() { public Object get() throws Exception { return ShipSection.fleetSummary(target, false); } });
        }
        o.put("transponderOn", pf.isTransponderOn());
        o.put("sensorStrength", Math.round(pf.getSensorStrength()));
        o.put("sensorProfile", Math.round(pf.getSensorProfile()));
        JSONArray active = new JSONArray();
        JSONArray abilities = new JSONArray();
        for (com.fs.starfarer.api.characters.AbilityPlugin ab : pf.getAbilities().values()) {
            if (ab.isActiveOrInProgress()) active.put(ab.getSpec().getName());
            try {
                JSONObject ao = new JSONObject();
                ao.put("name", ab.getSpec().getName());
                if (ab.isActiveOrInProgress()) ao.put("active", true);
                if (ab.isOnCooldown()) ao.put("cooldownDaysLeft", Json.round1(ab.getCooldownLeft()));
                if (!ab.isUsable() && !ab.isActiveOrInProgress()) ao.put("usable", false);
                abilities.put(ao);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        o.put("activeAbilities", active);
        o.put("abilities", abilities);
        try {
            o.put("playerFleetStrength", Math.round(pf.getEffectiveStrength()));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        if (ModSections.enabled("IndEvo")) Json.put(o, "indevoDefenses", new Json.Section() { public Object get() throws Exception { return IndEvoSection.defenses(Global.getSector().getPlayerFleet()); } });
        Json.put(o, "terrainHere", new Json.Section() { public Object get() throws Exception { return MoreSections.terrainAt(Global.getSector().getPlayerFleet()); } });
        return o;
    }

    private static JSONObject fleet(CampaignFleetAPI pf) throws Exception {
        CargoAPI c = pf.getCargo();
        JSONObject o = new JSONObject();
        o.put("fleetPoints", pf.getFleetPoints());
        Json.put(o, "combatForce", new Json.Section() { public Object get() throws Exception { return ShipSection.combatForce(Global.getSector().getPlayerFleet()); } });
        o.put("burn", Json.round1(pf.getFleetData().getMinBurnLevel()));
        o.put("supplies", Math.round(c.getSupplies()));
        o.put("suppliesPerDay", Json.round1(pf.getLogistics().getTotalSuppliesPerDay()));
        o.put("fuel", Math.round(c.getFuel()));
        o.put("maxFuel", Math.round(c.getMaxFuel()));
        o.put("fuelPerLY", Json.round1(pf.getLogistics().getFuelCostPerLightYear()));
        o.put("crew", c.getCrew());
        o.put("marines", c.getMarines());
        o.put("maxPersonnel", Math.round(c.getMaxPersonnel()));
        o.put("cargoUsed", Math.round(c.getSpaceUsed()));
        o.put("cargoMax", Math.round(c.getMaxCapacity()));
        o.put("ships", ShipSection.ships(pf));
        JSONArray officers = new JSONArray();
        for (OfficerDataAPI od : pf.getFleetData().getOfficersCopy()) {
            PersonAPI p = od.getPerson();
            JSONObject oo = new JSONObject();
            oo.put("name", p.getNameString());
            oo.put("level", p.getStats().getLevel());
            oo.put("personality", p.getPersonalityAPI().getDisplayName());
            oo.put("skills", Json.skills(p.getStats()));
            try {
                int lvl = p.getStats().getLevel();
                long xp = p.getStats().getXP();
                oo.put("xp", xp);
                int maxLvl = Math.round(Global.getSettings().getFloat("officerMaxLevel"));
                if (lvl < maxLvl) oo.put("xpForNextLevel", Global.getSettings().getLevelupPlugin().getXPForLevel(lvl + 1));
                else oo.put("maxLevel", true);
                if (od.canLevelUp(false)) {
                    oo.put("readyToLevelUp", true);
                    try {
                        java.util.List<String> picks = od.getSkillPicks();
                        if (picks != null && !picks.isEmpty()) {
                            JSONArray pa = new JSONArray();
                            for (String id : picks) {
                                com.fs.starfarer.api.characters.SkillSpecAPI sp = Global.getSettings().getSkillSpec(id);
                                pa.put(sp == null ? id : sp.getName());
                            }
                            oo.put("levelUpChoices", pa);
                        }
                    } catch (Throwable ignored) { Diag.swallow(ignored);
                    }
                }
                if (p.getStats().getSkillsCopy().stream().anyMatch(sk -> sk.getLevel() > 1f)) oo.put("hasEliteSkills", true);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            if (Misc.isMercenary(p)) {
                float dur = Global.getSettings().getFloat("officerMercContractDur");
                oo.put("mercenary", true);
                oo.put("contractDaysLeft", Math.round(dur - Misc.getMercDaysSinceHired(p)));
            }
            officers.put(oo);
        }
        o.put("officers", officers);
        Json.put(o, "secondInCommand", new Json.Section() { public Object get() throws Exception { return ModSections.secondInCommand(); } });
        return o;
    }

    private static JSONArray colonies() throws Exception {
        JSONArray a = new JSONArray();
        for (MarketAPI m : Misc.getPlayerMarkets(true)) {
            JSONObject o = new JSONObject();
            o.put("name", m.getName());
            o.put("system", m.getStarSystem() == null ? "hyperspace" : m.getStarSystem().getName());
            o.put("size", m.getSize());
            o.put("stability", Json.round1(m.getStabilityValue()));
            o.put("hazard%", Math.round(m.getHazardValue() * 100f));
            o.put("netIncome", Math.round(m.getNetIncome()));
            o.put("freePort", m.isFreePort());
            o.put("accessibility%", Math.round(m.getAccessibilityMod().computeEffective(0f) * 100f));
            o.put("grossIncome", Math.round(m.getGrossIncome()));
            o.put("upkeep", Math.round(m.getIndustryUpkeep()));
            o.put("ageDays", Math.round(m.getDaysInExistence()));
            if (m.getAdmin() != null && !m.getAdmin().isDefault()) o.put("admin", m.getAdmin().getNameString());
            try {
                float min = com.fs.starfarer.api.impl.campaign.population.CoreImmigrationPluginImpl.getWeightForMarketSizeStatic(m.getSize());
                float max = com.fs.starfarer.api.impl.campaign.population.CoreImmigrationPluginImpl.getWeightForMarketSizeStatic(m.getSize() + 1);
                float pop = m.getPopulation().getWeightValue();
                float inc = m.getIncoming().getWeightValue();
                o.put("growthToNextSize%", Math.round(100f * (pop - min) / Math.max(1f, max - min)));
                o.put("growthPerMonth", Json.round1(inc));
                boolean capped = ColonyDetail.addSizeLimit(m, o, pop >= max);
                if (inc > 0 && !capped) o.put("monthsToNextSizeApprox", Json.round1((max - pop) / inc));
                o.put("immigrationIncentives", m.isImmigrationIncentivesOn());
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            o.put("hazardNote", "hazard raises upkeep and slows growth");
            JSONArray inds = new JSONArray();
            for (Industry ind : m.getIndustries()) {
                if (ind.getCurrentName() != null && ind.getCurrentName().startsWith("Thanks Alex")) continue;
                JSONObject io = new JSONObject();
                io.put("name", ind.getCurrentName());
                io.put("income", ind.getIncome().getModifiedInt());
                io.put("upkeep", ind.getUpkeep().getModifiedInt());
                if (ind.isBuilding()) io.put("building", ind.getBuildOrUpgradeProgressText());
                if (ind.isUpgrading()) io.put("upgrading", ind.getBuildOrUpgradeProgressText());
                JSONArray sup = new JSONArray();
                for (com.fs.starfarer.api.campaign.econ.MutableCommodityQuantity q : ind.getAllSupply()) {
                    if (q.getQuantity().getModifiedInt() > 0) sup.put(Global.getSettings().getCommoditySpec(q.getCommodityId()).getName() + " " + q.getQuantity().getModifiedInt());
                }
                if (sup.length() > 0) io.put("produces", sup);
                JSONArray dem = new JSONArray();
                for (com.fs.starfarer.api.campaign.econ.MutableCommodityQuantity q : ind.getAllDemand()) {
                    int qty = q.getQuantity().getModifiedInt();
                    if (qty <= 0) continue;
                    dem.put(Global.getSettings().getCommoditySpec(q.getCommodityId()).getName() + " " + qty + " (market has " + m.getCommodityData(q.getCommodityId()).getAvailable() + ")");
                }
                if (dem.length() > 0) io.put("demands", dem);
                if (ind.isDisrupted()) io.put("disrupted", true);
                if (!ind.isFunctional()) io.put("functional", false);
                if (ind.getAICoreId() != null) io.put("aiCore", ind.getAICoreId());
                if (ind.getSpecialItem() != null) io.put("item", ind.getSpecialItem().getId());
                JSONArray def = new JSONArray();
                for (com.fs.starfarer.api.util.Pair<String, Integer> p : ind.getAllDeficit()) {
                    if (p.two != null && p.two > 0) def.put(Global.getSettings().getCommoditySpec(p.one).getName() + " -" + p.two);
                }
                if (def.length() > 0) io.put("shortages", def);
                inds.put(io);
            }
            o.put("industries", inds);
            JSONArray bal = new JSONArray();
            for (com.fs.starfarer.api.campaign.econ.CommodityOnMarketAPI cd : m.getAllCommodities()) {
                if (cd.getMaxDemand() <= 0) continue;
                JSONObject bo = new JSONObject();
                bo.put("commodity", cd.getCommodity().getName());
                bo.put("demand", cd.getMaxDemand());
                bo.put("available", cd.getAvailable());
                if (cd.getDeficitQuantity() > 0) bo.put("sellableAtPremium", cd.getDeficitQuantity());
                com.fs.starfarer.api.campaign.econ.SubmarketAPI lrs = m.getSubmarket(com.fs.starfarer.api.impl.campaign.ids.Submarkets.LOCAL_RESOURCES);
                float lrq = lrs == null || lrs.getCargo() == null ? 0f : lrs.getCargo().getCommodityQuantity(cd.getId());
                if (lrq >= 1f) bo.put("localResources", Math.round(lrq));
                com.fs.starfarer.api.combat.MutableStat.StatMod lrm = cd.getAvailableStat().getFlatMods().get(com.fs.starfarer.api.impl.campaign.ids.Submarkets.LOCAL_RESOURCES);
                if (lrm != null && lrm.getValue() > 0f) bo.put("coveredFromStockpile", Math.round(lrm.getValue()));
                bal.put(bo);
            }
            o.put("commodityBalance", bal);
            o.put("commodityBalanceNote", "demand/available are economy units; coveredFromStockpile = part of available filled from Local Resources and billed as 'Stockpiles used to counter shortages' (see ledger)");
            JSONArray conds = new JSONArray();
            for (MarketConditionAPI c : m.getConditions()) conds.put(c.getName());
            o.put("conditions", conds);
            try {
                ColonyDetail.add(m, o);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            if (ModSections.enabled("aotd_vok")) {
                try {
                    String plan = data.kaysaar.aotd.vok.campaign.econ.colonydevelopment.models.ColonyDevelopmentManager.getColonyDevPlanIfPresent(m);
                    if (plan != null) o.put("aotdDevelopmentPlan", plan);
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
            }
            a.put(o);
        }
        return a;
    }

    private static JSONArray factions(SectorAPI sector) throws Exception {
        Map<String, int[]> holdings = new HashMap<String, int[]>();
        for (MarketAPI m : sector.getEconomy().getMarketsCopy()) {
            if (m.isHidden()) continue;
            int[] h = holdings.get(m.getFactionId());
            if (h == null) {
                h = new int[2];
                holdings.put(m.getFactionId(), h);
            }
            h[0]++;
            h[1] += m.getSize();
        }
        List<FactionAPI> shown = new ArrayList<FactionAPI>();
        for (FactionAPI f : sector.getAllFactions()) {
            if (f.isShowInIntelTab() && !f.isPlayerFaction()) shown.add(f);
        }
        JSONArray a = new JSONArray();
        for (FactionAPI f : shown) {
            JSONObject o = new JSONObject();
            o.put("name", f.getDisplayName());
            o.put("id", f.getId());
            o.put("relToPlayer", Math.round(f.getRelToPlayer().getRel() * 100f));
            o.put("relLevel", f.getRelToPlayer().getLevel().getDisplayName());
            try {
                org.json.JSONObject pe = f.getCustom().optJSONObject("punitiveExpeditionData");
                if (pe != null) {
                    o.put("territorial", pe.optBoolean("territorial"));
                    if (pe.optBoolean("canBombard")) o.put("canBombard", true);
                    if (pe.optBoolean("vsCompetitors")) o.put("punishesCompetitors", true);
                    if (pe.optBoolean("vsFreePort")) o.put("punishesFreePorts", true);
                }
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            int[] h = holdings.get(f.getId());
            o.put("markets", h == null ? 0 : h[0]);
            o.put("totalMarketSize", h == null ? 0 : h[1]);
            JSONArray wars = new JSONArray();
            for (FactionAPI other : shown) {
                if (other != f && f.isHostileTo(other) && holdings.containsKey(other.getId())) wars.put(other.getDisplayName());
            }
            o.put("hostileTo", wars);
            a.put(o);
        }
        return a;
    }

    private static JSONArray mods() throws Exception {
        JSONArray a = new JSONArray();
        for (ModSpecAPI m : Global.getSettings().getModManager().getEnabledModsCopy()) {
            a.put(m.getName() + " " + m.getVersion());
        }
        return a;
    }
}
