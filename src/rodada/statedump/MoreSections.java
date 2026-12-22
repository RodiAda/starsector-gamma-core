package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FactionProductionAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.intel.PersonBountyIntel;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

final class MoreSections {
    private MoreSections() {
    }

    static JSONArray bountyTargets(SectorAPI sector, boolean omni) throws Exception {
        CampaignFleetAPI pf = sector.getPlayerFleet();
        JSONArray a = new JSONArray();
        for (IntelInfoPlugin i : sector.getIntelManager().getIntel(PersonBountyIntel.class)) {
            PersonBountyIntel b = (PersonBountyIntel) i;
            if (b.isEnded() || b.isEnding()) continue;
            CampaignFleetAPI f = b.getFleet();
            if (f == null || !f.isAlive()) continue;
            boolean visible = f.getContainingLocation() == pf.getContainingLocation() && f.isVisibleToPlayerFleet();
            if (!omni && !visible) continue;
            JSONObject o = new JSONObject();
            o.put("target", b.getPerson() == null ? "?" : b.getPerson().getNameString());
            o.put("fleet", f.getFullName());
            o.put("fleetPoints", f.getFleetPoints());
            o.put("visibleNow", visible);
            o.put("location", f.getContainingLocation() == null ? "?" : f.getContainingLocation().getName());
            if (f.getContainingLocation() == pf.getContainingLocation()) o.put("distance", Math.round(Misc.getDistance(pf, f)));
            else o.put("distanceLY", Json.round1(Misc.getDistanceLY(pf.getLocationInHyperspace(), f.getLocationInHyperspace())));
            if (f.getCurrentAssignment() != null && f.getCurrentAssignment().getActionText() != null) o.put("doing", f.getCurrentAssignment().getActionText());
            a.put(o);
        }
        return a;
    }

    static JSONArray savedVariants(SectorAPI sector) throws Exception {
        JSONArray a = new JSONArray();
        Set<String> seen = new HashSet<String>();
        for (FleetMemberAPI m : sector.getPlayerFleet().getFleetData().getMembersListCopy()) {
            String hullId = m.getHullSpec().getBaseHullId();
            if (!seen.add(hullId)) continue;
            java.util.List<ShipVariantAPI> vs = sector.getAutofitVariants().getTargetVariants(hullId);
            if (vs == null || vs.isEmpty()) continue;
            JSONObject o = new JSONObject();
            o.put("hull", m.getHullSpec().getHullName());
            JSONArray list = new JSONArray();
            for (ShipVariantAPI v : vs) {
                if (v == null) continue;
                JSONObject vo = new JSONObject();
                vo.put("name", v.getDisplayName());
                JSONArray w = new JSONArray();
                for (String slot : v.getNonBuiltInWeaponSlots()) {
                    String wid = v.getWeaponId(slot);
                    if (wid != null && Global.getSettings().getWeaponSpec(wid) != null) w.put(Global.getSettings().getWeaponSpec(wid).getWeaponName());
                }
                vo.put("weapons", w);
                JSONArray hm = new JSONArray();
                for (String id : v.getNonBuiltInHullmods()) hm.put(Json.hullModName(id));
                vo.put("hullmods", hm);
                vo.put("vents", v.getNumFluxVents());
                vo.put("caps", v.getNumFluxCapacitors());
                list.put(vo);
            }
            o.put("variants", list);
            a.put(o);
        }
        return a;
    }

    static JSONObject production(SectorAPI sector) throws Exception {
        FactionProductionAPI p = sector.getPlayerFaction().getProduction();
        if (p == null) return null;
        JSONObject o = new JSONObject();
        o.put("monthlyCapacity", p.getMonthlyProductionCapacity());
        o.put("totalCurrentCost", p.getTotalCurrentCost());
        o.put("accrued", p.getAccruedProduction());
        if (p.getGatheringPoint() != null) o.put("deliveredTo", p.getGatheringPoint().getName());
        JSONArray q = new JSONArray();
        for (FactionProductionAPI.ItemInProductionAPI it : p.getCurrent()) {
            String name = it.getSpecId();
            if (it.getShipSpec() != null) name = it.getShipSpec().getHullName();
            else if (it.getWeaponSpec() != null) name = it.getWeaponSpec().getWeaponName();
            else if (it.getWingSpec() != null) name = it.getWingSpec().getWingName();
            q.put(it.getQuantity() + "x " + name + " (" + it.getType() + ", " + it.getBaseCost() + " each)");
        }
        o.put("queue", q);
        return o;
    }

