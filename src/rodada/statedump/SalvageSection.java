package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.DerelictShipEntityPlugin;
import com.fs.starfarer.api.impl.campaign.ids.Commodities;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.SalvageEntity;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.special.ShipRecoverySpecial;
import com.fs.starfarer.api.util.Misc;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

final class SalvageSection {
    static final String VISITED = "$sd_salvageVisited";
    static final String DEFENDERS = "$sd_salvageDefenders";
    private static final int MAX = 250;

    private SalvageSection() {
    }

    static final String SEEN = "$sd_salvageSeenTs";
    static final String VISITED_TS = "$sd_salvageVisitedTs";
    static final String PCF = "$sd_pcfSeen";
    static final String NOTE = "$sd_dialogNote";
    private static final java.util.Set<String> BORING = new java.util.HashSet<String>(java.util.Arrays.asList(
            "stable_location", "comm_relay", "comm_relay_makeshift", "nav_buoy", "nav_buoy_makeshift", "sensor_array",
            "sensor_array_makeshift", "warning_beacon", "rat_abyss_warning_beacon", "derelict_ship", "cargo_pods"));
    private static final float MINOR_DAYS = 7f;
    private static long lastTick;

    static void tick() {
        long now = System.currentTimeMillis();
        if (now - lastTick < 2000) return;
        lastTick = now;
        try {
            SectorAPI sector = Global.getSector();
            long ts = sector.getClock().getTimestamp();
            CampaignFleetAPI pf = sector.getPlayerFleet();
            if (pf != null && pf.getContainingLocation() != null) {
                for (SectorEntityToken e : pf.getContainingLocation().getAllEntities()) {
                    if (!findable(e) || e.isDiscoverable()) continue;
                    if (e.isVisibleToPlayerFleet()) e.getMemoryWithoutUpdate().set(SEEN, ts);
                }
            }
            InteractionDialogAPI d = sector.getCampaignUI().getCurrentInteractionDialog();
            SectorEntityToken t = d == null ? null : d.getInteractionTarget();
            if (t == null) return;
            if (!(t instanceof CampaignFleetAPI)) rememberDialog(sector, d, t);
            MemoryAPI mem = t.getMemoryWithoutUpdate();
            if (findable(t)) {
                mem.set(VISITED, sector.getClock().getDateString());
                mem.set(VISITED_TS, ts);
                CampaignFleetAPI def = mem.getFleet("$defenderFleet");
                if (def != null && mem.getBoolean("$hasDefenders") && def.getFleetData().getNumMembers() > 0) mem.set(DEFENDERS, defenders(def).toString());
            }
            if (t instanceof PlanetAPI && t.getMarket() != null && t.getMarket().hasCondition("pre_collapse_facility")) {
                MemoryAPI mm = t.getMarket().getMemoryWithoutUpdate();
                mm.set(VISITED, sector.getClock().getDateString());
                JSONArray flags = new JSONArray();
                for (String k : mm.getKeys()) {
                    if (!k.startsWith("$aotd_pcf") && !k.startsWith("$aotd_fac") && !k.startsWith("$aotd_spy")) continue;
                    Object v = mm.get(k);
                    if (v instanceof Boolean || v instanceof Number || v instanceof String) flags.put(k.substring(1) + "=" + v);
                }
                mm.set(PCF, flags.toString());
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }

    private static void rememberDialog(SectorAPI sector, InteractionDialogAPI d, SectorEntityToken t) throws Exception {
        if (t.getMarket() != null && !t.getMarket().isPlanetConditionMarketOnly()) return;
        JSONObject dl = DialogSection.dialog(sector);
        if (dl == null) return;
        JSONArray text = dl.optJSONArray("text");
        if (text == null || text.length() == 0) return;
        JSONObject n = new JSONObject();
        n.put("date", sector.getClock().getDateString());
        JSONArray tail = new JSONArray();
        for (int i = Math.max(0, text.length() - 14); i < text.length(); i++) {
            String line = text.optString(i);
            tail.put(line.length() > 400 ? line.substring(0, 400) + "..." : line);
        }
        n.put("lastText", tail);
        if (dl.has("options")) n.put("options", dl.get("options"));
        MemoryAPI mem = t instanceof PlanetAPI && t.getMarket() != null ? t.getMarket().getMemoryWithoutUpdate() : t.getMemoryWithoutUpdate();
        mem.set(NOTE, n.toString());
    }

    private static JSONObject note(MemoryAPI mem) {
        try {
            return mem.contains(NOTE) ? new JSONObject(mem.getString(NOTE)) : null;
        } catch (Throwable ex) { Diag.swallow(ex);
            return null;
        }
    }

    private static JSONArray sites(SectorAPI sector, CampaignFleetAPI pf) throws Exception {
        List<Object[]> rows = new ArrayList<Object[]>();
        for (StarSystemAPI sys : sector.getStarSystems()) {
            if (!sys.isEnteredByPlayer()) continue;
            float dist = Misc.getDistanceLY(pf.getLocationInHyperspace(), sys.getLocation());
            for (SectorEntityToken e : sys.getAllEntities()) {
                String type = e.getCustomEntityType();
                if (type == null || BORING.contains(type) || findable(e) || e.isDiscoverable() || e.isExpired()) continue;
                if (!e.hasTag(Tags.HAS_INTERACTION_DIALOG) || e.hasTag("non_clickable") || e.hasTag(Tags.FADING_OUT_AND_EXPIRING)) continue;
                if (e.getMarket() != null && !e.getMarket().isPlanetConditionMarketOnly()) continue;
                if (e.getFaction() != null && !e.getFaction().isNeutralFaction() && !e.getFaction().getId().equals("derelict")
                        && !e.getFaction().getId().equals("remnant") && !e.getFaction().isPlayerFaction()) continue;
                JSONObject o = new JSONObject();
                o.put("name", e.getName());
                o.put("type", type);
                o.put("system", sys.getName());
                o.put("distanceLY", Json.round1(dist));
                if (e.getOrbitFocus() != null && e.getOrbitFocus() != sys.getCenter()) o.put("near", e.getOrbitFocus().getName());
                MemoryAPI mem = e.getMemoryWithoutUpdate();
                CampaignFleetAPI def = mem.getFleet("$defenderFleet");
                if (mem.getBoolean("$defenderFleetDefeated") || e.hasTag("rat_defenders_defeated") || def != null && def.getFleetData().getNumMembers() == 0) o.put("defenders", "defeated");
                else if (def != null && mem.getBoolean("$hasDefenders")) o.put("defenders", defenders(def));
                else if (mem.contains(DEFENDERS)) o.put("defenders", new JSONObject(mem.getString(DEFENDERS)).put("note", "as seen on the last approach"));
                else if (mem.getBoolean("$hasDefenders")) o.put("defenders", "present");
                if (mem.contains(VISITED)) o.put("visited", mem.getString(VISITED));
                JSONObject n = note(mem);
                if (n != null) o.put("lastDialog", n);
                rows.add(new Object[]{dist, o});
            }
        }
        Collections.sort(rows, new Comparator<Object[]>() {
            public int compare(Object[] a, Object[] b) {
                return Float.compare((Float) a[0], (Float) b[0]);
            }
        });
        JSONArray a = new JSONArray();
        for (Object[] r : rows) if (a.length() < 150) a.put(r[1]);
        return a;
    }

    static JSONObject salvage(SectorAPI sector) throws Exception {
        JSONObject root = new JSONObject();
        root.put("note", "Salvageable objects the player has discovered and not yet salvaged (they disappear when salvaged), and fully surveyed planets with unexplored ruins or an unlooted Pre Collapse Facility. "
                + "requires = crew and heavy machinery for a full-value salvage (less gives less loot). defenders: seen = what the "
                + "player saw on approach (fleet strength vs the player); defeated = already beaten; unknown = never approached, the "
                + "game rolls defenders on the first approach (derelict/Remnant systems and stations often have them). visited = the "
                + "player opened it and left without salvaging.");
        CampaignFleetAPI pf = sector.getPlayerFleet();
        root.put("minorRule", "derelict ships, debris fields and cargo pods are listed only if the player saw or opened them within the last " + (int) MINOR_DAYS + " days; cargo pods the player stabilized are always listed with daysLeft and contents (they last ~500 days and vanish only when expired while out of sight)");
        root.put("youHave", "crew " + pf.getCargo().getCrew() + ", heavy machinery " + Math.round(pf.getCargo().getCommodityQuantity(Commodities.HEAVY_MACHINERY)));
        List<Object[]> rows = new ArrayList<Object[]>();
        for (StarSystemAPI sys : sector.getStarSystems()) {
            if (!sys.isEnteredByPlayer()) continue;
            float dist = Misc.getDistanceLY(pf.getLocationInHyperspace(), sys.getLocation());
            for (SectorEntityToken e : sys.getAllEntities()) {
                if (!findable(e) || e.isDiscoverable() || e.isExpired()) continue;
                if (e.getMarket() != null && !e.getMarket().isPlanetConditionMarketOnly()) continue;
                JSONObject o = entry(e, sys, dist);
                if (o != null && keep(e, o)) rows.add(new Object[]{dist, o});
            }
        }
        for (SectorEntityToken e : sector.getHyperspace().getAllEntities()) {
            if (!"cargo_pods".equals(e.getCustomEntityType()) || e.isDiscoverable() || e.isExpired()) continue;
            float dist = Misc.getDistanceLY(pf.getLocationInHyperspace(), e.getLocation());
            JSONObject o = entry(e, null, dist);
            if (o == null) continue;
            String near = nearestSystem(sector, e);
            o.put("system", "Hyperspace" + (near == null ? "" : " near " + near));
            if (keep(e, o)) rows.add(new Object[]{dist, o});
        }
        Collections.sort(rows, new Comparator<Object[]>() {
            public int compare(Object[] a, Object[] b) {
                return Float.compare((Float) a[0], (Float) b[0]);
            }
        });
        JSONArray a = new JSONArray();
        Map<String, Integer> byType = new LinkedHashMap<String, Integer>();
        for (Object[] r : rows) {
            JSONObject o = (JSONObject) r[1];
            String k = o.optString("kind");
            byType.put(k, byType.containsKey(k) ? byType.get(k) + 1 : 1);
            if (a.length() < MAX) a.put(o);
        }
        root.put("countByKind", new JSONObject(byType));
        root.put("ruinsAndFacilities", planets(sector, pf));
        root.put("otherSitesNote", "Interactive non-salvage sites in visited systems (mod stations, relic stations, drone nests, abyss structures, megastructures). lastDialog = the last text and options the player saw there: it states requirements (resources, items, story points), guards and whether the site is used up; options marked disabled show what the player lacked.");
        root.put("otherSites", sites(sector, pf));
        root.put("objects", a);
        if (rows.size() > MAX) root.put("truncated", rows.size() - MAX + " farther objects omitted");
        return root;
    }

    private static JSONObject entry(SectorEntityToken e, StarSystemAPI sys, float dist) throws Exception {
        String type = e.getCustomEntityType();
        if (type == null) return null;
        JSONObject o = new JSONObject();
        o.put("name", e.getName());
        o.put("kind", kind(type));
        JSONObject dn = note(e.getMemoryWithoutUpdate());
        if (dn != null) o.put("lastDialog", dn);
        if (sys != null) o.put("system", sys.getName());
        o.put("distanceLY", Json.round1(dist));
        if (sys != null && e.getOrbitFocus() != null && e.getOrbitFocus() != sys.getCenter()) o.put("near", e.getOrbitFocus().getName());
        if (e.getCustomPlugin() instanceof com.fs.starfarer.api.impl.campaign.CargoPodsEntityPlugin) {
            com.fs.starfarer.api.impl.campaign.CargoPodsEntityPlugin cp = (com.fs.starfarer.api.impl.campaign.CargoPodsEntityPlugin) e.getCustomPlugin();
            MemoryAPI pm = e.getMemoryWithoutUpdate();
            boolean stab = pm.getBoolean("$stabilized");
            if (stab) o.put("stabilized", true);
            if (!cp.isNeverExpire()) o.put("daysLeft", Math.max(0, Math.round(cp.getDaysLeft())));
            if (stab || pm.contains(VISITED) && e.getCargo() != null) {
                JSONArray c = new JSONArray();
                for (com.fs.starfarer.api.campaign.CargoStackAPI st : e.getCargo().getStacksCopy()) c.put(st.getDisplayName() + " x" + Math.round(st.getSize()));
                o.put("contents", c);
            }
        }
        if (e.getCustomPlugin() instanceof DerelictShipEntityPlugin) {
            DerelictShipEntityPlugin.DerelictShipData d = ((DerelictShipEntityPlugin) e.getCustomPlugin()).getData();
            ShipRecoverySpecial.PerShipData s = d == null ? null : d.ship;
            if (s != null) {
                ShipHullSpecAPI hull = s.variant != null ? s.variant.getHullSpec()
                        : s.variantId != null && Global.getSettings().getVariant(s.variantId) != null ? Global.getSettings().getVariant(s.variantId).getHullSpec() : null;
                if (hull != null) {
                    o.put("hull", hull.getHullName() + " (" + hull.getHullSize().name().toLowerCase() + ")");
                    o.put("hullDP", Math.round(hull.getSuppliesToRecover()));
                }
                if (s.condition != null) o.put("condition", s.condition.name().toLowerCase());
                if (d.durationDays >= 1000000f) o.put("permanent", true);
            }
        }
        if (!"cargo_pods".equals(e.getCustomEntityType())) try {
            Map<String, Integer> req = SalvageEntity.computeRequiredToSalvage(e);
            Integer crew = req.get(Commodities.CREW);
            Integer mach = req.get(Commodities.HEAVY_MACHINERY);
            if (crew != null || mach != null) o.put("requires", "crew " + crew + ", heavy machinery " + mach);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        MemoryAPI mem = e.getMemoryWithoutUpdate();
        CampaignFleetAPI liveDef = mem.getFleet("$defenderFleet");
        boolean emptyDef = liveDef != null && liveDef.getFleetData().getNumMembers() == 0;
        if (mem.getBoolean("$defenderFleetDefeated") || emptyDef) {
            o.put("defenders", "defeated");
        } else if (mem.getBoolean("$hasDefenders") && liveDef != null) {
            o.put("defenders", defenders(mem.getFleet("$defenderFleet")));
        } else if (mem.contains(DEFENDERS)) {
            o.put("defenders", new JSONObject(mem.getString(DEFENDERS)).put("note", "as seen on the last approach"));
        } else if (mem.contains(VISITED) || mem.contains("$hasDefenders")) {
            o.put("defenders", mem.getBoolean("$hasDefenders") ? "present, not seen in detail" : "none");
        } else {
            o.put("defenders", "unknown");
        }
        if (mem.contains(VISITED)) o.put("visited", mem.getString(VISITED));
        return o;
    }

    private static JSONObject defenders(CampaignFleetAPI f) throws Exception {
        JSONObject o = new JSONObject();
        o.put("faction", f.getFaction().getDisplayName());
        o.put("fleetPoints", f.getFleetPoints());
        try {
            CampaignFleetAPI pf = Global.getSector().getPlayerFleet();
            if (pf.getEffectiveStrength() > 0) o.put("strengthVsPlayer", Json.round1(f.getEffectiveStrength() / pf.getEffectiveStrength()));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        try {
            ShipSection.addForceComparison(f, o);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        Map<String, Integer> ships = new LinkedHashMap<String, Integer>();
        for (FleetMemberAPI m : f.getFleetData().getMembersListCopy()) {
            String k = m.getHullSpec().getHullName() + (m.isStation() ? " (station)" : "");
            ships.put(k, ships.containsKey(k) ? ships.get(k) + 1 : 1);
        }
        JSONArray a = new JSONArray();
        for (Map.Entry<String, Integer> en : ships.entrySet()) a.put(en.getValue() > 1 ? en.getValue() + "x " + en.getKey() : en.getKey());
        o.put("ships", a);
        return o;
    }

    private static boolean findable(SectorEntityToken e) {
        return e.hasTag(Tags.SALVAGEABLE) || "cargo_pods".equals(e.getCustomEntityType());
    }

    private static boolean keep(SectorEntityToken e, JSONObject o) throws Exception {
        if (!minor(o.optString("kind")) || o.optBoolean("stabilized") || o.optBoolean("permanent")) return true;
        float age = age(e.getMemoryWithoutUpdate());
        if (age > MINOR_DAYS) return false;
        o.put("seenDaysAgo", Json.round1(age));
        return true;
    }

    private static String nearestSystem(SectorAPI sector, SectorEntityToken e) {
        StarSystemAPI best = Json.nearestSystem(sector, e.getLocation());
        return best == null ? null : best.getName() + " (" + Json.round1(Misc.getDistance(e.getLocation(), best.getLocation()) / Misc.getUnitsPerLightYear()) + " LY)";
    }

    private static boolean minor(String kind) {
        return kind.equals("derelict ship") || kind.equals("debris field") || kind.equals("cargo pods");
    }

    private static float age(MemoryAPI mem) {
        float best = Float.MAX_VALUE;
        for (String k : new String[]{SEEN, VISITED_TS}) {
            if (!mem.contains(k)) continue;
            try {
                best = Math.min(best, Global.getSector().getClock().getElapsedDaysSince(mem.getLong(k)));
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        return best;
    }

    private static JSONArray planets(SectorAPI sector, CampaignFleetAPI pf) throws Exception {
        List<Object[]> rows = new ArrayList<Object[]>();
        for (StarSystemAPI sys : sector.getStarSystems()) {
            if (!sys.isEnteredByPlayer()) continue;
            for (PlanetAPI p : sys.getPlanets()) {
                MarketAPI m = p.getMarket();
                if (p.isStar() || m == null || !m.isPlanetConditionMarketOnly()) continue;
                if (m.getSurveyLevel() != MarketAPI.SurveyLevel.FULL) continue;
                String ruins = null;
                boolean pcf = false;
                for (MarketConditionAPI c : m.getConditions()) {
                    if (c.getId().startsWith("ruins_")) ruins = c.getName();
                    if (c.getId().equals("pre_collapse_facility")) pcf = true;
                }
                MemoryAPI mm = m.getMemoryWithoutUpdate();
                boolean ruinsOpen = ruins != null && !mm.getBoolean("$ruinsExplored");
                boolean pcfOpen = pcf && !mm.getBoolean("$aotd_fac_explored");
                if (!ruinsOpen && !pcfOpen) continue;
                float dist = Misc.getDistanceLY(pf.getLocationInHyperspace(), p.getLocationInHyperspace());
                JSONObject o = new JSONObject();
                o.put("planet", p.getName());
                JSONObject pn = note(m.getMemoryWithoutUpdate());
                if (pn != null) o.put("lastDialog", pn);
                o.put("system", sys.getName());
                o.put("distanceLY", Json.round1(dist));
                o.put("hazard%", Math.round(m.getHazardValue() * 100f));
                if (ruinsOpen) o.put("unexploredRuins", ruins);
                if (pcfOpen) {
                    o.put("preCollapseFacility", "not looted yet (AoTD Vaults of Knowledge: site with possible encounters such as a reactor, mined facility, cybermaze, tech hunters; loot includes research databanks)");
                    if (mm.contains(PCF)) o.put("preCollapseSeenFlags", new JSONArray(mm.getString(PCF)));
                }
                if (mm.contains(VISITED)) o.put("visited", mm.getString(VISITED));
                CampaignFleetAPI def = p.getMemoryWithoutUpdate().getFleet("$defenderFleet");
                if (def != null && p.getMemoryWithoutUpdate().getBoolean("$hasDefenders")) o.put("defenders", defenders(def));
                rows.add(new Object[]{dist, o});
            }
        }
        Collections.sort(rows, new Comparator<Object[]>() {
            public int compare(Object[] a, Object[] b) {
                return Float.compare((Float) a[0], (Float) b[0]);
            }
        });
        JSONArray a = new JSONArray();
        for (Object[] r : rows) a.put(r[1]);
        return a;
    }

    private static String kind(String type) {
        if (type.equals("wreck")) return "derelict ship";
        if (type.equals("cargo_pods")) return "cargo pods";
        if (type.startsWith("debris")) return "debris field";
        if (type.contains("station_research")) return "research station";
        if (type.contains("station_mining")) return "mining station";
        if (type.contains("orbital_habitat")) return "orbital habitat";
        if (type.contains("survey") || type.contains("probe")) return "probe or survey ship";
        if (type.contains("cache")) return "cache";
        if (type.contains("cryosleeper")) return "cryosleeper";
        if (type.contains("mothership") || type.contains("gatehauler")) return "derelict mothership";
        if (type.contains("supply_cache") || type.contains("equipment")) return "cache";
        return type;
    }
}
