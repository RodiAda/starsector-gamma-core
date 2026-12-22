package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.loading.HullModSpecAPI;
import org.apache.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONObject;


final class RefDumper {
    static final String HULLMODS_FILE = "claude_ref_hullmods.json";
    static final String SKILLS_FILE = "claude_ref_skills.json";
    private static final Logger LOG = Global.getLogger(RefDumper.class);
    private static final HullSize[] SIZES = {HullSize.FRIGATE, HullSize.DESTROYER, HullSize.CRUISER, HullSize.CAPITAL_SHIP};
    private static final String[] SIZE_NAMES = {"frigate", "destroyer", "cruiser", "capital"};

    private RefDumper() {
    }

    static void dumpHullmods() {
        try {
            JSONArray a = new JSONArray();
            for (HullModSpecAPI s : Global.getSettings().getAllHullModSpecs()) {
                if (s.isHiddenEverywhere()) continue;
                JSONObject o = new JSONObject();
                o.put("name", s.getDisplayName());
                o.put("id", s.getId());
                o.put("alwaysUnlocked", s.isAlwaysUnlocked());
                o.put("hidden", s.isHidden());
                o.put("dmod", s.hasTag("dmod"));
                JSONObject cost = new JSONObject();
                for (int i = 0; i < SIZES.length; i++) cost.put(SIZE_NAMES[i], s.getCostFor(SIZES[i]));
                o.put("op", cost);
                o.put("tags", new JSONArray(s.getTags()));
                o.put("uiTags", new JSONArray(s.getUITags()));
                o.put("manufacturer", s.getManufacturer());
                o.put("tier", s.getTier());
                o.put("rarity", s.getRarity());
                o.put("baseValue", Math.round(s.getBaseValue()));
                o.put("description", describe(s, false));
                o.put("sModEffect", describe(s, true));
                if (!s.isHidden()) {
                    final HullModSpecAPI spec = s;
                    String tip = UiText.render(new UiText.Painter() {
                        public void paint(com.fs.starfarer.api.ui.TooltipMakerAPI t) throws Exception {
                            com.fs.starfarer.api.combat.HullModEffect eff = spec.getEffect();
                            if (eff != null) eff.addPostDescriptionSection(t, com.fs.starfarer.api.combat.ShipAPI.HullSize.CRUISER, null, 500f, true);
                        }
                    });
                    if (tip != null) o.put("tooltip", tip);
                }
                a.put(o);
            }
            JSONObject root = new JSONObject();
            root.put("dumpedAtMillis", System.currentTimeMillis());
            root.put("hullmods", a);
            Store.write(HULLMODS_FILE, root.toString(), true);
        } catch (Throwable t) {
            LOG.warn("Hullmod reference failed", t);
        }
    }

    static void dumpSkills() {
        try {
            com.fs.starfarer.api.characters.MutableCharacterStatsAPI stats = Global.getSector().getPlayerStats();
            JSONArray a = new JSONArray();
            for (String id : Global.getSettings().getSortedSkillIds()) {
                com.fs.starfarer.api.characters.SkillSpecAPI sk = Global.getSettings().getSkillSpec(id);
                if (sk == null || sk.isAptitudeEffect() || sk.getName() == null || sk.getName().trim().isEmpty()) continue;
                if (sk.hasTag("npc_only") || "Debug".equals(sk.getName())) continue;
                JSONObject o = new JSONObject();
                o.put("name", sk.getName());
                o.put("id", id);
                o.put("aptitude", sk.getGoverningAptitudeName());
                o.put("tier", sk.getTier());
                o.put("admin", sk.isAdminSkill());
                o.put("combatOfficer", sk.isCombatOfficerSkill());
                o.put("tags", new JSONArray(sk.getTags()));
                if (ModSections.enabled("second_in_command") && !sk.isAdminSkill() && !"combat".equals(sk.getGoverningAptitudeId())
                        && java.util.Arrays.asList("leadership", "technology", "industry").contains(sk.getGoverningAptitudeId()))
                    o.put("availability", "not obtainable with Second-in-Command: neither the player nor officers can take it; similar effects come from executive officer aptitudes");
                o.put("author", sk.getAuthor());
                o.put("description", sk.getDescription());
                String base = PlayerExtras.effectText(sk, stats, 1f);
                String elite = PlayerExtras.effectText(sk, stats, 2f);
                o.put("effects", base);
                if (elite != null && !elite.equals(base)) o.put("eliteEffects", elite);
                a.put(o);
            }
            JSONObject root = new JSONObject();
            root.put("dumpedAtMillis", System.currentTimeMillis());
            root.put("skills", a);
            Store.write(SKILLS_FILE, root.toString(), true);
        } catch (Throwable t) {
            LOG.warn("Skill reference failed", t);
        }
    }

    private static Object describe(HullModSpecAPI s, boolean smod) throws Exception {
        String[] texts = new String[SIZES.length];
        boolean same = true;
        for (int i = 0; i < SIZES.length; i++) {
            try {
                texts[i] = smod ? s.getSModDescription(SIZES[i]) : s.getDescription(SIZES[i]);
            } catch (NullPointerException t) {
                texts[i] = smod ? null : s.getDescriptionFormat();
            } catch (Throwable t) { Diag.swallow(t);
                texts[i] = null;
            }
            if (texts[i] != null && texts[i].trim().isEmpty()) texts[i] = null;
            if (i > 0 && !java.util.Objects.equals(texts[i], texts[0])) same = false;
        }
        if (same) return texts[0] == null ? JSONObject.NULL : texts[0];
        JSONObject o = new JSONObject();
        for (int i = 0; i < SIZES.length; i++) o.put(SIZE_NAMES[i], texts[i] == null ? JSONObject.NULL : texts[i]);
        return o;
    }
}
