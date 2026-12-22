package rodada.statedump;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.JumpPointAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Map;
import java.util.TreeMap;

final class SystemsSection {
    private static final java.util.Set<String> DEFENSES = new java.util.HashSet<String>(java.util.Arrays.asList(
            "IndEvo_ArtilleryStation", "IndEvo_DestroyedArtilleryStation", "IndEvo_Watchtower", "IndEvo_Lighthouse",
            "IndEvo_Searchlight", "IndEvo_DroneNest"));
    private SystemsSection() {
    }

    static String claim(SectorEntityToken e) {
        try {
            FactionAPI f = Misc.getClaimingFaction(e);
            return f == null ? null : f.getDisplayName();
        } catch (Throwable t) { Diag.swallow(t);
            return null;
        }
    }

    static JSONObject colonyRules(SectorAPI sector) throws Exception {
        JSONObject o = new JSONObject();
        JSONObject cost = new JSONObject();
        try {
            com.fs.starfarer.api.plugins.SurveyPlugin sp = (com.fs.starfarer.api.plugins.SurveyPlugin) com.fs.starfarer.api.Global.getSettings().getNewPluginInstance("surveyPlugin");
            com.fs.starfarer.api.campaign.CargoAPI cargo = sector.getPlayerFleet().getCargo();
            for (Map.Entry<String, Integer> e : sp.getOutpostConsumed().entrySet()) {
                JSONObject c = new JSONObject();
                c.put("need", e.getValue());
                c.put("have", Math.round(cargo.getCommodityQuantity(e.getKey())));
                cost.put(com.fs.starfarer.api.Global.getSettings().getCommoditySpec(e.getKey()).getName(), c);
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        o.put("establishCost", cost);
        o.put("establishNote", "consumed when pressing Establish a colony on a fully surveyed planet; impossible while a hostile fleet nearby tracks you");
        int owned = Misc.getPlayerMarkets(false).size();
        o.put("colonies", owned);
        try {
            com.fs.starfarer.api.characters.MutableCharacterStatsAPI st = sector.getPlayerStats();
            int max = Math.round(st.getOutpostNumber().getModifiedValue());
            o.put("maxWithoutAdmins", max);
            o.put("adminSlots", Math.round(st.getAdminNumber().getModifiedValue()));
            if (owned >= max) o.put("overLimitNote", "more colonies than the limit need administrators, else stability drops");
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        return o;
    }

    private static final class Base {
        final String what;
        final StarSystemAPI sys;

        Base(String what, StarSystemAPI sys) {
            this.what = what;
            this.sys = sys;
        }
    }

    private static java.util.List<Base> knownBases(SectorAPI sector) {
        java.util.List<Base> out = new java.util.ArrayList<Base>();
        try {
            for (com.fs.starfarer.api.campaign.comm.IntelInfoPlugin i : sector.getIntelManager().getIntel(com.fs.starfarer.api.impl.campaign.intel.bases.PirateBaseIntel.class)) {
                com.fs.starfarer.api.impl.campaign.intel.bases.PirateBaseIntel b = (com.fs.starfarer.api.impl.campaign.intel.bases.PirateBaseIntel) i;
                if (b.isHidden() || b.isEnded() || b.getSystem() == null) continue;
                out.add(new Base("pirate base (" + b.getTier() + strength(b.getMarket()) + ")", b.getSystem()));
            }
            for (com.fs.starfarer.api.campaign.comm.IntelInfoPlugin i : sector.getIntelManager().getIntel(com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathBaseIntel.class)) {
                com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathBaseIntel b = (com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathBaseIntel) i;
                if (b.isHidden() || b.isEnded() || b.getSystem() == null) continue;
                out.add(new Base("Luddic Path base" + strength(b.getMarket()), b.getSystem()));
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        return out;
    }

    private static String strength(MarketAPI m) {
        try {
            CampaignFleetAPI st = Misc.getStationFleet(m);
            CampaignFleetAPI pf = com.fs.starfarer.api.Global.getSector().getPlayerFleet();
            if (st == null || pf == null || pf.getEffectiveStrength() <= 0) return "";
            return ", station strength " + Math.round(st.getEffectiveStrength()) + " = " + Json.round1(st.getEffectiveStrength() / pf.getEffectiveStrength()) + "x your fleet, patrols not included";
        } catch (Throwable t) { Diag.swallow(t);
            return "";
        }
    }

    private static JSONArray threats(SectorAPI sector, StarSystemAPI sys, java.util.List<Base> bases) throws Exception {
        JSONArray t = new JSONArray();
        for (Base b : bases) {
            float d = Misc.getDistanceLY(sys.getLocation(), b.sys.getLocation());
            if (d <= 10f) t.put(b.what + " in " + b.sys.getName() + ", " + Json.round1(d) + " LY");
        }
        for (MarketAPI m : sector.getEconomy().getMarketsCopy()) {
            if (m.isHidden() || m.getStarSystem() == null || !m.getFaction().isHostileTo(com.fs.starfarer.api.impl.campaign.ids.Factions.PLAYER)) continue;
            float d = Misc.getDistanceLY(sys.getLocation(), m.getStarSystem().getLocation());
            if (d <= 6f) t.put("hostile market " + m.getName() + " (" + m.getFaction().getDisplayName() + ", size " + m.getSize() + (Misc.isMilitary(m) ? ", military" : "") + ") in " + m.getStarSystem().getName() + ", " + Json.round1(d) + " LY");
        }
        return t;
    }

    static JSONArray systems(SectorAPI sector) throws Exception {
        CampaignFleetAPI pf = sector.getPlayerFleet();
        java.util.List<Base> bases = knownBases(sector);
        JSONArray a = new JSONArray();
        for (StarSystemAPI sys : sector.getStarSystems()) {
            if (sys.hasTag(Tags.THEME_HIDDEN) || sys.hasTag(Tags.SYSTEM_CUT_OFF_FROM_HYPER)) continue;
            boolean entered = sys.isEnteredByPlayer();
            Map<String, Integer> factions = new TreeMap<String, Integer>();
            JSONArray markets = new JSONArray();
            for (MarketAPI m : Misc.getMarketsInLocation(sys)) {
                if (m.isHidden()) continue;
                String f = m.getFaction().getDisplayName();
                factions.put(f, Math.max(m.getSize(), factions.containsKey(f) ? factions.get(f) : 0));
                JSONObject mo = new JSONObject();
                mo.put("name", m.getName());
                mo.put("faction", f);
                mo.put("size", m.getSize());
                if (Misc.isMilitary(m)) mo.put("military", true);
                StringBuilder st = new StringBuilder();
                for (Industry i : m.getIndustries()) {
                    String id = i.getId();
                    if (id.contains("battlestation") || id.contains("starfortress") || id.contains("orbitalstation")) st.append(i.getCurrentName());
                }
                if (st.length() > 0) mo.put("station", st.toString());
                markets.put(mo);
            }
            boolean surveyed = false;
            for (PlanetAPI p : sys.getPlanets()) {
                MarketAPI pm = p.getMarket();
                if (pm != null && pm.getSurveyLevel() != MarketAPI.SurveyLevel.NONE) surveyed = true;
            }
            boolean known = entered || markets.length() > 0 || surveyed;
            JSONObject o = new JSONObject();
            o.put("name", sys.getName());
            if (sys.getStar() != null) o.put("star", sys.getStar().getTypeNameWithWorld());
            if (sys.getSecondary() != null) o.put("star2", sys.getSecondary().getTypeNameWithWorld());
            if (sys.getTertiary() != null) o.put("star3", sys.getTertiary().getTypeNameWithWorld());
            o.put("distanceLY", Json.round1(Misc.getDistanceLY(pf.getLocationInHyperspace(), sys.getLocation())));
            if (sys.getConstellation() != null) o.put("constellation", sys.getConstellation().getName());
            o.put("entered", entered);
            if (entered) o.put("daysSinceVisit", Math.round(sys.getDaysSinceLastPlayerVisit()));
            String claim = sys.getCenter() == null ? null : claim(sys.getCenter());
            if (claim == null && !sys.getPlanets().isEmpty()) claim = claim(sys.getPlanets().get(0));
            if (claim != null) o.put("claimedBy", claim);
            if (!factions.isEmpty()) o.put("factions", new JSONObject(factions));
            if (markets.length() > 0) o.put("markets", markets);
            if (!known) {
                a.put(o);
                continue;
            }
            if (sys.hasPulsar()) o.put("pulsar", true);
            if (sys.hasBlackHole()) o.put("blackHole", true);
            if (Boolean.TRUE.equals(sys.hasSystemwideNebula())) o.put("nebula", true);
            o.put("stableLocationsFree", Misc.getNumStableLocations(sys));
            JSONArray th = threats(sector, sys, bases);
            if (th.length() > 0) o.put("threatsNearby", th);
            JSONArray objects = new JSONArray();
            int jumps = 0;
            for (SectorEntityToken e : sys.getAllEntities()) {
                if (e instanceof JumpPointAPI) {
                    jumps++;
                    continue;
                }
                if (e instanceof PlanetAPI || e instanceof CampaignFleetAPI) continue;
                if (e.isDiscoverable() && !e.isVisibleToPlayerFleet()) continue;
                String type = e.getCustomEntityType();
                boolean defense = type != null && DEFENSES.contains(type);
                boolean obj = defense || e.hasTag(Tags.OBJECTIVE) || e.hasTag(Tags.GATE) || e.hasTag(Tags.CORONAL_TAP) || e.hasTag(Tags.CRYOSLEEPER) || e.hasTag(Tags.STABLE_LOCATION);
                if (!obj) continue;
                JSONObject eo = new JSONObject();
                eo.put("name", e.getName());
                if (e.getFaction() != null && !"neutral".equals(e.getFaction().getId())) eo.put("owner", e.getFaction().getDisplayName());
                if (defense) {
                    eo.put("type", type);
                    if (e.getFaction() != null && e.getFaction().isHostileTo(sector.getPlayerFaction())) eo.put("hostileToPlayer", true);
                }
                objects.put(eo);
            }
            o.put("jumpPoints", jumps);
            if (objects.length() > 0) o.put("objects", objects);
            JSONArray planets = new JSONArray();
            for (PlanetAPI p : sys.getPlanets()) {
                if (p.isStar()) continue;
                planets.put(planet(p));
            }
            o.put("planets", planets);
            a.put(o);
        }
        return a;
    }

    static JSONObject planet(PlanetAPI p) throws Exception {
        JSONObject o = new JSONObject();
        o.put("name", p.getName());
        o.put("type", p.getTypeNameWithWorld());
        if (p.isGasGiant()) o.put("gasGiant", true);
        if (p.isMoon() && p.getOrbitFocus() != null) o.put("moonOf", p.getOrbitFocus().getName());
        String claim = claim(p);
        if (claim != null) o.put("claimedBy", claim);
        MarketAPI m = p.getMarket();
        if (m == null) return o;
        if (!m.isPlanetConditionMarketOnly()) {
            o.put("owner", m.getFaction().getDisplayName());
            o.put("market", m.getName());
            o.put("size", m.getSize());
            return o;
        }
        o.put("colonizable", true);
        o.put("survey", String.valueOf(m.getSurveyLevel()));
        if (m.getSurveyLevel() == MarketAPI.SurveyLevel.NONE) return o;
        o.put("hazard%", Math.round(m.getHazardValue() * 100f));
        JSONArray conds = new JSONArray();
        for (MarketConditionAPI c : m.getConditions()) {
            if (c.isSurveyed() || m.getSurveyLevel() == MarketAPI.SurveyLevel.FULL) conds.put(c.getName());
        }
        o.put("conditions", conds);
        if (m.getMemoryWithoutUpdate().contains("$ruinsExplored")) o.put("ruinsExplored", m.getMemoryWithoutUpdate().getBoolean("$ruinsExplored"));
        return o;
    }
}
