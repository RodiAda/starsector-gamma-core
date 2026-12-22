package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.loading.HullModSpecAPI;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class ModState {
    private static final String[] PREFIXES = {"$sotf_", "$uw", "$cabal", "$mmm_", "$chm", "$aotd", "$nex_", "$indevo", "$rat_", "$sms_", "$boggled", "$sc_", "$deplicit", "$swp", "$ii_", "$kadur", "$vayra", "$bmo"};
    private static final String[] CRYO_TYPES = {"parked_cryosleeper", "ark", "derelict_cryosleeper"};
    private static final String[] CRYO_FLAGS = {"$activated", "$activating", "$inTransit", "$deploying", "$reawakening", "$depleted",
            "$hasDefenders", "$defenderFleetDefeated", "$aotd_cryosleeper_memorial", "$aotd_cryosleeper_scrapped", "$bindedToPlanet",
            "$deplicit_stage_begin", "$deplicit_stage_1", "$deplicit_stage_2", "$deplicit_stage_3", "$deplicit_stage_final"};

    private ModState() {
    }

    static JSONObject dump(SectorAPI sector) throws Exception {
        JSONObject o = new JSONObject();
        JSONObject flags = new JSONObject();
        flags.put("sector", flags(sector.getMemoryWithoutUpdate()));
        flags.put("sectorAll", allFlags(sector.getMemoryWithoutUpdate()));
        if (sector.getPlayerFleet() != null) flags.put("playerFleet", flags(sector.getPlayerFleet().getMemoryWithoutUpdate()));
        flags.put("playerPerson", flags(sector.getPlayerPerson().getMemoryWithoutUpdate()));
        flags.put("playerFaction", flags(sector.getPlayerFaction().getMemoryWithoutUpdate()));
        flags.put("note", "sectorAll = every simple global flag (vanilla story quests such as Galatia Academy $ga*, Ziggurat, Planetkiller $pk*, Sindrian Diktat $sdr*, Luddic Path pilgrimage $lpp*, gates $gates*, plus mods); raw mod memory flags (quest progress, timers, one-time choices) keyed by mod prefix: $sotf_ Secrets of the Frontier, $uw/$cabal Underworld, $mmm_ More Military Missions, $chm Commissioned Crews, $aotd AoTD, $nex_ Nexerelin, $indevo Industrial Evolution, $rat_ Random Assortment of Things; '(N days left)' is the flag's expiry");
        o.put("memoryFlags", flags);
        if (ModSections.enabled("underworld")) Json.put(o, "underworld", new Json.Section() { public Object get() throws Exception { return underworld(sector); } });
        if (ModSections.enabled("timid_commissioned_hull_mods")) Json.put(o, "commissionedCrews", new Json.Section() { public Object get() throws Exception { return commissionedCrews(sector); } });
        if (ModSections.enabled("Cryo_but_better")) Json.put(o, "dreamsOfPast", new Json.Section() { public Object get() throws Exception { return cryosleepers(sector); } });
        if (ModSections.enabled("assortment_of_things")) Json.put(o, "ratFrontiersAndExotech", new Json.Section() { public Object get() throws Exception { return rat(); } });
        if (ModSections.enabled("swp")) Json.put(o, "swpFamousBounties", new Json.Section() { public Object get() throws Exception { return swpBounties(); } });
        if (ModSections.enabled("secretsofthefrontier")) Json.put(o, "secretsOfTheFrontier", new Json.Section() { public Object get() throws Exception { return sotf(sector); } });
        return o;
    }

    private static final String[] SKIP = {"$ghostManager", "$core_", "$global", "$sectorWidth"};

    private static JSONObject allFlags(MemoryAPI mem) throws Exception {
        JSONObject o = new JSONObject();
        if (mem == null) return o;
        List<String> keys = new ArrayList<String>(mem.getKeys());
        Collections.sort(keys);
        outer:
        for (String k : keys) {
            for (String s : SKIP) if (k.startsWith(s)) continue outer;
            Object v = mem.get(k);
            if (!(v instanceof Boolean || v instanceof Number || v instanceof String)) continue;
            String s = value(v);
            float exp = mem.getExpire(k);
            if (exp > 0f && exp < 100000f) s += " (" + Math.round(exp) + " days left)";
            o.put(k, s);
            if (o.length() >= 1500) { Diag.note("ModState:66", "list cut at " + 1500); break; }
        }
        return o;
    }

    private static boolean wanted(String key) {
        String k = key.toLowerCase();
        for (String p : PREFIXES) if (k.startsWith(p.toLowerCase())) return true;
        return false;
    }

    private static JSONObject flags(MemoryAPI mem) throws Exception {
        JSONObject o = new JSONObject();
        if (mem == null) return o;
        List<String> keys = new ArrayList<String>(mem.getKeys());
        Collections.sort(keys);
        for (String k : keys) {
            if (!wanted(k)) continue;
            Object v = mem.get(k);
            String s = value(v);
            if (s == null) continue;
            float exp = mem.getExpire(k);
            if (exp > 0f && exp < 100000f) s += " (" + Math.round(exp) + " days left)";
            o.put(k, s);
            if (o.length() >= 300) { Diag.note("ModState:90", "list cut at " + 300); break; }
        }
        return o;
    }

    private static String value(Object v) {
        if (v == null) return null;
        if (v instanceof Boolean || v instanceof Number || v instanceof String) {
            String s = String.valueOf(v);
            return s.length() > 200 ? s.substring(0, 200) + "..." : s;
        }
        if (v instanceof SectorEntityToken) return "entity " + ((SectorEntityToken) v).getName();
        if (v instanceof FactionAPI) return "faction " + ((FactionAPI) v).getDisplayName();
        if (v instanceof java.util.Collection) return "collection of " + ((java.util.Collection<?>) v).size();
        if (v instanceof java.util.Map) return "map of " + ((java.util.Map<?, ?>) v).size();
        return "object " + v.getClass().getSimpleName();
    }

    private static JSONObject underworld(SectorAPI sector) throws Exception {
        JSONObject o = new JSONObject();
        MemoryAPI m = sector.getMemoryWithoutUpdate();
        if (m.contains("$uw_cabal_extortion_timer")) {
            float timer = m.getFloat("$uw_cabal_extortion_timer");
            if (m.contains("$uw_cabal_extortion_timestamp")) {
                timer -= Math.max(0f, Math.min(365f, sector.getClock().getElapsedDaysSince(m.getLong("$uw_cabal_extortion_timestamp"))));
            }
            o.put("cabalExtortionCooldownDays", Math.max(0, Math.round(timer)));
        }
        FactionAPI cabal = sector.getFaction("cabal");
        if (cabal != null) {
            o.put("cabalRelation", Math.round(cabal.getRelToPlayer().getRel() * 100f));
            o.put("cabalRelationLevel", String.valueOf(cabal.getRelToPlayer().getLevel()));
        }
        JSONArray fleets = new JSONArray();
        if (sector.getPlayerFleet() != null && sector.getPlayerFleet().getContainingLocation() != null) {
            for (com.fs.starfarer.api.campaign.CampaignFleetAPI f : sector.getPlayerFleet().getContainingLocation().getFleets()) {
                if (f.getFaction() == null || !"cabal".equals(f.getFaction().getId())) continue;
                if (!f.isVisibleToPlayerFleet()) continue;
                JSONObject fo = new JSONObject();
                fo.put("name", f.getFullName());
                fo.put("distance", Math.round(Misc.getDistance(f, sector.getPlayerFleet())));
                MemoryAPI fm = f.getMemoryWithoutUpdate();
                fo.put("alreadyPaid", fm.getBoolean("$Cabal_extortionPaid"));
                fo.put("askedForTithe", fm.getBoolean("$Cabal_extortionAskedFor"));
                fo.put("fp", f.getFleetPoints());
                fleets.put(fo);
            }
        }
        o.put("cabalFleetsHere", fleets);
        o.put("note", "Starlight Cabal fleets demand a tithe (credits, cargo, ships or fighters) when they catch the player; cabalExtortionCooldownDays is how long until any Cabal fleet will demand again after the last payment");
        return o;
    }

    private static JSONObject commissionedCrews(SectorAPI sector) throws Exception {
        JSONObject o = new JSONObject();
        String fid = Misc.getCommissionFactionId();
        o.put("commissionFaction", fid == null ? JSONObject.NULL : sector.getFaction(fid).getDisplayName());
        JSONObject map = new JSONObject();
        try {
            org.json.JSONArray rows = Global.getSettings().getMergedSpreadsheetDataForMod("faction_id", "data/config/CommissionBonus/TechpriestCommission.csv", "timid_commissioned_hull_mods");
            for (int i = 0; i < rows.length(); i++) {
                JSONObject r = rows.getJSONObject(i);
                String f = r.optString("faction_id"), h = r.optString("hullmod_id");
                HullModSpecAPI spec = Global.getSettings().getHullModSpec(h);
                FactionAPI fa = sector.getFaction(f);
                String key = fa == null ? f : fa.getDisplayName();
                JSONObject e = new JSONObject();
                e.put("hullmod", spec == null ? h : spec.getDisplayName());
                if (spec != null) e.put("text", spec.getDescription(ShipAPI.HullSize.CRUISER));
                if (f.equals(fid)) e.put("active", true);
                map.put(key, e);
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        o.put("bonusByCommission", map);
        JSONArray ships = new JSONArray();
        if (sector.getPlayerFleet() != null) {
            for (FleetMemberAPI m : sector.getPlayerFleet().getFleetData().getMembersListCopy()) {
                for (String h : m.getVariant().getHullMods()) {
                    if (!h.startsWith("CHM_")) continue;
                    HullModSpecAPI spec = Global.getSettings().getHullModSpec(h);
                    ships.put(m.getShipName() + ": " + (spec == null ? h : spec.getDisplayName()));
                }
            }
        }
        o.put("onShips", ships);
        o.put("note", "the hullmod of the commissioning faction is added to every ship automatically; it changes when the commission changes or ends. Alliance variants (CHM_alliance*) apply to Nexerelin alliances");
        return o;
    }

    private static JSONArray cryosleepers(SectorAPI sector) throws Exception {
        JSONArray a = new JSONArray();
        java.util.Set<SectorEntityToken> done = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<SectorEntityToken, Boolean>());
        List<LocationAPI> locs = new ArrayList<LocationAPI>(sector.getStarSystems());
        locs.add(sector.getHyperspace());
        for (LocationAPI loc : locs) {
            for (String type : CRYO_TYPES) {
                for (SectorEntityToken e : loc.getEntitiesWithTag(type).isEmpty() ? customOfType(loc, type) : loc.getEntitiesWithTag(type)) {
                    if (!done.add(e)) continue;
                    if (!e.isDiscoverable() || e.getFaction() != null && e.getFaction().isPlayerFaction()) {
                        JSONObject o = new JSONObject();
                        o.put("name", e.getName());
                        o.put("type", e.getCustomEntityType() != null ? e.getCustomEntityType() : type);
                        o.put("system", loc instanceof StarSystemAPI ? ((StarSystemAPI) loc).getBaseName() : "hyperspace");
                        if (e.getFaction() != null) o.put("owner", e.getFaction().getDisplayName());
                        if (e.getOrbitFocus() != null) o.put("orbits", e.getOrbitFocus().getName());
                        JSONArray fl = new JSONArray();
                        MemoryAPI m = e.getMemoryWithoutUpdate();
                        for (String f : CRYO_FLAGS) if (m.getBoolean(f) || (m.contains(f) && !(m.get(f) instanceof Boolean))) fl.put(f.substring(1) + (m.get(f) instanceof Boolean ? "" : "=" + value(m.get(f))));
                        if (m.getExpire("$activating") > 0f) o.put("activatingDaysLeft", Math.round(m.getExpire("$activating")));
                        o.put("state", fl);
                        a.put(o);
                    }
                }
            }
        }
        return a;
    }

    private static List<SectorEntityToken> customOfType(LocationAPI loc, String type) {
        List<SectorEntityToken> r = new ArrayList<SectorEntityToken>();
        for (SectorEntityToken e : loc.getAllEntities()) {
            if (type.equals(e.getCustomEntityType())) r.add(e);
        }
        return r;
    }

    private static JSONObject swpBounties() throws Exception {
        JSONObject o = new JSONObject();
        Object tracker = Refl.staticGet("data.scripts.campaign.intel.SWP_IBBTracker", "getTracker");
        if (tracker == null) {
            o.put("note", "Famous Bounties (IBB) not started yet");
            return o;
        }
        Object vals = Refl.staticGet("data.scripts.campaign.intel.SWP_IBBIntel$FamousBountyStage", "values");
        JSONObject stages = new JSONObject();
        if (vals instanceof java.util.List) {
            for (Object st : (java.util.List<?>) vals) {
                StringBuilder sb = new StringBuilder();
                for (String m : new String[]{"isStageComplete", "isStageBegun", "isStagePosted", "isStageAvailable", "isStageRepicked"}) {
                    if (Boolean.TRUE.equals(Refl.call1(tracker, m, st))) sb.append(m.substring(7).toLowerCase()).append(' ');
                }
                stages.put(String.valueOf(st), sb.length() == 0 ? "locked" : sb.toString().trim());
            }
        }
        o.put("stages", stages);
        o.put("allComplete", Refl.call(tracker, "allStagesComplete"));
        o.put("note", "Ship/Weapon Pack Famous Bounties: a chain of named bounty targets with unique ships; posted ones appear in intel with location and reward");
        return o;
    }

    private static JSONObject rat() throws Exception {
        JSONObject o = new JSONObject();
        Object fu = Bean.kotlinObject("assortment_of_things.frontiers.FrontiersUtils");
        if (fu != null) {
            o.put("frontiersActive", Bean.call(fu, "isFrontiersActive"));
            Object fd = Bean.call(fu, "getFrontiersData");
            Object st = Bean.call(fd, "getActiveSettlement");
            o.put("settlement", st == null ? JSONObject.NULL : Bean.dump(st, 3));
            o.put("frontiersNote", "RAT Frontiers: a low-maintenance settlement on a planet (not a colony) with facility slots, monthly production and a production budget; null settlement = none founded");
        }
        Object eu = Bean.kotlinObject("assortment_of_things.exotech.ExoUtils");
        if (eu != null) {
            Object ed = Bean.call(eu, "getExoData");
            if (ed != null) {
                o.put("exotech", Bean.dump(ed, 2));
                Object pe = Bean.call(ed, "getPlayerExoship");
                if (pe instanceof SectorEntityToken) {
                    Object plugin = ((SectorEntityToken) pe).getCustomPlugin();
                    Object mod = Bean.call(plugin, "getPlayerModule");
                    if (mod != null) o.put("playerExoship", Bean.dump(mod, 1));
                }
            }
            o.put("exotechNote", "RAT Exo-Tech faction and its exoships; exotech holds the quest state (missions finished, hideout, what you can buy/repair), playerExoship the player's own exoship (fuel production, fuel per LY for warps, joins warp)");
        }
        return o;
    }

    private static JSONObject sotf(SectorAPI sector) throws Exception {
        JSONObject o = new JSONObject();
        MemoryAPI m = sector.getMemoryWithoutUpdate();
        com.fs.starfarer.api.characters.PersonAPI sierra = sector.getImportantPeople().getPerson("sotf_sierra");
        if (sierra != null) {
            JSONObject s = new JSONObject();
            boolean inFleet = false;
            if (sector.getPlayerFleet() != null) {
                for (FleetMemberAPI fm : sector.getPlayerFleet().getFleetData().getMembersListCopy()) {
                    if (fm.getCaptain() == sierra || (fm.getVariant() != null && fm.getVariant().hasHullMod("sotf_sierrasconcord") && !fm.getVariant().hasTag("sotf_inert"))) {
                        inFleet = true;
                        s.put("ship", fm.getShipName() + " (" + fm.getHullSpec().getHullNameWithDashClass() + ")");
                    }
                }
            }
            s.put("inFleet", inFleet);
            if (m.contains("$sotf_timeWithSierra")) s.put("daysTogether", value(m.get("$sotf_timeWithSierra")));
            if (m.contains("$sotf_numSierraThoughts")) s.put("thoughts", value(m.get("$sotf_numSierraThoughts")));
            if (m.getBoolean("$sotf_sierraLeft")) s.put("left", true);
            s.put("memory", flags(sierra.getMemoryWithoutUpdate()));
            o.put("sierra", s);
        }
        for (String fid : new String[]{"sotf_dustkeepers", "sotf_dustkeepers_proxies", "sotf_sierra_faction"}) {
            FactionAPI f = sector.getFaction(fid);
            if (f != null) o.put(f.getDisplayName() + " relation", Math.round(f.getRelToPlayer().getRel() * 100f) + " (" + f.getRelToPlayer().getLevel() + ")");
        }
        if (m.contains("$sotf_guilt")) o.put("guilt", value(m.get("$sotf_guilt")));
        o.put("note", "Secrets of the Frontier: Sierra is an AI officer who travels with the player; guilt rises from atrocities (saturation bombardment, etc.) and draws Wendigo hunts; more quest flags are in memoryFlags.sector ($sotf_*)");
        return o;
    }
}
