package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CampaignTerrainAPI;
import com.fs.starfarer.api.campaign.FactionDoctrineAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.impl.campaign.ghosts.GhostBehavior;
import com.fs.starfarer.api.impl.campaign.ghosts.SensorGhost;
import com.fs.starfarer.api.impl.campaign.ghosts.SensorGhostManager;
import com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathBaseIntel;
import com.fs.starfarer.api.impl.campaign.intel.bases.PirateBaseIntel;
import com.fs.starfarer.api.impl.campaign.velfield.SlipstreamTerrainPlugin2;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;
import org.lwjgl.util.vector.Vector2f;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

final class HyperSection {
    private HyperSection() {
    }

    private static float ly(float units) {
        return units / Misc.getUnitsPerLightYear();
    }

    private static Vector2f playerHyperLoc(SectorAPI sector) {
        CampaignFleetAPI pf = sector.getPlayerFleet();
        if (pf == null) return null;
        return pf.getLocationInHyperspace();
    }

    static JSONObject hyperspace(SectorAPI sector) throws Exception {
        JSONObject o = new JSONObject();
        Vector2f me = playerHyperLoc(sector);
        CampaignFleetAPI pf = sector.getPlayerFleet();
        if (pf != null && pf.isInHyperspace()) {
            o.put("playerAbyssalDepth", Json.round1(Misc.getAbyssalDepthOfPlayer()));
            o.put("playerInAbyss", Misc.isInAbyss(pf));
        }
        JSONArray streams = new JSONArray();
        for (CampaignTerrainAPI t : sector.getHyperspace().getTerrainCopy()) {
            if (!(t.getPlugin() instanceof SlipstreamTerrainPlugin2)) continue;
            SlipstreamTerrainPlugin2 sp = (SlipstreamTerrainPlugin2) t.getPlugin();
            List<SlipstreamTerrainPlugin2.SlipstreamSegment> segs = sp.getSegments();
            int first = -1, last = -1, known = 0;
            float nearest = Float.MAX_VALUE;
            for (int i = 0; i < segs.size(); i++) {
                SlipstreamTerrainPlugin2.SlipstreamSegment s = segs.get(i);
                if (!s.discovered && !sp.isDynamic()) continue;
                if (first < 0) first = i;
                last = i;
                known++;
                if (me != null) nearest = Math.min(nearest, Misc.getDistance(me, s.loc) - s.width / 2f);
            }
            if (known == 0) continue;
            JSONObject so = new JSONObject();
            if (sp.getParams() != null && sp.getParams().name != null) so.put("name", sp.getParams().name);
            Vector2f a = segs.get(first).loc, b = segs.get(last).loc;
            StarSystemAPI sa = Json.nearestSystem(sector, a), sb = Json.nearestSystem(sector, b);
            so.put("from", sa == null ? "?" : sa.getBaseName() + " (" + Json.round1(ly(Misc.getDistance(a, sa.getLocation()))) + " LY off)");
            so.put("to", sb == null ? "?" : sb.getBaseName() + " (" + Json.round1(ly(Misc.getDistance(b, sb.getLocation()))) + " LY off)");
            so.put("lengthLY", Json.round1(ly(Misc.getDistance(a, b))));
            so.put("knownSegments", known + "/" + segs.size());
            if (sp.getParams() != null) so.put("burnLevel", sp.getParams().burnLevel);
            if (sp.isDespawning()) so.put("fading", true);
            if (sp.isDynamic()) so.put("temporary", true);
            if (me != null) so.put("distanceFromYouLY", Json.round1(Math.max(0f, ly(nearest))));
            streams.put(so);
        }
        o.put("slipstreams", streams);
        o.put("slipstreamNote", "known slipstreams in hyperspace; flowing along one multiplies speed (burn up to burnLevel) and costs far less fuel per LY; direction is from->to as the stream flows; the layout changes every few months, fading ones are about to vanish. Colonies reveal nearby streams");
        JSONArray ghosts = new JSONArray();
        if (pf != null && pf.isInHyperspace() && SensorGhostManager.getGhostManager() != null) {
            for (SectorEntityToken e : sector.getHyperspace().getAllEntities()) {
                SensorGhost g = SensorGhostManager.getGhostFor(e);
                if (g == null) continue;
                float d = Misc.getDistance(e, pf);
                if (d > pf.getMaxSensorRangeToDetect(e) * 1.5f && !e.isVisibleToPlayerFleet()) continue;
                JSONObject go = new JSONObject();
                go.put("type", g.getClass().getSimpleName().replace("Ghost", ""));
                go.put("distanceLY", Json.round1(ly(d)));
                go.put("burn", g.getCurrBurn() + "/" + g.getMaxBurn());
                Set<String> beh = new LinkedHashSet<String>();
                if (g.getScript() != null) for (GhostBehavior b : g.getScript()) beh.add(b.getClass().getSimpleName().replaceFirst("^GBI?", ""));
                if (!beh.isEmpty()) go.put("behaviors", new JSONArray(beh));
                ghosts.put(go);
            }
        }
        o.put("sensorGhosts", ghosts);
        o.put("sensorGhostNote", "sensor ghosts near the player in hyperspace; type is the game's class (Leviathan, Remora, Charger, Stormcaller, Guide, Racer, Echo, Minnow, Trickster, AbyssalDrifter, Ziggurat, Remnant, Ship...), behaviors are its current script steps (LeadPlayerTo = leads somewhere, Intercept = heads for you, RemoraDrain = drains your fleet when close, StormArea = makes storms, GenerateSlipstream = leaves a slipstream)");
        return o;
    }

