package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.SpecialItemData;
import com.fs.starfarer.api.campaign.SpecialItemSpecAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.InstallableIndustryItemPlugin;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.SubmarketAPI;
import com.fs.starfarer.api.impl.campaign.econ.impl.InstallableItemEffect;
import com.fs.starfarer.api.impl.campaign.econ.impl.ItemEffectsRepo;
import com.fs.starfarer.api.loading.IndustrySpecAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class ItemFit {
    private static final int EFFECT_CHARS = 900;

    private ItemFit() {
    }

    static Map<String, SpecialItemData> owned() {
        Map<String, SpecialItemData> out = new LinkedHashMap<String, SpecialItemData>();
        List<CargoAPI> cargos = new ArrayList<CargoAPI>();
        cargos.add(Global.getSector().getPlayerFleet().getCargo());
        for (MarketAPI pm : Misc.getPlayerMarkets(true)) {
            SubmarketAPI st = pm.getSubmarket("storage");
            if (st != null && st.getCargoNullOk() != null) cargos.add(st.getCargo());
        }
        for (CargoAPI cargo : cargos) {
            for (CargoStackAPI s : cargo.getStacksCopy()) {
                SpecialItemData d = s.isSpecialStack() ? s.getSpecialDataIfSpecial() : null;
                if (d == null || targets(d).isEmpty()) continue;
                String key = d.getId() + "|" + d.getData();
                if (!out.containsKey(key)) out.put(key, d);
            }
        }
        return out;
    }

    private static List<IndustrySpecAPI> targets(SpecialItemData d) {
        List<IndustrySpecAPI> out = new ArrayList<IndustrySpecAPI>();
        try {
            SpecialItemSpecAPI spec = Global.getSettings().getSpecialItemSpec(d.getId());
            if (spec == null || spec.getParams() == null) return out;
            for (String p : spec.getParams().split(",")) {
                String id = p.trim();
                if (id.isEmpty()) continue;
                try {
                    IndustrySpecAPI is = Global.getSettings().getIndustrySpec(id);
                    if (is != null) out.add(is);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        return out;
    }

    private static String name(SpecialItemData d) {
        try {
            String n = Global.getSettings().getSpecialItemSpec(d.getId()).getName();
            if (d.getData() != null && !d.getData().isEmpty()) {
                String c = d.getData();
                try {
                    if (Global.getSettings().getCommoditySpec(c) != null) c = Global.getSettings().getCommoditySpec(c).getName();
                } catch (Throwable ignored) {
                }
                if (!n.contains(c)) n = n + " (" + c + ")";
            }
            return n;
        } catch (Throwable t) {
            return d.getId();
        }
    }

    private static Industry instance(MarketAPI m, IndustrySpecAPI is) {
        Industry ind = m.getIndustry(is.getId());
        if (ind != null) return ind;
        try {
            return is.getNewPluginInstance(m);
        } catch (Throwable t) { Diag.swallow(t);
            return null;
        }
    }

    private static JSONArray list(List<String> l) {
        JSONArray a = new JSONArray();
        if (l != null) for (String s : l) if (s != null && !s.trim().isEmpty()) a.put(s.trim());
        return a;
    }

    static JSONArray forMarket(MarketAPI m) throws Exception {
        JSONArray out = new JSONArray();
        for (SpecialItemData d : owned().values()) {
            InstallableItemEffect eff = ItemEffectsRepo.ITEM_EFFECTS.get(d.getId());
            JSONArray where = new JSONArray();
            for (IndustrySpecAPI is : targets(d)) {
                JSONObject t = new JSONObject();
                t.put("industry", is.getName());
                Industry built = m.getIndustry(is.getId());
                t.put("built", built != null);
                if (built != null && built.getSpecialItem() != null) t.put("installedNow", name(built.getSpecialItem()));
                if (built == null) {
                    try {
                        String r = ModSections.enabled("aotd_vok") ? AotdSection.missingResearch(is.getId(), m) : null;
                        if (r != null) t.put("aotdResearchNeeded", r);
                    } catch (Throwable ignored) { Diag.swallow(ignored);
                    }
                }
                Industry ind = instance(m, is);
                if (eff != null && ind != null) {
                    try {
                        t.put("requirements", list(eff.getRequirements(ind)));
                        JSONArray unmet = list(eff.getUnmetRequirements(ind));
                        t.put("unmetHere", unmet);
                        t.put("worksHere", unmet.length() == 0);
                    } catch (Throwable e) { Diag.swallow(e);
                    }
                } else if (eff == null) {
                    t.put("requirements", "mod item without a standard effect: check its tooltip in the game");
                }
                if (built != null) {
                    try {
                        t.put("industryAcceptsIt", built.wantsToUseSpecialItem(d));
                    } catch (Throwable ignored) { Diag.swallow(ignored);
                    }
                }
                where.put(t);
            }
            if (where.length() == 0) continue;
            JSONObject o = new JSONObject();
            o.put("item", name(d));
            o.put("installsIn", where);
            out.put(o);
        }
        return out;
    }

    static JSONObject catalog() throws Exception {
        JSONObject out = new JSONObject();
        out.put("note", "colony items the player owns (fleet cargo and storages): what each does, by the game's own tooltip. "
                + "Per-colony fit (requirements met or not, industry built or not) is colonies[].itemFit");
        List<MarketAPI> markets = Misc.getPlayerMarkets(true);
        MarketAPI any = markets.isEmpty() ? null : markets.get(0);
        JSONObject items = new JSONObject();
        for (final SpecialItemData d : owned().values()) {
            final InstallableItemEffect eff = ItemEffectsRepo.ITEM_EFFECTS.get(d.getId());
            JSONObject o = new JSONObject();
            JSONArray ins = new JSONArray();
            for (IndustrySpecAPI is : targets(d)) ins.put(is.getName());
            o.put("installsIn", ins);
            try {
                SpecialItemSpecAPI spec = Global.getSettings().getSpecialItemSpec(d.getId());
                o.put("lore", spec.getDescFirstPara());
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            if (eff != null && any != null && !targets(d).isEmpty()) {
                final Industry ind = instance(any, targets(d).get(0));
                if (ind != null) {
                    String t = UiText.render(new UiText.Painter() {
                        public void paint(TooltipMakerAPI tt) {
                            eff.addItemDescription(ind, tt, d, InstallableIndustryItemPlugin.InstallableItemDescriptionMode.MANAGE_ITEM_DIALOG_LIST);
                        }
                    });
                    if (t != null) o.put("effect", t.length() > EFFECT_CHARS ? t.substring(0, EFFECT_CHARS) : t);
                    try {
                        o.put("requirements", list(eff.getRequirements(ind)));
                    } catch (Throwable ignored) { Diag.swallow(ignored);
                    }
                }
            }
            items.put(name(d), o);
        }
        out.put("items", items);
        return out;
    }
}
