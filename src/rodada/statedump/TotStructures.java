package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.kaysaar.aotd.tot.misc.AoTDToolboxMisc;
import data.kaysaar.aotd.tot.stablestructures.AoTDStableStructureImpl;
import data.kaysaar.aotd.tot.stablestructures.AoTDStableStructureSpec;
import data.kaysaar.aotd.tot.stablestructures.AoTDStableStructureSpecManager;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

final class TotStructures {
    private TotStructures() {
    }

    static JSONArray systems() throws Exception {
        Set<StarSystemAPI> systems = new LinkedHashSet<StarSystemAPI>();
        if (Global.getSector().getPlayerFleet().getContainingLocation() instanceof StarSystemAPI) systems.add((StarSystemAPI) Global.getSector().getPlayerFleet().getContainingLocation());
        for (MarketAPI m : Misc.getPlayerMarkets(true)) if (m.getStarSystem() != null) systems.add(m.getStarSystem());
        JSONArray a = new JSONArray();
        for (StarSystemAPI s : systems) {
            try {
                a.put(system(s));
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        return a;
    }

    private static JSONObject system(final StarSystemAPI s) throws Exception {
        final FactionAPI pf = Global.getSector().getPlayerFaction();
        JSONObject o = new JSONObject();
        o.put("system", s.getName());
        try {
            o.put("structureSlots", AoTDToolboxMisc.getUsedSystemStructureSlots(s) + " used of " + Math.round(AoTDToolboxMisc.getSystemStructureCapacityStat(s).getModifiedValue()));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        JSONArray built = new JSONArray();
        for (SectorEntityToken e : AoTDToolboxMisc.getSystemStructureEntities(s)) {
            JSONObject b = new JSONObject();
            Object impl = e.getMemoryWithoutUpdate().get(AoTDStableStructureSpecManager.memKeyInEntities);
            if (impl instanceof AoTDStableStructureImpl) {
                AoTDStableStructureImpl im = (AoTDStableStructureImpl) impl;
                b.put("name", im.getName());
                b.put("owner", e.getFaction().getDisplayName());
                if (im.isBuilding() || im.isUpgrading()) b.put("construction", im.getBuildOrUpgradeProgressText() + ", " + im.getBuildOrUpgradeDaysText());
                if (im.isDisrupted()) b.put("disrupted", true);
                JSONArray up = new JSONArray();
                for (AoTDStableStructureSpec u : AoTDStableStructureSpecManager.getUpgradeChildren(im.getSpec().getId())) {
                    JSONObject uo = option(u, s, pf, true);
                    if (uo != null) up.put(uo);
                }
                if (up.length() > 0) b.put("upgrades", up);
            } else {
                b.put("name", e.getName());
                b.put("owner", e.getFaction().getDisplayName());
            }
            built.put(b);
        }
        o.put("built", built);
        JSONArray opts = new JSONArray();
        for (AoTDStableStructureSpec sp : AoTDStableStructureSpecManager.getAllBaseStructures()) {
            JSONObject op = option(sp, s, pf, false);
            if (op != null) opts.put(op);
        }
        o.put("canBuildOrShown", opts);
        o.put("spaceframeModules", spaceframeSource());
        o.put("howTo", "Command tab > Domain > Star Systems & Colonies: pick the system, choose a free structure slot or an existing structure to upgrade. Construction materials (Spaceframe Modules) are drawn each month from your faction's production capacity through trade contracts, not from fleet cargo. A second relay/buoy/array of the same kind in one system does not add its effect again.");
        return o;
    }

    private static JSONObject option(AoTDStableStructureSpec sp, final StarSystemAPI s, final FactionAPI pf, boolean upgrade) throws Exception {
        final AoTDStableStructureImpl im = sp.getImplClassInstance();
        if (im == null) return null;
        boolean ok = true;
        try {
            ok = im.isAvailableToBuild(s, pf);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        if (!upgrade && !ok && !im.showWhenUnavailable(s, pf)) return null;
        JSONObject o = new JSONObject();
        o.put("name", im.getName());
        o.put("available", ok);
        if (!ok) {
            try {
                o.put("reason", im.getUnavailableReason(s, pf));
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        o.put("credits", Math.round(im.getBuildCostCredits()));
        o.put("days", sp.getDaysToBuild());
        JSONObject res = new JSONObject();
        CargoAPI fleet = Global.getSector().getPlayerFleet().getCargo();
        for (Map.Entry<String, Integer> r : im.getBuildCostResources().entrySet()) {
            String name = r.getKey();
            try {
                name = Global.getSettings().getCommoditySpec(r.getKey()).getName();
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            float have = 0f;
            try {
                for (MarketAPI m : AoTDStableStructureImpl.getSystemStorageMarkets(s)) {
                    CargoAPI st = Misc.getStorageCargo(m);
                    if (st != null) have += st.getCommodityQuantity(r.getKey());
                    CargoAPI lc = Misc.getLocalResourcesCargo(m);
                    if (lc != null) have += lc.getCommodityQuantity(r.getKey());
                }
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            res.put(name, r.getValue() + " (in system storage " + Math.round(have) + ", in fleet " + Math.round(fleet.getCommodityQuantity(r.getKey())) + ")");
        }
        o.put("resources", res);
        String t = UiText.render(new UiText.Painter() {
            public void paint(TooltipMakerAPI tt) {
                im.createTooltip(tt, AoTDStableStructureImpl.AoTDStableStructureTooltipMode.BUILDING_MENU, s, pf);
            }
        });
        if (t != null) o.put("tooltip", t);
        return o;
    }

    static String spaceframeSource() {
        int foundries = 0;
        for (com.fs.starfarer.api.campaign.econ.MarketAPI m : com.fs.starfarer.api.util.Misc.getPlayerMarkets(true)) {
            com.fs.starfarer.api.campaign.econ.Industry ind = m.getIndustry("aotd_spaceframe_foundry");
            if (ind != null && ind.isFunctional()) foundries++;
        }
        String unlock = null;
        if (ModSections.enabled("aotd_vok")) {
            try {
                unlock = AotdSection.missingResearch("aotd_spaceframe_foundry", null);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        if (foundries > 0) return "made by your " + foundries + " Spaceframe Foundry; construction proceeds while their output covers the monthly installments";
        return "your faction makes none: they come only from a Spaceframe Foundry (an industry" + (unlock != null ? ", unlocked by AoTD research " + unlock : "")
                + "). Until one runs, every structure contract stalls at 0% and is cancelled after its allowed missed months. Fleet cargo is not used";
    }
}
