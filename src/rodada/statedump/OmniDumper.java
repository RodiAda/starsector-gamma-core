package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.util.Misc;
import org.apache.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONObject;

final class OmniDumper {
    static final String MARKETS_FILE = "claude_omni_markets.json";
    static final String BATTLE_FILE = "claude_omni_battle.json";
    private static final Logger LOG = Global.getLogger(OmniDumper.class);
    private static boolean battleWritten = false;

    private OmniDumper() {
    }

    static void dumpMarkets(SectorAPI sector) {
        if (!Store.due(MARKETS_FILE, 300f)) return;
        try {
            JSONObject root = header(sector);
            JSONArray a = new JSONArray();
            for (MarketAPI m : sector.getEconomy().getMarketsCopy()) {
                if (m.isHidden() || m.getPrimaryEntity() == null) continue;
                try {
                    JSONObject o = MarketSection.full(m, sector);
                    o.put("distanceLY", Json.round1(Misc.getDistanceLY(sector.getPlayerFleet().getLocationInHyperspace(), m.getPrimaryEntity().getLocationInHyperspace())));
                    o.put("hostile", m.getFaction().isHostileTo(sector.getPlayerFaction()));
                    Object susp = m.getMemoryWithoutUpdate().get(com.fs.starfarer.api.impl.campaign.ids.MemFlags.MEMORY_MARKET_SMUGGLING_SUSPICION_LEVEL);
                    if (susp != null) o.put("smugglingSuspicion", susp);
                    a.put(o);
                } catch (Throwable t) {
                    LOG.warn("Omni market failed: " + m.getId(), t);
                }
            }
            root.put("markets", a);
            try {
                root.put("bountyTargetsEverywhere", MoreSections.bountyTargets(sector, true));
            } catch (Throwable t) {
                LOG.warn("Omni bounty failed", t);
            }
            try {
                root.put("exploration", ExploreSection.explore(sector, true));
            } catch (Throwable t) {
                LOG.warn("Omni exploration failed", t);
            }
            try {
                root.put("missionObjectives", missionObjectives(sector));
            } catch (Throwable t) {
                LOG.warn("Omni mission objectives failed", t);
            }
            Store.write(MARKETS_FILE, root.toString(), false);
        } catch (Throwable t) {
            LOG.warn("Omni markets dump failed", t);
        }
    }

    static void dumpBattle(SectorAPI sector) {
        try {
            InteractionDialogAPI dialog = sector.getCampaignUI().getCurrentInteractionDialog();
            if (dialog == null) {
                battleWritten = false;
                return;
            }
            JSONObject root = header(sector);
            boolean any = false;
            if (dialog.getInteractionTarget() instanceof CampaignFleetAPI) {
                root.put("dialogFleetLoadouts", ShipSection.fleetSummary((CampaignFleetAPI) dialog.getInteractionTarget(), true));
                any = true;
            }
            JSONArray predicted = RecoverySection.predicted(sector);
            if (predicted != null) {
                root.put("recoveryPredicted", predicted);
                any = true;
            }
            if (!any && battleWritten) return;
            Store.write(BATTLE_FILE, root.toString(), false);
            battleWritten = any;
        } catch (Throwable t) {
            LOG.warn("Omni battle dump failed", t);
        }
    }

    private static JSONObject header(SectorAPI sector) throws Exception {
        JSONObject root = new JSONObject();
        root.put("player", sector.getPlayerPerson().getNameString());
        root.put("gameDate", sector.getClock().getDateString());
        root.put("dumpedAtMillis", System.currentTimeMillis());
        root.put("omniscient", "Contains information the player cannot see in game. Use only with the player's explicit permission.");
        return root;
    }

