package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.CommoditySpecAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.campaign.listeners.CurrentLocationChangedListener;
import com.fs.starfarer.api.campaign.listeners.SurveyPlanetListener;
import com.fs.starfarer.api.loading.IndustrySpecAPI;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Hooks implements SurveyPlanetListener, CurrentLocationChangedListener {
    private static final long CHECK_MS = 1000;
    private static final int TOP = 3;
    private static final float GOOD_PRICE = 1.15f;
    private static final int GOOD_HAZARD = 150;
    private static final float LOW_SUPPLY_DAYS = 30f;
    private static final float LOW_FUEL = 0.4f;

    private static long lastCheck;
    private static Map<String, String> building;
    private static Object builtFor;
    private static Object dockedAt;
    private static JSONObject afterBattle;
    private static final List<String> entered = new ArrayList<String>();

    private static void show(String title, List<String> lines, float seconds) {
        if (lines.isEmpty()) return;
        Toast.show(Cfg.advisorName() + "  " + title, null, lines, null, seconds);
        for (String l : lines) Global.getSector().getCampaignUI().addMessage(l);
    }

    static void battleEnded(JSONObject battle) {
        afterBattle = battle;
    }

    static void check(SectorAPI sector) {
        long now = System.currentTimeMillis();
        if (now - lastCheck < CHECK_MS || sector.getPlayerFleet() == null) return;
        lastCheck = now;
        InteractionDialogAPI d = sector.getCampaignUI().getCurrentInteractionDialog();
        try {
            construction(sector, d == null);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        try {
            docked(sector, d);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        if (d != null) return;
        try {
            if (!entered.isEmpty()) {
                List<String> lines = new ArrayList<String>(entered);
                entered.clear();
                show("system", lines, 12f);
            }
            if (afterBattle != null) {
                JSONObject b = afterBattle;
                afterBattle = null;
                if (Cfg.on("sd_chk_after")) show("after the battle", battleLines(b), 14f);
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }

    private static void construction(SectorAPI sector, boolean mayShow) {
        if (!mayShow) return;
        Map<String, String> now = new HashMap<String, String>();
        List<String> done = new ArrayList<String>();
        boolean first = building == null || builtFor != sector;
        for (MarketAPI m : Misc.getPlayerMarkets(true)) {
            for (Industry ind : m.getIndustries()) {
                if (ind.isHidden() || "population".equals(ind.getId())) continue;
                String key = m.getId() + "|" + ind.getId();
                if (ind.isBuilding()) {
                    now.put(key, ind.getCurrentName());
                    continue;
                }
                boolean finished = !first && building.containsKey(key);
                if (!first && !finished) {
                    String from = ind.getSpec().getDowngrade();
                    finished = from != null && building.containsKey(m.getId() + "|" + from) && !m.hasIndustry(from);
                }
                if (finished) done.add(built(m, ind));
            }
        }
        building = now;
        builtFor = sector;
        if (!done.isEmpty() && Cfg.on("sd_chk_build")) show("construction", done, 14f);
    }

    private static String built(MarketAPI m, Industry ind) {
        String s = m.getName() + ": " + ind.getCurrentName() + " is ready";
        List<String> up = new ArrayList<String>();
        for (IndustrySpecAPI spec : Global.getSettings().getAllIndustrySpecs()) {
            if (!ind.getSpec().getId().equals(spec.getDowngrade()) || spec.hasTag("hidden")) continue;
            Industry next = m.instantiateIndustry(spec.getId());
            if (next != null && next.isAvailableToBuild() && (!ModSections.enabled("aotd_vok") || AotdSection.missingResearch(spec.getId(), m) == null)) {
                up.add(next.getCurrentName() + " (" + String.format(java.util.Locale.US, "%,d", Math.round(next.getBuildCost())) + ")");
            }
        }
        if (!up.isEmpty()) s += ". Can be upgraded to " + String.join(" or ", up);
        int free = Misc.getMaxIndustries(m) - Misc.getNumIndustries(m);
        if (free > 0) s += ". Free industry slots: " + free;
        return s;
    }

    private static void docked(SectorAPI sector, InteractionDialogAPI d) {
        SectorEntityToken t = d == null ? null : d.getInteractionTarget();
        MarketAPI m = t == null ? null : t.getMarket();
        if (m == null || m.isPlanetConditionMarketOnly() || m.getFaction().isHostileTo(sector.getPlayerFaction())) {
            if (d == null) dockedAt = null;
            return;
        }
        if (dockedAt == m) return;
        dockedAt = m;
        if (!Cfg.on("sd_chk_market")) return;
        CampaignFleetAPI pf = sector.getPlayerFleet();
        CargoAPI c = pf.getCargo();
        List<String> out = new ArrayList<String>();
        float perDay = pf.getLogistics().getTotalSuppliesPerDay();
        if (perDay > 0f && c.getSupplies() / perDay < LOW_SUPPLY_DAYS) out.add("Supplies for " + Math.round(c.getSupplies() / perDay) + " days: restock");
        if (c.getMaxFuel() > 0f && c.getFuel() < c.getMaxFuel() * LOW_FUEL) out.add("Fuel " + Math.round(c.getFuel()) + " of " + Math.round(c.getMaxFuel()) + ": refuel");
        List<Object[]> sell = new ArrayList<Object[]>();
        for (CargoStackAPI s : c.getStacksCopy()) {
            if (!s.isCommodityStack() || s.isSupplyStack() || s.isFuelStack() || s.isPersonnelStack()) continue;
            CommoditySpecAPI spec = s.getResourceIfResource();
            if (spec == null || spec.getBasePrice() <= 0f || spec.hasTag("nonecon") || m.isIllegal(spec.getId())) continue;
            double unit = m.getDemandPrice(spec.getId(), s.getSize(), true) / s.getSize();
            double gain = (unit - spec.getBasePrice()) * s.getSize();
            if (unit >= spec.getBasePrice() * GOOD_PRICE) sell.add(new Object[]{gain, spec.getName() + " x" + Math.round(s.getSize()) + " at " + Math.round(unit) + " (usually " + Math.round(spec.getBasePrice()) + ")"});
        }
        sell.sort((a, b) -> Double.compare((Double) b[0], (Double) a[0]));
        List<String> best = new ArrayList<String>();
        for (int i = 0; i < sell.size() && i < TOP; i++) best.add((String) sell.get(i)[1]);
        if (!best.isEmpty()) out.add("Good prices here, before tariff: " + String.join(", ", best));
        show("market", out, 12f);
    }

    private static List<String> battleLines(JSONObject b) {
        List<String> out = new ArrayList<String>();
        JSONArray own = b.optJSONArray("own");
        if (own == null || own.length() < 2) return out;
        List<JSONObject> l = new ArrayList<JSONObject>();
        for (int i = 0; i < own.length(); i++) if (own.optJSONObject(i) != null) l.add(own.optJSONObject(i));
        l.sort((x, y) -> Double.compare(damage(y), damage(x)));
        List<String> best = new ArrayList<String>(), hurt = new ArrayList<String>(), lost = new ArrayList<String>();
        for (JSONObject s : l) {
            String name = s.optString("name") + " (" + s.optString("hull") + ")";
            if (best.size() < TOP && damage(s) > 0) best.add(name + ", kills " + s.optInt("kills"));
            if (!"survived".equals(s.optString("fate"))) lost.add(name);
            else if (s.optInt("hull%End", 100) < 50 && s.optInt("kills") == 0) hurt.add(name + " " + s.optInt("hull%End") + "%");
        }
        out.add("Did the most: " + String.join("; ", best));
        if (!hurt.isEmpty()) out.add("Badly hurt without a kill, keep in reserve: " + String.join(", ", hurt));
        if (!lost.isEmpty()) out.add("Lost or disabled: " + String.join(", ", lost));
        return out;
    }

    private static double damage(JSONObject s) {
        JSONObject d = s.optJSONObject("dealt");
        return d == null ? 0 : d.optDouble("armor", 0) + d.optDouble("hull", 0) + d.optDouble("shield", 0) * 0.5;
    }

    @Override
    public void reportPlayerSurveyedPlanet(PlanetAPI p) {
        try {
            if (!Cfg.on("sd_chk_survey") || p.getMarket() == null) return;
            MarketAPI m = p.getMarket();
            List<String> good = new ArrayList<String>();
            boolean habitable = false;
            for (MarketConditionAPI c : m.getConditions()) {
                String id = c.getId();
                if ("habitable".equals(id)) habitable = true;
                if (id.contains("rich") || id.contains("ultrarich") || id.contains("abundant") || id.contains("plentiful") || id.contains("bountiful")) good.add(c.getName());
            }
            int hazard = Math.round(m.getHazardValue() * 100f);
            boolean facility = m.hasCondition(Route.FACILITY) && !m.getMemoryWithoutUpdate().getBoolean(Route.LOOTED);
            boolean ruins = Misc.hasRuins(m) && Misc.hasUnexploredRuins(m);
            List<String> out = new ArrayList<String>();
            out.add(p.getName() + ": hazard " + hazard + "%" + (habitable ? ", habitable" : "") + (good.isEmpty() ? "" : ", " + String.join(", ", good)));
            if (hazard <= GOOD_HAZARD && (habitable || good.size() > 1)) out.add("Worth considering for a colony");
            if (facility) out.add("Has an unlooted Pre-Collapse Facility");
            if (ruins) out.add("Has unexplored ruins");
            if (Route.offer(p, facility, ruins)) out.add("Added to your route as the next stop");
            show("survey", out, 12f);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }

    @Override
    public void reportCurrentLocationChanged(LocationAPI prev, LocationAPI curr) {
        try {
            entered.clear();
            if (!Cfg.on("sd_chk_system") || !(curr instanceof StarSystemAPI)) return;
            StarSystemAPI sys = (StarSystemAPI) curr;
            CampaignFleetAPI pf = Global.getSector().getPlayerFleet();
            List<String> facilities = new ArrayList<String>(), ruins = new ArrayList<String>();
            int unsurveyed = 0;
            for (PlanetAPI p : sys.getPlanets()) {
                MarketAPI m = p.getMarket();
                if (p.isStar() || m == null || !m.isPlanetConditionMarketOnly()) continue;
                if (m.getSurveyLevel() != MarketAPI.SurveyLevel.FULL) {
                    unsurveyed++;
                    continue;
                }
                if (m.hasCondition(Route.FACILITY) && !m.getMemoryWithoutUpdate().getBoolean(Route.LOOTED)) facilities.add(p.getName());
                if (Misc.hasRuins(m) && Misc.hasUnexploredRuins(m)) ruins.add(p.getName());
            }
            List<String> hostile = new ArrayList<String>();
            for (MarketAPI m : Global.getSector().getEconomy().getMarkets(sys)) {
                if (!m.isHidden() && m.getFaction().isHostileTo(pf.getFaction())) hostile.add(m.getName() + " (" + m.getFaction().getDisplayName() + ")");
            }
            List<String> out = new ArrayList<String>();
            if (!hostile.isEmpty()) out.add("Hostile colonies: " + String.join(", ", hostile));
            if (!facilities.isEmpty()) out.add("Unlooted Pre-Collapse Facility: " + String.join(", ", facilities));
            if (!ruins.isEmpty()) out.add("Unexplored ruins: " + String.join(", ", ruins));
            if (unsurveyed > 0) out.add("Planets without a full survey: " + unsurveyed);
            if (hostile.isEmpty() && facilities.isEmpty() && ruins.isEmpty()) return;
            entered.add(sys.getName());
            entered.addAll(out);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }
}
