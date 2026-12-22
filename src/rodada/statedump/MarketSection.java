package rodada.statedump;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.CommodityOnMarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.SubmarketAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;

final class MarketSection {
    private static final float NEAR_RANGE = 800f;

    private MarketSection() {
    }

    static MarketAPI currentMarket(SectorAPI sector) {
        CampaignFleetAPI pf = sector.getPlayerFleet();
        InteractionDialogAPI dialog = sector.getCampaignUI().getCurrentInteractionDialog();
        if (dialog != null && dialog.getInteractionTarget() != null) {
            MarketAPI m = dialog.getInteractionTarget().getMarket();
            if (m != null && !m.isPlanetConditionMarketOnly()) return m;
        }
        MarketAPI best = null;
        float bestDist = NEAR_RANGE;
        for (SectorEntityToken e : pf.getContainingLocation().getAllEntities()) {
            MarketAPI m = e.getMarket();
            if (m == null || m.isPlanetConditionMarketOnly() || m.getPrimaryEntity() != e) continue;
            float d = Misc.getDistance(pf, e) - e.getRadius();
            if (d < bestDist) {
                bestDist = d;
                best = m;
            }
        }
        return best;
    }

    static JSONObject market(SectorAPI sector) throws Exception {
        MarketAPI m = currentMarket(sector);
        if (m == null) return null;
        return full(m, sector);
    }

    static JSONObject full(MarketAPI m, SectorAPI sector) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", m.getId());
        o.put("name", m.getName());
        o.put("faction", m.getFaction().getDisplayName());
        o.put("system", m.getStarSystem() == null ? "hyperspace" : m.getStarSystem().getName());
        o.put("size", m.getSize());
        o.put("stability", Json.round1(m.getStabilityValue()));
        o.put("freePort", m.isFreePort());
        o.put("commodities", commodities(m));
        o.put("submarkets", submarkets(m));
        try {
            o.put("sellOwnShipsApprox", sellOwnShips(m));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        o.put("forHire", forHire(m));
        return o;
    }

    static JSONArray commodities(MarketAPI m) throws Exception {
        JSONArray commodities = new JSONArray();
        for (CommodityOnMarketAPI c : m.getAllCommodities()) {
            if (c.isNonEcon() || c.getCommodity().isMeta()) continue;
            JSONObject co = new JSONObject();
            String id = c.getId();
            co.put("id", id);
            co.put("name", c.getCommodity().getName());
            co.put("available", c.getAvailable());
            if (c.getExcessQuantity() > 0) co.put("excess", c.getExcessQuantity());
            if (c.getDeficitQuantity() > 0) co.put("deficit", c.getDeficitQuantity());
            co.put("buyPrice", Math.round(m.getSupplyPrice(id, 1, true)));
            co.put("sellPrice", Math.round(m.getDemandPrice(id, 1, true)));
            co.put("buy100Total", Math.round(m.getSupplyPrice(id, 100, true)));
            co.put("sell100Total", Math.round(m.getDemandPrice(id, 100, true)));
            co.put("basePrice", Math.round(c.getCommodity().getBasePrice()));
            if (m.isIllegal(c)) co.put("illegal", true);
            commodities.put(co);
        }
        return commodities;
    }

    static JSONArray submarkets(MarketAPI m) throws Exception {
        JSONArray subs = new JSONArray();
        for (SubmarketAPI s : m.getSubmarketsCopy()) {
            if (s.getPlugin() != null && s.getPlugin().isHidden()) continue;
            JSONObject so = new JSONObject();
            so.put("name", s.getNameOneLine());
            so.put("id", s.getSpecId());
            so.put("tariff%", Math.round(s.getTariff() * 100f));
            if (s.getPlugin() != null && s.getPlugin().isBlackMarket()) so.put("blackMarket", true);
            if (s.getCargoNullOk() != null) {
                so.put("stock", Json.stacks(s.getCargo(), 1000));
                JSONArray ships = new JSONArray();
                for (FleetMemberAPI fm : s.getCargo().getMothballedShips().getMembersListCopy()) {
                    JSONObject sh = new JSONObject();
                    sh.put("hull", fm.getHullSpec().getHullName());
                    sh.put("variant", fm.getVariant().getDisplayName());
                    sh.put("size", fm.getHullSpec().getHullSize().name());
                    sh.put("priceApprox", Math.round(fm.getBaseBuyValue() * (1f + s.getTariff())));
                    sh.put("dp", Math.round(fm.getDeploymentPointsCost()));
        try {
            sh.put("strength", Math.round(com.fs.starfarer.api.util.Misc.getMemberStrength(fm) * 10f) / 10f);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
                    try {
                        JSONObject lo = ShipSection.loadout(fm);
                        lo.remove("slots");
                        sh.put("loadout", lo);
                    } catch (Throwable ignored) { Diag.swallow(ignored);
                    }
                    try {
                        sh.put("stats", ShipSection.stats(fm));
                    } catch (Throwable ignored) { Diag.swallow(ignored);
                    }
                    ships.put(sh);
                }
                if (ships.length() > 0) so.put("ships", ships);
            } else {
                so.put("stock", "not generated yet");
            }
            subs.put(so);
        }
        return subs;
    }

    static JSONArray sellOwnShips(MarketAPI m) throws Exception {
        JSONArray a = new JSONArray();
        for (FleetMemberAPI fm : com.fs.starfarer.api.Global.getSector().getPlayerFleet().getFleetData().getMembersListCopy()) {
            if (fm.isFlagship()) continue;
            String best = null;
            long bestPrice = -1;
            for (SubmarketAPI s : m.getSubmarketsCopy()) {
                if (s.getPlugin() == null || s.getPlugin().isHidden() || s.getPlugin().isFreeTransfer()) continue;
                if (!s.getPlugin().isOpenMarket() && !s.getPlugin().isBlackMarket() && !s.getPlugin().isMilitaryMarket()) continue;
                long price = Math.round(fm.getBaseSellValue() * (1f - s.getTariff()));
                if (price > bestPrice) {
                    bestPrice = price;
                    best = s.getNameOneLine();
                }
            }
            if (best != null) a.put(fm.getShipName() + " (" + fm.getHullSpec().getHullName() + "): ~" + bestPrice + " cr at " + best);
        }
        return a;
    }

    static JSONArray forHire(MarketAPI m) throws Exception {
        JSONArray a = new JSONArray();
        for (PersonAPI p : m.getPeopleCopy()) {
            if (!p.getMemoryWithoutUpdate().getBoolean("$ome_hireable")) continue;
            JSONObject o = new JSONObject();
            boolean admin = p.getMemoryWithoutUpdate().getBoolean("$ome_isAdmin");
            o.put("kind", admin ? "administrator" : "officer");
            o.put("name", p.getNameString());
            o.put("level", p.getStats().getLevel());
            if (!admin && p.getPersonalityAPI() != null) o.put("personality", p.getPersonalityAPI().getDisplayName());
            if (admin) o.put("tier", p.getMemoryWithoutUpdate().get("$ome_adminTier"));
            o.put("hiringCost", String.valueOf(p.getMemoryWithoutUpdate().get("$ome_hiringBonus")));
            o.put("salaryPerMonth", String.valueOf(p.getMemoryWithoutUpdate().get("$ome_salary")));
            o.put("skills", Json.skills(p.getStats()));
            a.put(o);
        }
        return a;
    }
}
