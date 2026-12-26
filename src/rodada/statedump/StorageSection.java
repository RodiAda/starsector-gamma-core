package rodada.statedump;

import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.SubmarketAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

final class StorageSection {
    static final class Place {
        final String label;
        final MarketAPI market;
        final CargoAPI cargo;
        final boolean building;

        Place(String label, MarketAPI market, CargoAPI cargo, boolean building) {
            this.label = label;
            this.market = market;
            this.cargo = cargo;
            this.building = building;
        }

        boolean empty() {
            return cargo.getStacksCopy().isEmpty() && members(cargo).isEmpty();
        }
    }

    private StorageSection() {
    }

    static List<Place> places(SectorAPI sector) {
        List<Place> out = new ArrayList<Place>();
        Set<MarketAPI> seen = Collections.newSetFromMap(new IdentityHashMap<MarketAPI, Boolean>());
        for (MarketAPI m : sector.getEconomy().getMarketsCopy()) if (seen.add(m)) add(out, m);
        for (LocationAPI loc : sector.getAllLocations()) {
            for (SectorEntityToken e : loc.getAllEntities()) {
                MarketAPI m = e.getMarket();
                if (m != null && m.getSubmarket("storage") != null && seen.add(m)) add(out, m);
            }
        }
        return out;
    }

    private static void add(List<Place> out, MarketAPI m) {
        try {
            CargoAPI main = Misc.getStorageCargo(m);
            if (main != null) out.add(new Place(m.getName(), m, main, false));
            if (!m.isPlayerOwned()) return;
            for (SubmarketAPI s : m.getSubmarketsCopy()) {
                if (s.getSpecId() == null || ColonyDetail.VANILLA_SUBMARKETS.contains(s.getSpecId())) continue;
                if (s.getPlugin() == null || !s.getPlugin().isFreeTransfer() || s.getCargoNullOk() == null) continue;
                out.add(new Place(m.getName() + " (" + s.getNameOneLine() + ")", m, s.getCargoNullOk(), true));
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }

    private static List<FleetMemberAPI> members(CargoAPI c) {
        return c.getMothballedShips() == null ? new ArrayList<FleetMemberAPI>() : c.getMothballedShips().getMembersListCopy();
    }

    static String whereIsShip(SectorAPI sector, String memberId) {
        for (Place p : places(sector)) {
            for (FleetMemberAPI fm : members(p.cargo)) if (memberId.equals(fm.getId())) return p.label;
        }
        return null;
    }

    static JSONArray dump(SectorAPI sector) throws Exception {
        JSONArray a = new JSONArray();
        for (Place p : places(sector)) {
            if (p.empty()) continue;
            MarketAPI m = p.market;
            JSONObject o = new JSONObject();
            o.put("market", p.label);
            if (p.building) o.put("note", "this building's own storage: open its tab at " + m.getName() + ", it is not in the Storage tab");
            o.put("system", m.getStarSystem() == null ? "hyperspace" : m.getStarSystem().getName());
            o.put("faction", m.getFaction().getDisplayName());
            if (m.getPrimaryEntity() != null) o.put("distanceLY", Json.round1(Misc.getDistanceLY(sector.getPlayerFleet().getLocationInHyperspace(), m.getPrimaryEntity().getLocationInHyperspace())));
            if (!p.building) {
                try {
                    int fee = Misc.getStorageCostPerMonth(m);
                    if (fee > 0 && !m.isPlayerOwned()) o.put("storageFeePerMonth", fee);
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
            }
            o.put("items", Json.stacks(p.cargo, 2000));
            float value = 0f;
            for (CargoStackAPI st : p.cargo.getStacksCopy()) value += st.getBaseValuePerUnit() * st.getSize();
            o.put("itemsBaseValue", Math.round(value));
            JSONArray ships = new JSONArray();
            for (FleetMemberAPI fm : members(p.cargo)) {
                try {
                    ships.put(ColonyPlanner.shipLine(fm));
                } catch (Throwable t) { Diag.swallow(t);
                    ships.put(new JSONObject().put("ship", fm.getHullSpec().getHullName() + " \"" + fm.getShipName() + "\""));
                }
            }
            if (ships.length() > 0) o.put("ships", ships);
            a.put(o);
        }
        for (MarketAPI m : Misc.getPlayerMarkets(true)) {
            CargoAPI lc = Misc.getLocalResourcesCargo(m);
            if (lc == null || lc.getStacksCopy().isEmpty()) continue;
            JSONObject o = new JSONObject();
            o.put("market", m.getName() + " (colony stockpiles: local resources usable for construction and defense)");
            o.put("items", Json.stacks(lc, 2000));
            a.put(o);
        }
        return a;
    }
}
