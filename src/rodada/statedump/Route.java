package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.intel.PersonBountyIntel;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;
import org.lwjgl.util.vector.Vector2f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class Route {
    private static final String KEY = "$gammacore_route";
    static final String FACILITY = "pre_collapse_facility";
    static final String LOOTED = "$aotd_fac_explored";
    private static final long CHECK_MS = 1000;
    private static final int MAX_STOPS = 15;
    private static final float RANGE_USED = 0.9f;
    private static final float TOAST_SECONDS = 14f;

    private static long lastCheck;
    private static String cachedText;
    private static JSONObject cached;
    private static Object laidFor;

    private Route() {
    }

    private static JSONObject load(SectorAPI sector) {
        String text = sector.getMemoryWithoutUpdate().getString(KEY);
        if (text == null || text.isEmpty()) return null;
        if (text.equals(cachedText)) return cached;
        try {
            cached = new JSONObject(text);
            cachedText = text;
            return cached;
        } catch (Throwable t) {
            Diag.swallow(t);
            return null;
        }
    }

    private static void save(SectorAPI sector, JSONObject r) {
        if (r == null) {
            sector.getMemoryWithoutUpdate().unset(KEY);
            cached = null;
            cachedText = null;
            return;
        }
        cached = r;
        cachedText = r.toString();
        sector.getMemoryWithoutUpdate().set(KEY, cachedText);
    }

    static boolean active() {
        return Global.getSector() != null && load(Global.getSector()) != null;
    }

    static boolean isTarget(String name) {
        JSONObject r = Global.getSector() == null ? null : load(Global.getSector());
        JSONArray stops = r == null ? null : r.optJSONArray("stops");
        if (stops == null || stops.length() == 0) return false;
        JSONObject s = stops.optJSONObject(0);
        return s != null && name.equals(s.optString("name"));
    }

    static List<String> handle(String raw) {
        SectorAPI sector = Global.getSector();
        List<String> out = new ArrayList<String>();
        try {
            JSONObject q = new JSONObject(raw);
            String kind = q.optString("kind", "").toLowerCase(Locale.ROOT);
            JSONObject r = load(sector);
            if (kind.equals("cancel")) {
                save(sector, null);
                out.add(r == null ? "Route: there was none" : "Route cancelled");
            } else if (kind.equals("skip")) {
                if (r == null) out.add("Route: there is none");
                else {
                    out.add("Skipped: " + r.getJSONArray("stops").getJSONObject(0).getString("name"));
                    dropFirst(r);
                    r.put("total", Math.max(r.optInt("done"), r.optInt("total") - 1));
                    next(sector, r, out);
                }
            } else if (kind.equals("status")) {
                out.addAll(describe(sector, r));
            } else {
                start(sector, kind, q, out);
            }
        } catch (Throwable t) {
            Global.getLogger(Route.class).warn("ROUTE failed: " + raw, t);
            out.add("Route: could not be built (" + t.getMessage() + ")");
        }
        return out;
    }

    static boolean offer(SectorEntityToken e, boolean facility, boolean ruins) throws Exception {
        SectorAPI sector = Global.getSector();
        JSONObject r = load(sector);
        if (r == null) return false;
        String kind = r.optString("kind");
        if (!(kind.equals("facilities") && facility || kind.equals("ruins") && ruins)) return false;
        JSONArray stops = r.getJSONArray("stops"), all = new JSONArray();
        for (int i = 0; i < stops.length(); i++) if (e.getId().equals(stops.getJSONObject(i).optString("id"))) return false;
        all.put(new JSONObject().put("id", e.getId()).put("name", e.getName()).put("system", e.getContainingLocation().getName()));
        for (int i = 0; i < stops.length(); i++) all.put(stops.get(i));
        r.put("stops", all);
        r.put("total", r.optInt("total") + 1);
        save(sector, r);
        layCourse(sector, r);
        return true;
    }

    private static void start(SectorAPI sector, String kind, JSONObject q, List<String> out) throws Exception {
        List<SectorEntityToken> found = new ArrayList<SectorEntityToken>();
        List<String> unknown = new ArrayList<String>();
        boolean list = kind.equals("list");
        if (list) {
            JSONArray names = q.optJSONArray("stops");
            for (int i = 0; names != null && i < names.length(); i++) {
                SectorEntityToken e = byName(sector, names.getString(i));
                if (e == null) unknown.add(names.getString(i));
                else if (!found.contains(e)) found.add(e);
            }
        } else if (kind.equals("facilities") || kind.equals("ruins") || kind.equals("bounties")) {
            found.addAll(candidates(sector, kind));
        } else {
            out.add("Route: unknown kind \"" + kind + "\"");
            return;
        }
        if (!unknown.isEmpty()) out.add("Not found on the map: " + String.join(", ", unknown));
        if (found.isEmpty()) {
            out.add("Route: no known targets of this kind");
            return;
        }
        CampaignFleetAPI pf = sector.getPlayerFleet();
        SectorEntityToken home = "none".equals(q.optString("end")) ? null : harbour(sector, pf.getLocationInHyperspace());
        float range = range(pf);
        List<SectorEntityToken> plan = plan(pf.getLocationInHyperspace(), home, found, list ? Float.MAX_VALUE : range * RANGE_USED);
        if (plan.isEmpty()) {
            out.add("Route: nothing is within fuel range (" + Math.round(range) + " LY), refuel first");
            return;
        }
        JSONObject r = new JSONObject();
        r.put("kind", kind);
        r.put("total", plan.size());
        r.put("done", 0);
        if (home != null) r.put("home", home.getId());
        JSONArray stops = new JSONArray();
        for (SectorEntityToken e : plan) {
            JSONObject s = new JSONObject();
            s.put("id", e.getId());
            s.put("name", e.getName());
            s.put("system", e.getContainingLocation() == null ? "" : e.getContainingLocation().getName());
            stops.put(s);
        }
        r.put("stops", stops);
        save(sector, r);
        float len = length(pf.getLocationInHyperspace(), home, plan);
        out.add("Route: " + plan.size() + " stops, " + Math.round(len) + " LY" + (home == null ? "" : " with the way to " + home.getName())
                + ", fuel for " + Math.round(range) + " LY" + (len > range ? ". NOT ENOUGH FUEL, refuel on the way" : ""));
        if (plan.size() < found.size()) out.add((found.size() - plan.size()) + " more targets are left for another trip");
        next(sector, r, out);
    }

    private static List<SectorEntityToken> candidates(SectorAPI sector, String kind) {
        List<SectorEntityToken> out = new ArrayList<SectorEntityToken>();
        Set<SectorEntityToken> seen = new HashSet<SectorEntityToken>();
        if (kind.equals("ruins")) {
            for (StarSystemAPI sys : sector.getStarSystems()) {
                for (PlanetAPI p : sys.getPlanets()) {
                    MarketAPI m = p.getMarket();
                    if (m != null && m.isPlanetConditionMarketOnly() && m.getSurveyLevel() == MarketAPI.SurveyLevel.FULL
                            && Misc.hasRuins(m) && Misc.hasUnexploredRuins(m)) out.add(p);
                }
            }
            return out;
        }
        for (IntelInfoPlugin i : sector.getIntelManager().getIntel()) {
            try {
                if (i.isEnding() || i.isEnded() || i.isHidden()) continue;
                boolean wanted = kind.equals("bounties") ? i instanceof PersonBountyIntel : i.getClass().getSimpleName().equals("PCFPlanetIntel");
                if (!wanted) continue;
                SectorEntityToken e = i.getMapLocation(null);
                if (e == null || !seen.add(e) || finished(sector, kind, e)) continue;
                out.add(e);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        return out;
    }

    private static SectorEntityToken byName(SectorAPI sector, String name) {
        String n = norm(name);
        if (n.isEmpty()) return null;
        for (MarketAPI m : sector.getEconomy().getMarketsCopy()) {
            if (!m.isHidden() && m.getPrimaryEntity() != null && norm(m.getName()).equals(n)) return m.getPrimaryEntity();
        }
        for (StarSystemAPI sys : sector.getStarSystems()) {
            if (sys.hasTag("theme_hidden")) continue;
            for (PlanetAPI p : sys.getPlanets()) if (!p.isStar() && norm(p.getName()).equals(n)) return p;
        }
        for (StarSystemAPI sys : sector.getStarSystems()) {
            if (sys.hasTag("theme_hidden")) continue;
            if (norm(sys.getName()).equals(n) || norm(sys.getBaseName()).equals(n)) return sys.getCenter();
        }
        for (IntelInfoPlugin i : sector.getIntelManager().getIntel()) {
            try {
                if (!i.isHidden() && norm(i.getSmallDescriptionTitle()).equals(n)) return i.getMapLocation(null);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        return null;
    }

    private static String norm(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static boolean finished(SectorAPI sector, String kind, SectorEntityToken e) {
        MarketAPI m = e.getMarket();
        if (m != null && m.hasCondition(FACILITY) && !kind.equals("ruins")) return m.getMemoryWithoutUpdate().getBoolean(LOOTED);
        if (kind.equals("ruins") || kind.equals("list") && m != null && m.isPlanetConditionMarketOnly() && Misc.hasRuins(m)
                && m.getSurveyLevel() == MarketAPI.SurveyLevel.FULL) return m == null || !Misc.hasUnexploredRuins(m);
        if (kind.equals("bounties")) {
            for (IntelInfoPlugin i : sector.getIntelManager().getIntel()) {
                if (i instanceof PersonBountyIntel && !i.isEnding() && !i.isEnded() && i.getMapLocation(null) == e) return false;
            }
            return true;
        }
        if (kind.equals("facilities")) return m == null || m.getMemoryWithoutUpdate().getBoolean(LOOTED);
        CampaignFleetAPI pf = sector.getPlayerFleet();
        if (e.isInHyperspace() || !e.isAlive()) return !e.isAlive() || Misc.getDistance(pf, e) < 500f && pf.isInHyperspace();
        if (pf.getContainingLocation() != e.getContainingLocation()) return false;
        boolean systemStop = e.getStarSystem() != null && e.getStarSystem().getCenter() == e;
        return systemStop || Misc.getDistance(pf, e) < e.getRadius() + pf.getRadius() + 200f;
    }

    static void check(SectorAPI sector) {
        long now = System.currentTimeMillis();
        if (now - lastCheck < CHECK_MS) return;
        lastCheck = now;
        try {
            JSONObject r = load(sector);
            if (r == null || sector.getPlayerFleet() == null || sector.getCampaignUI().getCurrentInteractionDialog() != null) return;
            JSONArray stops = r.getJSONArray("stops");
            String kind = r.optString("kind");
            JSONArray left = new JSONArray();
            List<String> closed = new ArrayList<String>();
            for (int i = 0; i < stops.length(); i++) {
                JSONObject s = stops.getJSONObject(i);
                SectorEntityToken e = sector.getEntityById(s.getString("id"));
                boolean mayClose = i == 0 || !kind.equals("list");
                if (e == null || mayClose && finished(sector, kind, e)) closed.add(s.getString("name"));
                else left.put(s);
            }
            if (closed.isEmpty()) {
                if (laidFor != sector) {
                    laidFor = sector;
                    if (sector.getUIData().getCourseTarget() == null) layCourse(sector, r);
                }
                return;
            }
            boolean currentClosed = closed.contains(stops.getJSONObject(0).getString("name"));
            r.put("stops", left);
            r.put("done", r.optInt("done") + closed.size());
            List<String> lines = new ArrayList<String>();
            lines.add("Done: " + String.join(", ", closed) + " (" + r.optInt("done") + " of " + r.optInt("total") + ")");
            if (currentClosed) next(sector, r, lines);
            else save(sector, r);
            Toast.show(Cfg.advisorName() + "  route", null, lines, null, TOAST_SECONDS);
            sector.getCampaignUI().addMessage(String.join(". ", lines));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }

    private static void next(SectorAPI sector, JSONObject r, List<String> out) throws Exception {
        JSONArray stops = r.getJSONArray("stops");
        CampaignFleetAPI pf = sector.getPlayerFleet();
        if (stops.length() == 0) {
            SectorEntityToken home = r.has("home") ? sector.getEntityById(r.getString("home")) : null;
            save(sector, null);
            if (home != null) sector.layInCourseFor(home);
            out.add("Route finished" + (home == null ? "" : ", course set for " + home.getName()));
            return;
        }
        save(sector, r);
        SectorEntityToken e = layCourse(sector, r);
        if (e == null) return;
        float leg = ly(pf.getLocationInHyperspace(), e.getLocationInHyperspace());
        out.add("Next: " + e.getName() + ", " + stops.getJSONObject(0).optString("system") + ", " + Json.round1(leg) + " LY");
        SectorEntityToken port = harbour(sector, e.getLocationInHyperspace());
        float need = leg + (port == null ? 0f : ly(e.getLocationInHyperspace(), port.getLocationInHyperspace()));
        if (range(pf) < need) out.add("FUEL: only " + Math.round(range(pf)) + " LY left, the stop and the way to "
                + (port == null ? "a port" : port.getName()) + " take " + Math.round(need) + " LY");
        if (pf.getCargo().getSpaceUsed() > pf.getCargo().getMaxCapacity() * 0.95f) out.add("Cargo hold is almost full");
    }

    private static SectorEntityToken layCourse(SectorAPI sector, JSONObject r) throws Exception {
        JSONArray stops = r.getJSONArray("stops");
        if (stops.length() == 0) return null;
        SectorEntityToken e = sector.getEntityById(stops.getJSONObject(0).getString("id"));
        if (e != null) sector.layInCourseFor(e);
        return e;
    }

    private static void dropFirst(JSONObject r) throws Exception {
        JSONArray stops = r.getJSONArray("stops"), left = new JSONArray();
        for (int i = 1; i < stops.length(); i++) left.put(stops.get(i));
        r.put("stops", left);
    }

    private static List<String> describe(SectorAPI sector, JSONObject r) throws Exception {
        List<String> out = new ArrayList<String>();
        if (r == null) {
            out.add("Route: there is none");
            return out;
        }
        out.add("Route: " + r.optInt("done") + " of " + r.optInt("total") + " done");
        JSONArray stops = r.getJSONArray("stops");
        for (int i = 0; i < stops.length() && i < 10; i++) out.add((i + 1) + ". " + stops.getJSONObject(i).getString("name") + ", " + stops.getJSONObject(i).optString("system"));
        return out;
    }

    static JSONObject dump(SectorAPI sector) throws Exception {
        JSONObject r = load(sector);
        if (r == null) return null;
        JSONObject o = new JSONObject(r.toString());
        o.put("note", "the player's planned route: stops still ahead in order, the first one has the course and the map marker; it moves on by itself when a stop is finished");
        return o;
    }

    private static float range(CampaignFleetAPI pf) {
        float perLY = pf.getLogistics().getFuelCostPerLightYear();
        return perLY <= 0f ? 999f : pf.getCargo().getFuel() / perLY;
    }

    private static float ly(Vector2f a, Vector2f b) {
        return Misc.getDistanceLY(a, b);
    }

    private static SectorEntityToken harbour(SectorAPI sector, Vector2f from) {
        SectorEntityToken best = null, own = null;
        float bestD = Float.MAX_VALUE, ownD = Float.MAX_VALUE;
        for (MarketAPI m : sector.getEconomy().getMarketsCopy()) {
            if (m.isHidden() || m.getPrimaryEntity() == null || m.getFaction().isHostileTo(sector.getPlayerFaction())) continue;
            float d = ly(from, m.getPrimaryEntity().getLocationInHyperspace());
            if (m.isPlayerOwned() && d < ownD) {
                own = m.getPrimaryEntity();
                ownD = d;
            }
            if (d < bestD) {
                best = m.getPrimaryEntity();
                bestD = d;
            }
        }
        return own != null ? own : best;
    }

    private static float length(Vector2f from, SectorEntityToken end, List<SectorEntityToken> l) {
        float sum = 0f;
        Vector2f at = from;
        for (SectorEntityToken e : l) {
            sum += ly(at, e.getLocationInHyperspace());
            at = e.getLocationInHyperspace();
        }
        return end == null ? sum : sum + ly(at, end.getLocationInHyperspace());
    }

    private static List<SectorEntityToken> plan(Vector2f from, SectorEntityToken end, List<SectorEntityToken> all, float budget) {
        List<SectorEntityToken> route = new ArrayList<SectorEntityToken>();
        List<SectorEntityToken> left = new ArrayList<SectorEntityToken>(all);
        while (!left.isEmpty() && (route.size() < MAX_STOPS || budget == Float.MAX_VALUE)) {
            List<SectorEntityToken> best = null;
            SectorEntityToken chosen = null;
            float bestLen = Float.MAX_VALUE;
            for (SectorEntityToken e : left) {
                for (int i = 0; i <= route.size(); i++) {
                    List<SectorEntityToken> t = new ArrayList<SectorEntityToken>(route);
                    t.add(i, e);
                    float len = length(from, end, t);
                    if (len < bestLen) {
                        best = t;
                        chosen = e;
                        bestLen = len;
                    }
                }
            }
            best = untangle(from, end, best);
            if (length(from, end, best) > budget) break;
            route = best;
            left.remove(chosen);
        }
        return route;
    }

    private static List<SectorEntityToken> untangle(Vector2f from, SectorEntityToken end, List<SectorEntityToken> route) {
        List<SectorEntityToken> best = route;
        float bestLen = length(from, end, best);
        boolean better = true;
        while (better) {
            better = false;
            for (int i = 0; i < best.size() - 1; i++) {
                for (int j = i + 1; j < best.size(); j++) {
                    List<SectorEntityToken> t = new ArrayList<SectorEntityToken>(best);
                    Collections.reverse(t.subList(i, j + 1));
                    float len = length(from, end, t);
                    if (len < bestLen - 0.01f) {
                        best = t;
                        bestLen = len;
                        better = true;
                    }
                }
            }
        }
        return best;
    }
}