    static JSONArray terrainAt(com.fs.starfarer.api.campaign.CampaignFleetAPI pf) throws Exception {
        JSONArray a = new JSONArray();
        for (com.fs.starfarer.api.campaign.CampaignTerrainAPI t : pf.getContainingLocation().getTerrainCopy()) {
            try {
                com.fs.starfarer.api.campaign.CampaignTerrainPlugin p = t.getPlugin();
                if (p != null && p.containsEntity(pf)) {
                    String n = p.getTerrainName();
                    if (n != null && !n.isEmpty()) a.put(n);
                }
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        return a;
    }

    static JSONObject terrainAlong(org.lwjgl.util.vector.Vector2f from, org.lwjgl.util.vector.Vector2f to) throws Exception {
        com.fs.starfarer.api.campaign.LocationAPI hyper = com.fs.starfarer.api.Global.getSector().getHyperspace();
        float ly = com.fs.starfarer.api.util.Misc.getDistanceLY(from, to);
        int n = Math.max(2, Math.min(80, Math.round(ly / 0.25f)));
        java.util.Map<String, Integer> hits = new java.util.TreeMap<String, Integer>();
        for (int i = 0; i <= n; i++) {
            float f = i / (float) n;
            org.lwjgl.util.vector.Vector2f p = new org.lwjgl.util.vector.Vector2f(from.x + (to.x - from.x) * f, from.y + (to.y - from.y) * f);
            for (com.fs.starfarer.api.campaign.CampaignTerrainAPI t : hyper.getTerrainCopy()) {
                try {
                    com.fs.starfarer.api.campaign.CampaignTerrainPlugin pl = t.getPlugin();
                    if (pl == null || !pl.containsPoint(p, 0f)) continue;
                    String name = pl.getTerrainName();
                    if (pl instanceof com.fs.starfarer.api.impl.campaign.terrain.HyperspaceTerrainPlugin) {
                        com.fs.starfarer.api.impl.campaign.terrain.HyperspaceTerrainPlugin h = (com.fs.starfarer.api.impl.campaign.terrain.HyperspaceTerrainPlugin) pl;
                        name = "deep hyperspace (clouds)";
                        try {
                            com.fs.starfarer.api.impl.campaign.terrain.HyperspaceTerrainPlugin.CellStateTracker c = h.getCellAt(p, 0f);
                            if (c != null && c.isStorming()) name = "hyperspace storm";
                            else if (c != null && c.isSignaling()) name = "storm forming";
                        } catch (Throwable ignored) { Diag.swallow(ignored);
                        }
                    }
                    if (name == null || name.isEmpty()) continue;
                    Integer c = hits.get(name);
                    hits.put(name, c == null ? 1 : c + 1);
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
            }
        }
        JSONObject o = new JSONObject();
        o.put("samples", n + 1);
        o.put("sampleStepLY", Json.round1(ly / n));
        JSONObject h = new JSONObject();
        for (java.util.Map.Entry<String, Integer> e : hits.entrySet()) h.put(e.getKey(), Math.round(100f * e.getValue() / (n + 1)) + "% of the line");
        o.put("terrain", h);
        return o;
    }

    static JSONObject raid(com.fs.starfarer.api.campaign.SectorAPI sector) throws Exception {
        com.fs.starfarer.api.campaign.econ.MarketAPI m = MarketSection.currentMarket(sector);
        if (m == null || m.isPlayerOwned()) return null;
        com.fs.starfarer.api.campaign.CampaignFleetAPI pf = sector.getPlayerFleet();
        float att = com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MarketCMD.getRaidStr(pf);
        float def = com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MarketCMD.getDefenderStr(m);
        JSONObject o = new JSONObject();
        o.put("market", m.getName());
        o.put("yourRaidStrength", Math.round(att));
        o.put("defenderStrength", Math.round(def));
        o.put("raidEffectiveness%", Math.round(100f * com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MarketCMD.getRaidEffectiveness(m, att)));
        o.put("marines", pf.getCargo().getMarines());
        o.put("note", "Same formulas as the raid screen (MarketCMD). Effectiveness decides how much a raid takes; marine losses grow with defender strength. A raid makes the owner hostile. Nexerelin invasions use their own ground battle with these defenses as a baseline.");
        return o;
    }

    static JSONObject restoration(com.fs.starfarer.api.campaign.SectorAPI sector) throws Exception {
        boolean sms = Global.getSettings().getModManager().isModEnabled("shipmasterysystem");
        float have = sector.getPlayerFleet().getCargo().getCommodityQuantity("parts");
        JSONArray a = new JSONArray();
        for (com.fs.starfarer.api.fleet.FleetMemberAPI m : sector.getPlayerFleet().getFleetData().getMembersListCopy()) {
            int d = com.fs.starfarer.api.impl.campaign.DModManager.getNumDMods(m.getVariant());
            if (d <= 0) continue;
            JSONObject o = new JSONObject();
            o.put("ship", m.getShipName() + " (" + m.getHullSpec().getHullName() + ")");
            o.put("dmods", d);
            int ppd = m.getHullSpec().getPartsPerDmod();
            o.put("partsPerDMod", ppd);
            JSONObject plain = new JSONObject();
            for (int n = 1; n <= d; n++) plain.put(String.valueOf(n), parts(n, ppd, false));
            o.put("refitRestorePartsN", plain);
            if (sms) {
                JSONObject better = new JSONObject();
                for (int n = 1; n <= d; n++) better.put(String.valueOf(n), parts(n, ppd, true));
                o.put("improvedRestorePartsN", better);
                try {
                    int lvl = shipmastery.ShipMastery.getPlayerMasteryLevel(m.getHullSpec());
                    int need = shipmastery.util.MasteryUtils.UNLOCK_SELECTIVE_RESTORATION_LEVEL;
                    o.put("masteryLevel", lvl);
                    o.put("improvedRestoreUnlocked", lvl >= Math.min(need, shipmastery.ShipMastery.getMaxMasteryLevel(m.getHullSpec())));
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
            }
            a.put(o);
        }
        JSONObject o = new JSONObject();
        o.put("domainGradePartsInCargo", Math.round(have));
        o.put("ships", a);
        o.put("note", "D-mods are removed for Domain-grade Parts from fleet cargo, not credits. refitRestorePartsN: the game's own restoration in the refit screen, N x partsPerDMod, no discount."
                + (sms ? " improvedRestorePartsN: Ship Mastery 'Improved Restoration' from the Mastery panel (Q in refit), N x partsPerDMod x (1 - min(0.4, 0.08 x N)) rounded up; only when improvedRestoreUnlocked (hull mastery level high enough), otherwise only the refit price applies." : "") + "\n");
        return o;
    }

    private static int parts(int n, int ppd, boolean sms) {
        if (!sms) return n * ppd;
        return (int) Math.ceil(n * ppd * (1f - Math.min(0.4f, 0.08f * n)));
    }
}