    static JSONObject doctrine(SectorAPI sector) throws Exception {
        JSONObject o = new JSONObject();
        FactionDoctrineAPI d = sector.getPlayerFaction().getDoctrine();
        if (d != null) {
            JSONObject dd = new JSONObject();
            dd.put("warships", d.getWarships());
            dd.put("carriers", d.getCarriers());
            dd.put("phaseShips", d.getPhaseShips());
            dd.put("officerQuality", d.getOfficerQuality());
            dd.put("shipQuality", d.getShipQuality());
            dd.put("numShips", d.getNumShips());
            dd.put("shipSize", d.getShipSize());
            dd.put("aggression", d.getAggression());
            dd.put("note", "the player faction's doctrine (Command > Doctrine & Blueprints): how colony patrols and defense fleets are built from known blueprints; composition points sum to 7, quality and number trade against each other");
            o.put("doctrine", dd);
        }
        JSONArray fleets = new JSONArray();
        for (LocationAPI loc : allLocations(sector)) {
            for (CampaignFleetAPI f : loc.getFleets()) {
                if (f.isPlayerFleet() || f.getFaction() == null || !f.getFaction().isPlayerFaction()) continue;
                JSONObject fo = new JSONObject();
                fo.put("name", f.getFullName());
                Object type = f.getMemoryWithoutUpdate().get("$fleetType");
                if (type != null) fo.put("type", String.valueOf(type));
                fo.put("location", loc instanceof StarSystemAPI ? ((StarSystemAPI) loc).getBaseName() : "hyperspace");
                fo.put("fp", f.getFleetPoints());
                fo.put("ships", f.getFleetData().getNumMembers());
                if (f.getAI() != null && f.getAI().getCurrentAssignment() != null) fo.put("doing", String.valueOf(f.getAI().getCurrentAssignment().getActionText()));
                fleets.put(fo);
                if (fleets.length() >= 60) { Diag.note("HyperSection:145", "list cut at " + 60); break; }
            }
        }
        o.put("ownFleets", fleets);
        return o;
    }

    private static List<LocationAPI> allLocations(SectorAPI sector) {
        List<LocationAPI> l = new java.util.ArrayList<LocationAPI>(sector.getStarSystems());
        l.add(sector.getHyperspace());
        return l;
    }

    static JSONArray hostileBases(SectorAPI sector) throws Exception {
        JSONArray a = new JSONArray();
        Vector2f me = playerHyperLoc(sector);
        for (IntelInfoPlugin i : sector.getIntelManager().getIntel(PirateBaseIntel.class)) {
            PirateBaseIntel p = (PirateBaseIntel) i;
            if (p.isHidden() || p.isEnded()) continue;
            JSONObject o = base(p.getEntity(), p.getSystem(), me);
            o.put("kind", "pirate base");
            o.put("tier", String.valueOf(p.getTier()));
            o.put("raidFP", Math.round(p.getRaidFP()));
            if (p.getTarget() != null) o.put("raidingSystem", p.getTarget().getBaseName());
            if (p.getStabilityPenalty() > 0) o.put("stabilityPenaltyOnTargets", Json.round1(p.getStabilityPenalty()));
            if (p.getAccessibilityPenalty() > 0) o.put("accessibilityPenaltyOnTargets", Math.round(p.getAccessibilityPenalty() * 100f) + "%");
            if (p.getMarket() != null && Misc.getStationIndustry(p.getMarket()) != null) o.put("station", Misc.getStationIndustry(p.getMarket()).getCurrentName());
            a.put(o);
        }
        for (IntelInfoPlugin i : sector.getIntelManager().getIntel(LuddicPathBaseIntel.class)) {
            LuddicPathBaseIntel p = (LuddicPathBaseIntel) i;
            if (p.isHidden() || p.isEnded()) continue;
            JSONObject o = base(p.getEntity(), p.getSystem(), me);
            o.put("kind", "Luddic Path base");
            o.put("large", p.isLarge());
            if (p.getMarket() != null && Misc.getStationIndustry(p.getMarket()) != null) o.put("station", Misc.getStationIndustry(p.getMarket()).getCurrentName());
            a.put(o);
        }
        return a;
    }

    private static JSONObject base(SectorEntityToken e, StarSystemAPI sys, Vector2f me) throws Exception {
        JSONObject o = new JSONObject();
        if (e != null) o.put("name", e.getName());
        if (sys != null) {
            o.put("system", sys.getBaseName());
            if (me != null) o.put("distanceLY", Json.round1(ly(Misc.getDistance(me, sys.getLocation()))));
        }
        return o;
    }
}