    static JSONArray missionObjectives(SectorAPI sector) throws Exception {
        JSONArray a = new JSONArray();
        java.util.List<com.fs.starfarer.api.campaign.LocationAPI> locs = new java.util.ArrayList<com.fs.starfarer.api.campaign.LocationAPI>(sector.getStarSystems());
        locs.add(sector.getHyperspace());
        for (com.fs.starfarer.api.campaign.LocationAPI loc : locs) {
            java.util.List<com.fs.starfarer.api.campaign.SectorEntityToken> ents = new java.util.ArrayList<com.fs.starfarer.api.campaign.SectorEntityToken>(loc.getAllEntities());
            for (com.fs.starfarer.api.campaign.SectorEntityToken e : ents) {
                try {
                    com.fs.starfarer.api.campaign.rules.MemoryAPI mem = e.getMemoryWithoutUpdate();
                    if (mem == null || !mem.getBoolean("$missionImportant")) continue;
                    if (e.getMarket() != null && !e.getMarket().isPlanetConditionMarketOnly()) continue;
                    JSONObject o = new JSONObject();
                    o.put("name", e.getName());
                    o.put("type", e instanceof CampaignFleetAPI ? "fleet" : (e.getCustomEntityType() != null ? e.getCustomEntityType() : e.getClass().getSimpleName()));
                    JSONArray reasons = new JSONArray();
                    for (String k : mem.getKeys()) {
                        if (k.startsWith("$missionImportant_")) reasons.put(k.substring("$missionImportant_".length()));
                        else if (mem.getBoolean(k) && k.matches("\\$[a-zA-Z]+_[A-Za-z]+") && !k.startsWith("$core_")) reasons.put(k);
                    }
                    o.put("missionFlags", reasons);
                    o.put("discoveredByPlayer", !e.isDiscoverable());
                    o.put("visibleNow", e.isVisibleToPlayerFleet());
                    if (loc.isHyperspace()) {
                        o.put("where", "hyperspace");
                        StarSystemNear near = nearestSystem(sector, e);
                        if (near != null) o.put("nearestSystem", near.name + ", " + near.ly + " LY");
                    } else {
                        com.fs.starfarer.api.campaign.StarSystemAPI sys = (com.fs.starfarer.api.campaign.StarSystemAPI) loc;
                        o.put("where", sys.getNameWithLowercaseType());
                        org.lwjgl.util.vector.Vector2f c = sys.getCenter() != null ? sys.getCenter().getLocation() : new org.lwjgl.util.vector.Vector2f();
                        float dx = e.getLocation().x - c.x, dy = e.getLocation().y - c.y;
                        o.put("distanceFromStar", Math.round(Math.hypot(dx, dy)));
                        o.put("clockFromStar", clock(dx, dy));
                        com.fs.starfarer.api.campaign.SectorEntityToken best = null;
                        float bd = Float.MAX_VALUE;
                        for (com.fs.starfarer.api.campaign.PlanetAPI pl : sys.getPlanets()) {
                            if (pl.isStar()) continue;
                            float d = Misc.getDistance(pl.getLocation(), e.getLocation());
                            if (d < bd) { bd = d; best = pl; }
                        }
                        if (best != null) {
                            o.put("nearestPlanet", best.getName() + " (" + Math.round(Math.hypot(best.getLocation().x - c.x, best.getLocation().y - c.y)) + " from star)");
                            o.put("distanceFromNearestPlanet", Math.round(bd));
                            o.put("clockFromNearestPlanet", clock(e.getLocation().x - best.getLocation().x, e.getLocation().y - best.getLocation().y));
                        }
                        if (e.getOrbitFocus() != null) {
                            com.fs.starfarer.api.campaign.SectorEntityToken f = e.getOrbitFocus();
                            o.put("orbits", f instanceof com.fs.starfarer.api.campaign.CampaignTerrainAPI ? ((com.fs.starfarer.api.campaign.CampaignTerrainAPI) f).getPlugin().getTerrainName() : f.getName());
                        }
                    }
                    CampaignFleetAPI pf = sector.getPlayerFleet();
                    if (pf != null && pf.getContainingLocation() == loc) {
                        o.put("distanceFromPlayer", Math.round(Misc.getDistance(pf.getLocation(), e.getLocation())));
                        o.put("clockFromPlayer", clock(e.getLocation().x - pf.getLocation().x, e.getLocation().y - pf.getLocation().y));
                    }
                    a.put(o);
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
            }
        }
        return a;
    }

    private static final class StarSystemNear {
        String name;
        float ly;
    }

    private static StarSystemNear nearestSystem(SectorAPI sector, com.fs.starfarer.api.campaign.SectorEntityToken e) {
        com.fs.starfarer.api.campaign.StarSystemAPI s = Json.nearestSystem(sector, e.getLocation());
        if (s == null) return null;
        StarSystemNear n = new StarSystemNear();
        n.name = s.getNameWithLowercaseType();
        n.ly = Math.round(Misc.getDistanceLY(s.getLocation(), e.getLocation()) * 10f) / 10f;
        return n;
    }

    static String clock(float dx, float dy) {
        double ang = Math.toDegrees(Math.atan2(dx, dy));
        if (ang < 0) ang += 360;
        int h = (int) Math.round(ang / 30.0) % 12;
        return (h == 0 ? 12 : h) + " o'clock (up = 12)";
    }
}
