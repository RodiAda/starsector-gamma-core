package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.CommoditySpecAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.characters.CustomSkillDescription;
import com.fs.starfarer.api.characters.LevelBasedEffect;
import com.fs.starfarer.api.characters.MutableCharacterStatsAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.characters.SkillSpecAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class PlayerExtras {
    private PlayerExtras() {
    }

    static JSONObject abilityTexts(SectorAPI sector) throws Exception {
        JSONObject o = new JSONObject();
        for (final com.fs.starfarer.api.characters.AbilityPlugin ab : sector.getPlayerFleet().getAbilities().values()) {
            try {
                if (!ab.hasTooltip()) continue;
                String t = UiText.render(new UiText.Painter() {
                    public void paint(TooltipMakerAPI tt) {
                        ab.createTooltip(tt, true);
                    }
                });
                if (t != null) o.put(ab.getSpec().getName(), t);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        return o;
    }

    static JSONObject skillTexts(SectorAPI sector) throws Exception {
        Map<String, Object[]> wanted = new LinkedHashMap<String, Object[]>();
        collect(sector.getPlayerStats(), "player", wanted);
        for (com.fs.starfarer.api.characters.OfficerDataAPI od : sector.getPlayerFleet().getFleetData().getOfficersCopy()) {
            PersonAPI p = od.getPerson();
            if (p != null) collect(p.getStats(), p.getNameString(), wanted);
        }
        JSONObject o = new JSONObject();
        for (Map.Entry<String, Object[]> e : wanted.entrySet()) {
            final SkillSpecAPI sk = Global.getSettings().getSkillSpec(e.getKey());
            final MutableCharacterStatsAPI stats = (MutableCharacterStatsAPI) e.getValue()[0];
            float level = (Float) e.getValue()[1];
            JSONObject so = new JSONObject();
            so.put("takenBy", e.getValue()[2]);
            so.put("elite", level >= 2f);
            so.put("effects", effectText(sk, stats, level));
            o.put(sk.getName(), so);
        }
        return o;
    }

    static String effectText(final SkillSpecAPI sk, final MutableCharacterStatsAPI stats, float level) {
        StringBuilder sb = new StringBuilder();
        for (SkillSpecAPI.SkillEffectSpecAPI ef : sk.getEffectsAPI()) {
            try {
                if (ef.getRequiredSkillLevel() > level) continue;
                com.fs.starfarer.api.characters.SkillEffectType type = ef.getType();
                if (type == com.fs.starfarer.api.characters.SkillEffectType.DESCRIPTION) {
                    com.fs.starfarer.api.characters.DescriptionSkillEffect de = ef.getAsDescriptionEffect();
                    String d = de == null ? null : de.getString();
                    if (d != null && !d.isEmpty()) sb.append(d).append('\n');
                    continue;
                }
                if (type == com.fs.starfarer.api.characters.SkillEffectType.HULLMOD_UNLOCK || type == com.fs.starfarer.api.characters.SkillEffectType.ABILITY_UNLOCK || ef.getEffectClass() == null) continue;
                LevelBasedEffect lb = ef.getAsLevelBasedEffect();
                if (lb == null) continue;
                if (lb instanceof CustomSkillDescription && ((CustomSkillDescription) lb).hasCustomDescription()) {
                    final CustomSkillDescription cs = (CustomSkillDescription) lb;
                    String t = UiText.render(new UiText.Painter() {
                        public void paint(TooltipMakerAPI tt) {
                            cs.createCustomDescription(stats, sk, tt, 600f);
                        }
                    });
                    if (t != null) sb.append(t).append('\n');
                } else {
                    String d = lb.getEffectDescription(level);
                    if (d != null && !d.isEmpty()) sb.append(d).append('\n');
                }
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        if (sb.length() == 0 && sk.getDescription() != null) sb.append(sk.getDescription());
        return sb.toString().trim();
    }

    private static void collect(MutableCharacterStatsAPI s, String who, Map<String, Object[]> out) {
        for (MutableCharacterStatsAPI.SkillLevelAPI sl : s.getSkillsCopy()) {
            if (sl.getLevel() <= 0 || sl.getSkill() == null || sl.getSkill().isAptitudeEffect() || "Debug".equals(sl.getSkill().getName())) continue;
            String id = sl.getSkill().getId();
            Object[] cur = out.get(id);
            if (cur == null) out.put(id, new Object[]{s, sl.getLevel(), who});
            else out.put(id, new Object[]{cur[0], Math.max((Float) cur[1], sl.getLevel()), cur[2] + ", " + who});
        }
    }

    static JSONObject storyPoints(SectorAPI sector) throws Exception {
        MutableCharacterStatsAPI st = sector.getPlayerStats();
        JSONObject o = new JSONObject();
        o.put("storyPoints", st.getStoryPoints());
        o.put("bonusXpPool", st.getBonusXp());
        JSONArray smods = new JSONArray();
        for (FleetMemberAPI m : sector.getPlayerFleet().getFleetData().getMembersListCopy()) {
            try {
                int max = Misc.getMaxPermanentMods(m, st);
                int cur = Misc.getCurrSpecialMods(m.getVariant());
                if (cur < max) smods.put(m.getShipName() + " (" + m.getHullSpec().getHullName() + "): " + cur + "/" + max + " s-mods");
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        o.put("shipsWithFreeSModSlots", smods);
        JSONArray improve = new JSONArray();
        for (MarketAPI mk : Misc.getPlayerMarkets(true)) {
            for (Industry ind : mk.getIndustries()) {
                if (!ind.isHidden() && ind.canImprove() && !ind.isImproved()) improve.put(mk.getName() + ": " + ind.getCurrentName());
            }
        }
        o.put("industriesImprovable", improve);
        o.put("otherUses", "build a hullmod in as an s-mod (refit, gives bonus XP back), recover a ship that is not free to recover, improve an industry, some dialog options and Nex/AoTD actions; spending on s-mods and improvements returns part as bonus XP");
        return o;
    }

    static JSONObject remotePrices(SectorAPI sector) throws Exception {
        if (!sector.getIntelManager().isPlayerInRangeOfCommRelay()) {
            JSONObject o = new JSONObject();
            o.put("inCommRelayRange", false);
            o.put("note", "Remote prices are visible in game only inside comm relay range; use catalog for markets seen in person.");
            return o;
        }
        CampaignFleetAPI pf = sector.getPlayerFleet();
        JSONObject o = new JSONObject();
        o.put("inCommRelayRange", true);
        JSONObject byCommodity = new JSONObject();
        for (CommoditySpecAPI c : Global.getSettings().getAllCommoditySpecs()) {
            if (c.isNonEcon() || c.isMeta() || c.isPersonnel() && !"crew".equals(c.getId()) && !"marines".equals(c.getId())) continue;
            List<JSONObject> buy = new ArrayList<JSONObject>();
            List<JSONObject> sell = new ArrayList<JSONObject>();
            for (MarketAPI m : sector.getEconomy().getMarketsCopy()) {
                if (m.isHidden() || m.getPrimaryEntity() == null || m.isPlayerOwned()) continue;
                com.fs.starfarer.api.campaign.econ.CommodityOnMarketAPI cm = m.getCommodityData(c.getId());
                if (cm == null) continue;
                float dist = Misc.getDistanceLY(pf.getLocationInHyperspace(), m.getPrimaryEntity().getLocationInHyperspace());
                int avail = Math.round(cm.getStockpile());
                if (avail > 0) {
                    JSONObject b = new JSONObject();
                    b.put("market", m.getName());
                    b.put("faction", m.getFaction().getDisplayName());
                    b.put("price", Math.round(m.getSupplyPrice(c.getId(), 1, true)));
                    b.put("stockApprox", avail);
                    b.put("distanceLY", Json.round1(dist));
                    if (m.getFaction().isHostileTo(com.fs.starfarer.api.impl.campaign.ids.Factions.PLAYER)) b.put("hostile", true);
                    buy.add(b);
                }
                if (cm.getMaxDemand() > 0 || cm.getDeficitQuantity() > 0) {
                    JSONObject s = new JSONObject();
                    s.put("market", m.getName());
                    s.put("faction", m.getFaction().getDisplayName());
                    s.put("price", Math.round(m.getDemandPrice(c.getId(), 1, true)));
                    s.put("distanceLY", Json.round1(dist));
                    if (cm.getDeficitQuantity() > 0) s.put("deficit", Math.round(cm.getDeficitQuantity()));
                    if (m.getFaction().isHostileTo(com.fs.starfarer.api.impl.campaign.ids.Factions.PLAYER)) s.put("hostile", true);
                    sell.add(s);
                }
            }
            java.util.Collections.sort(buy, new java.util.Comparator<JSONObject>() {
                public int compare(JSONObject a, JSONObject b) {
                    return a.optInt("price") - b.optInt("price");
                }
            });
            java.util.Collections.sort(sell, new java.util.Comparator<JSONObject>() {
                public int compare(JSONObject a, JSONObject b) {
                    return b.optInt("price") - a.optInt("price");
                }
            });
            JSONObject co = new JSONObject();
            co.put("cheapestToBuy", new JSONArray(buy.subList(0, Math.min(6, buy.size()))));
            co.put("bestToSell", new JSONArray(sell.subList(0, Math.min(6, sell.size()))));
            byCommodity.put(c.getName(), co);
        }
        o.put("commodities", byCommodity);
        return o;
    }
}
