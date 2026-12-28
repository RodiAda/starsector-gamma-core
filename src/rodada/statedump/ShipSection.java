package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.characters.MutableCharacterStatsAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.loading.FighterWingSpecAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Map;
import java.util.TreeMap;

final class ShipSection {
    private static final float READY_CR = 0.5f;

    private ShipSection() {
    }

    static JSONObject ship(final FleetMemberAPI m, boolean withLoadout) throws Exception {
        JSONObject so = new JSONObject();
        so.put("name", m.getShipName());
        so.put("hull", m.getHullSpec().getHullName());
        so.put("size", m.getHullSpec().getHullSize().name());
        so.put("dp", Math.round(m.getDeploymentPointsCost()));
        try {
            so.put("strength", Math.round(com.fs.starfarer.api.util.Misc.getMemberStrength(m) * 10f) / 10f);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        so.put("cr", Math.round(m.getRepairTracker().getCR() * 100f));
        so.put("hull%", Math.round(m.getStatus().getHullFraction() * 100f));
        so.put("baseSellValue", Math.round(m.getBaseSellValue()));
        if (m.isFlagship()) so.put("flagship", true);
        if (m.isMothballed()) so.put("mothballed", true);
        PersonAPI cap = m.getCaptain();
        if (cap != null && cap.isPlayer()) so.put("flagship", true);
        else if (cap != null && !cap.isDefault()) so.put("captain", cap.getNameString() + " (lvl " + cap.getStats().getLevel() + ", " + cap.getPersonalityAPI().getDisplayName() + ")");
        so.put("captainSlot", captainSlot(m));
        if (m.getVariant() != null && m.getVariant().hasHullMod("sotf_sierrasconcord") && !m.getVariant().hasTag("sotf_inert"))
            so.put("sierra", "Sierra is aboard (Sierra's Concord): this is her ship, it counts as having Sierra in the fleet");
        if (withLoadout) {
            so.put("loadout", loadout(m));
            Json.put(so, "stats", new Json.Section() { public Object get() throws Exception { return stats(m); } });
        }
        Json.put(so, "legend", new Json.Section() { public Object get() throws Exception { return ModSections.starshipLegends(m); } });
        return so;
    }

    static String captainSlot(FleetMemberAPI m) {
        try {
            if (com.fs.starfarer.api.util.Misc.isAutomated(m)) return "AI core only (automated ship)";
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        return "human officer only (AI cores cannot captain it)";
    }

    static JSONObject loadout(FleetMemberAPI m) throws Exception {
        ShipVariantAPI v = m.getVariant();
        MutableCharacterStatsAPI stats = Global.getSector().getPlayerStats();
        JSONObject o = new JSONObject();
        o.put("variant", v.getDisplayName());
        o.put("op", v.computeOPCost(stats) + "/" + m.getHullSpec().getOrdnancePoints(stats));
        int baseMax = m.isFrigate() ? 10 : m.isDestroyer() ? 20 : m.isCruiser() ? 30 : 50;
        int maxV = baseMax, maxC = baseMax;
        try {
            com.fs.starfarer.api.characters.MutableCharacterStatsAPI ps = Global.getSector().getPlayerStats();
            maxV = Math.round(ps.getMaxVentsBonus().computeEffective(baseMax));
            maxC = Math.round(ps.getMaxCapacitorsBonus().computeEffective(baseMax));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        o.put("vents", v.getNumFluxVents() + "/" + maxV);
        o.put("capacitors", v.getNumFluxCapacitors() + "/" + maxC);
        Map<String, Integer> weapons = new TreeMap<String, Integer>();
        for (String slot : v.getFittedWeaponSlots()) {
            String id = v.getWeaponId(slot);
            if (id == null) continue;
            WeaponSpecAPI spec = Global.getSettings().getWeaponSpec(id);
            if (spec == null || v.getHullSpec().isBuiltIn(slot)) continue;
            String key = spec.getWeaponName() + " [" + spec.getSize().name().charAt(0) + " " + spec.getType().name().toLowerCase() + "]";
            Integer c = weapons.get(key);
            weapons.put(key, c == null ? 1 : c + 1);
        }
        JSONArray w = new JSONArray();
        for (Map.Entry<String, Integer> e : weapons.entrySet()) w.put(e.getValue() > 1 ? e.getValue() + "x " + e.getKey() : e.getKey());
        o.put("weapons", w);
        JSONArray wings = new JSONArray();
        for (String id : v.getFittedWings()) {
            FighterWingSpecAPI spec = Global.getSettings().getFighterWingSpec(id);
            wings.put(spec == null ? id : spec.getWingName());
        }
        if (wings.length() > 0) o.put("wings", wings);
        JSONArray slots = new JSONArray();
        for (com.fs.starfarer.api.loading.WeaponSlotAPI slot : v.getHullSpec().getAllWeaponSlotsCopy()) {
            if (!slot.isWeaponSlot() || slot.isBuiltIn() || slot.isDecorative() || slot.isSystemSlot() || slot.isStationModule()) continue;
            String id = v.getWeaponId(slot.getId());
            WeaponSpecAPI spec = id == null ? null : Global.getSettings().getWeaponSpec(id);
            slots.put(slot.getId() + " " + slot.getSlotSize().name() + " " + slot.getWeaponType().name() + " " + (slot.isHardpoint() ? "hardpoint" : "turret") + ": " + (spec == null ? "EMPTY" : spec.getWeaponName() + " [" + spec.getWeaponId() + "] (" + Math.round(spec.getOrdnancePointCost(null)) + " OP)"));
        }
        if (slots.length() > 0) o.put("slots", slots);
        JSONArray mods = new JSONArray();
        JSONArray smods = new JSONArray();
        JSONArray dmods = new JSONArray();
        JSONArray builtIn = new JSONArray();
        for (String id : v.getHullMods()) {
            com.fs.starfarer.api.loading.HullModSpecAPI hs = Global.getSettings().getHullModSpec(id);
            String name = Json.hullModName(id);
            if (Json.isDMod(id)) {
                dmods.put(name);
                continue;
            }
            if (hs != null && (hs.isHidden() || hs.isHiddenEverywhere())) continue;
            if (v.getSMods().contains(id)) smods.put(name);
            else if (m.getHullSpec().getBuiltInMods().contains(id)) builtIn.put(name);
            else mods.put(name);
        }
        o.put("hullmods", mods);
        try {
            JSONArray logi = new JSONArray();
            for (String id : v.getHullMods()) {
                com.fs.starfarer.api.loading.HullModSpecAPI hs = Global.getSettings().getHullModSpec(id);
                if (hs == null || !hs.getUITags().contains("Logistics")) continue;
                if (v.getSMods().contains(id) || m.getHullSpec().getBuiltInMods().contains(id)) continue;
                logi.put(hs.getDisplayName());
            }
            o.put("logisticsHullmods", logi.length() + "/" + Global.getSettings().getInt("maxLogisticsHullmods") + (logi.length() > 0 ? " " + logi.join(", ").replace("\"", "") : ""));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        if (smods.length() > 0) o.put("smods", smods);
        if (dmods.length() > 0) o.put("dmods", dmods);
        if (builtIn.length() > 0) o.put("builtIn", builtIn);
        return o;
    }

    static void addStoredDetail(final FleetMemberAPI m, JSONObject o) throws Exception {
        try {
            o.put("cr", Math.round(m.getRepairTracker().getCR() * 100f));
            o.put("hull%", Math.round(m.getStatus().getHullFraction() * 100f));
            o.put("burn", Math.round(m.getStats().getMaxBurnLevel().getModifiedValue()));
            o.put("fuelPerLY", Math.round(m.getHullSpec().getFuelPerLY()));
            o.put("suppliesPerMonth", Math.round(m.getHullSpec().getSuppliesPerMonth()));
            o.put("crewMax", Math.round(m.getHullSpec().getMaxCrew()));
            if (m.getHullSpec().getFighterBays() > 0) o.put("fighterBays", m.getHullSpec().getFighterBays());
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        Json.put(o, "loadout", new Json.Section() { public Object get() throws Exception { return storedLoadout(m); } });
    }

    private static JSONObject storedLoadout(FleetMemberAPI m) throws Exception {
        JSONObject o = loadout(m);
        JSONArray slots = o.optJSONArray("slots");
        o.remove("slots");
        Map<String, Integer> empty = new TreeMap<String, Integer>();
        for (int i = 0; slots != null && i < slots.length(); i++) {
            String[] p = slots.getString(i).split(": ", 2);
            if (p.length < 2 || !"EMPTY".equals(p[1])) continue;
            String kind = p[0].replaceFirst(".* (SMALL|MEDIUM|LARGE) (\\S+) \\S+$", "$1 $2");
            Integer c = empty.get(kind);
            empty.put(kind, c == null ? 1 : c + 1);
        }
        JSONArray e = new JSONArray();
        for (Map.Entry<String, Integer> x : empty.entrySet()) e.put(x.getValue() + "x " + x.getKey());
        if (e.length() > 0) o.put("emptySlots", e);
        return o;
    }

    static JSONObject stats(FleetMemberAPI m) throws Exception {
        com.fs.starfarer.api.combat.ShipHullSpecAPI h = m.getHullSpec();
        com.fs.starfarer.api.combat.MutableShipStatsAPI st = m.getStats();
        JSONObject o = new JSONObject();
        o.put("maxSpeed", Math.round(st.getMaxSpeed().getModifiedValue()));
        o.put("fluxCapacity", Math.round(st.getFluxCapacity().getModifiedValue()));
        o.put("fluxDissipation", Math.round(st.getFluxDissipation().getModifiedValue()));
        o.put("hullPoints", Math.round(h.getHitpoints()));
        o.put("armor", Math.round(h.getArmorRating()));
        o.put("shield", String.valueOf(h.getShieldType()));
        if (h.getShieldSpec() != null && h.getShieldType() != com.fs.starfarer.api.combat.ShieldAPI.ShieldType.NONE && h.getShieldType() != com.fs.starfarer.api.combat.ShieldAPI.ShieldType.PHASE) {
            o.put("shieldArc", Math.round(h.getShieldSpec().getArc()));
            o.put("shieldEfficiency", Json.round1(h.getShieldSpec().getFluxPerDamageAbsorbed()));
        }
        String sys = h.getShipSystemId();
        if (sys != null && Global.getSettings().getShipSystemSpec(sys) != null) o.put("system", Global.getSettings().getShipSystemSpec(sys).getName());
        o.put("maxCR%", Math.round(st.getMaxCombatReadiness().getModifiedValue() * 100f));
        o.put("suppliesPerMonth", Json.round1(st.getSuppliesPerMonth().getModifiedValue()));
        o.put("fuelPerLY", Json.round1(m.getFuelUse()));
        float minCrew = m.getMinCrew(), maxCrew = m.getMaxCrew(), cargo = m.getCargoCapacity(), fuel = m.getFuelCapacity();
        if (maxCrew <= 0 && h.getMaxCrew() > 0) {
            minCrew = st.getMinCrewMod().computeEffective(h.getMinCrew());
            maxCrew = st.getMaxCrewMod().computeEffective(h.getMaxCrew());
        }
        if (cargo <= 0 && h.getCargo() > 0) cargo = st.getCargoMod().computeEffective(h.getCargo());
        if (fuel <= 0 && h.getFuel() > 0) fuel = st.getFuelMod().computeEffective(h.getFuel());
        o.put("crew", Math.round(minCrew) + "-" + Math.round(maxCrew));
        if (cargo > 0) o.put("cargo", Math.round(cargo));
        if (fuel > 0) o.put("fuelCap", Math.round(fuel));
        if (h.getFighterBays() > 0) o.put("fighterBays", h.getFighterBays());
        o.put("baseValue", Math.round(m.getBaseValue()));
        JSONArray builtInW = new JSONArray();
        for (String wid : h.getBuiltInWeapons().values()) {
            WeaponSpecAPI ws = Global.getSettings().getWeaponSpec(wid);
            if (ws != null) builtInW.put(ws.getWeaponName());
        }
        if (builtInW.length() > 0) o.put("builtInWeapons", builtInW);
        return o;
    }

    static JSONObject combatForce(CampaignFleetAPI f) throws Exception {
        int ships = 0, large = 0, notReady = 0, civilian = 0;
        float dp = 0f, phase = 0f, mothballed = 0f;
        int fp = 0;
        for (FleetMemberAPI m : f.getFleetData().getMembersListCopy()) {
            float cost = m.getDeploymentPointsCost();
            if (m.isMothballed()) {
                mothballed += cost;
                continue;
            }
            if (m.isCivilian()) {
                civilian++;
                continue;
            }
            ships++;
            dp += cost;
            fp += m.getFleetPointCost();
            if (m.isPhaseShip()) phase += cost;
            if (m.isCapital() || m.isCruiser() || m.isStation()) large++;
            if (m.getRepairTracker() != null && m.getRepairTracker().getCR() < READY_CR) notReady++;
        }
        JSONObject o = new JSONObject();
        o.put("dp", Math.round(dp));
        o.put("fleetPoints", fp);
        o.put("ships", ships);
        o.put("cruisersAndCapitals", large);
        if (phase > 0f) o.put("phaseShipsDP", Math.round(phase));
        if (notReady > 0) o.put("shipsBelow50CR", notReady);
        if (civilian > 0) o.put("civilianShipsLeftOut", civilian);
        if (mothballed > 0f) o.put("mothballedDPLeftOut", Math.round(mothballed));
        return o;
    }

    static void addForceComparison(CampaignFleetAPI f, JSONObject o) throws Exception {
        JSONObject force = combatForce(f);
        o.put("combatForce", force);
        CampaignFleetAPI pf = Global.getSector().getPlayerFleet();
        if (pf == null || pf == f) return;
        int own = combatForce(pf).getInt("dp");
        if (own > 0) o.put("combatDPVsPlayer", Json.round1(force.getInt("dp") / (float) own));
    }

    static JSONObject fleetSummary(CampaignFleetAPI f, boolean full) throws Exception {
        JSONObject o = new JSONObject();
        o.put("name", f.getFullName());
        o.put("faction", f.getFaction().getDisplayName());
        o.put("fleetPoints", f.getFleetPoints());
        try {
            float st = f.getEffectiveStrength();
            o.put("effectiveStrength", Math.round(st));
            com.fs.starfarer.api.campaign.CampaignFleetAPI pf = com.fs.starfarer.api.Global.getSector().getPlayerFleet();
            if (pf != null && pf != f && pf.getEffectiveStrength() > 0) o.put("strengthVsPlayer", Json.round1(st / pf.getEffectiveStrength()));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        try {
            addForceComparison(f, o);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        if (f.getCommander() != null && !f.getCommander().isDefault()) o.put("commander", f.getCommander().getNameString() + " (lvl " + f.getCommander().getStats().getLevel() + ")");
        if (f.getCurrentAssignment() != null && f.getCurrentAssignment().getActionText() != null) o.put("doing", f.getCurrentAssignment().getActionText());
        Map<String, Integer> counts = new TreeMap<String, Integer>();
        JSONArray ships = new JSONArray();
        int officers = 0;
        for (FleetMemberAPI m : f.getFleetData().getMembersListCopy()) {
            String key = m.getHullSpec().getHullName() + " [" + m.getHullSpec().getHullSize().name().toLowerCase() + "]";
            Integer c = counts.get(key);
            counts.put(key, c == null ? 1 : c + 1);
            PersonAPI cap = m.getCaptain();
            if (cap != null && !cap.isDefault()) officers++;
            if (full) ships.put(ship(m, true));
        }
        JSONArray comp = new JSONArray();
        for (Map.Entry<String, Integer> e : counts.entrySet()) comp.put(e.getValue() + "x " + e.getKey());
        o.put("composition", comp);
        o.put("officers", officers);
        if (full) o.put("ships", ships);
        return o;
    }

    static JSONArray ships(CampaignFleetAPI fleet) throws Exception {
        JSONArray a = new JSONArray();
        for (FleetMemberAPI m : fleet.getFleetData().getMembersListCopy()) a.put(ship(m, true));
        return a;
    }
}
