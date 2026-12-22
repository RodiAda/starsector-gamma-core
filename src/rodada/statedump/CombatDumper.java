package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatFleetManagerAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import org.apache.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

public class CombatDumper extends BaseEveryFrameCombatPlugin {
    static final String FILE_NAME = "claude_combat.json";
    static final String OMNI_FILE_NAME = "claude_omni_combat.json";
    private static final Logger LOG = Global.getLogger(CombatDumper.class);
    private static final float INTERVAL = 1f;
    private float since = INTERVAL;
    private boolean errorLogged = false;
    private boolean finalWritten = false;
    private static CombatStats stats;

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || Global.getCurrentState() != com.fs.starfarer.api.GameState.COMBAT) return;
        if (engine.isMission() && !engine.isSimulation() && Global.getSector() == null) return;
        try {
            if (stats == null || !stats.isFor(engine)) stats = new CombatStats(engine);
            stats.advance();
            stats.saveIfOver();
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        since += Math.max(amount, 1f / 60f);
        boolean over = engine.isCombatOver();
        if (since < INTERVAL && !(over && !finalWritten)) return;
        since = 0f;
        if (over) finalWritten = true;
        try {
            if (over || Store.due(FILE_NAME, 2f)) {
                Store.write(FILE_NAME, build(engine).toString(), over);
            }
            if (over || Store.due(OMNI_FILE_NAME, 10f)) {
                Store.write(OMNI_FILE_NAME, buildOmni(engine).toString(), over);
            }
            errorLogged = false;
        } catch (Throwable t) {
            if (!errorLogged) LOG.error("Combat dump failed", t);
            errorLogged = true;
        }
    }

    private static JSONObject build(CombatEngineAPI engine) throws Exception {
        JSONObject root = new JSONObject();
        root.put("dumpedAtMillis", System.currentTimeMillis());
        root.put("elapsedSeconds", Math.round(engine.getTotalElapsedTime(false)));
        root.put("paused", engine.isPaused());
        root.put("simulation", engine.isSimulation());
        root.put("over", engine.isCombatOver());
        JSONArray own = new JSONArray();
        JSONArray enemy = new JSONArray();
        int hidden = 0;
        for (ShipAPI s : engine.getShips()) {
            if (s.isFighter() || s.isDrone() || s.isStationModule() || !s.isAlive() || s.isHulk()) continue;
            if (s.getOwner() == 0) {
                own.put(ship(engine, s, true));
            } else if (s.getOwner() == 1) {
                if (engine.getFogOfWar(0).isVisible(s)) enemy.put(ship(engine, s, false));
                else hidden++;
            }
        }
        root.put("own", own);
        try {
            JSONArray flags = new JSONArray();
            for (String k : engine.getCustomData().keySet()) {
                if (k != null && (k.startsWith("$") || k.contains("_")) && flags.length() < 40) flags.put(k);
            }
            if (flags.length() > 0) root.put("battleFlags", flags);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        root.put("enemyVisible", enemy);
        root.put("enemyHiddenCount", hidden);
        root.put("ownSide", side(engine.getFleetManager(0), true));
        root.put("enemySide", side(engine.getFleetManager(1), false));
        try {
            if (stats != null && stats.isFor(engine)) root.put("damageStats", stats.summary());
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        return root;
    }

    private static JSONObject buildOmni(CombatEngineAPI engine) throws Exception {
        JSONObject root = new JSONObject();
        root.put("dumpedAtMillis", System.currentTimeMillis());
        root.put("omniscient", "Only what claude_combat.json does not show: enemy ships hidden by fog of war and the enemy reserves. Use only with the player's explicit permission.");
        JSONArray enemy = new JSONArray();
        for (ShipAPI s : engine.getShips()) {
            if (s.isFighter() || s.isDrone() || s.isStationModule() || !s.isAlive() || s.isHulk()) continue;
            if (s.getOwner() == 1 && !engine.getFogOfWar(0).isVisible(s)) enemy.put(ship(engine, s, false));
        }
        root.put("enemyHiddenByFog", enemy);
        CombatFleetManagerAPI fm = engine.getFleetManager(1);
        if (fm != null) root.put("enemyReserves", names(fm.getReservesCopy()));
        return root;
    }

    private static JSONObject side(CombatFleetManagerAPI fm, boolean withReserves) throws Exception {
        JSONObject o = new JSONObject();
        if (fm == null) return o;
        o.put("deployed", fm.getDeployedCopy().size());
        o.put("disabled", names(fm.getDisabledCopy()));
        o.put("destroyed", names(fm.getDestroyedCopy()));
        o.put("retreated", names(fm.getRetreatedCopy()));
        if (withReserves) o.put("reserves", names(fm.getReservesCopy()));
        try {
            o.put("fullRetreat", fm.getTaskManager(false).isInFullRetreat());
            o.put("commandPointsLeft", fm.getTaskManager(false).getCommandPointsLeft());
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        return o;
    }

    private static JSONArray names(List<FleetMemberAPI> list) {
        JSONArray a = new JSONArray();
        for (FleetMemberAPI m : list) {
            if (m.isFighterWing()) continue;
            a.put(m.getHullSpec().getHullName() + (m.getShipName() != null ? " \"" + m.getShipName() + "\"" : ""));
        }
        return a;
    }

    private static JSONObject ship(CombatEngineAPI engine, ShipAPI s, boolean own) throws Exception {
        JSONObject o = new JSONObject();
        o.put("hull", s.getHullSpec().getHullName());
        if (s.getName() != null) o.put("name", s.getName());
        o.put("size", s.getHullSize().name());
        o.put("hull%", Math.round(100f * s.getHitpoints() / Math.max(1f, s.getMaxHitpoints())));
        o.put("armor%", Math.round(100f * armorFraction(s)));
        o.put("flux%", Math.round(100f * s.getFluxTracker().getFluxLevel()));
        o.put("hardFlux%", Math.round(100f * s.getFluxTracker().getHardFlux() / Math.max(1f, s.getFluxTracker().getMaxFlux())));
        if (s.getFluxTracker().isOverloaded()) o.put("overloaded", true);
        if (s.getFluxTracker().isVenting()) o.put("venting", true);
        o.put("cr%", Math.round(100f * s.getCurrentCR()));
        if (s.losesCRDuringCombat()) o.put("peakTimeLeftSec", Math.round(Math.max(0f, s.getPeakTimeRemaining())));
        if (s.getShield() != null) o.put("shieldOn", s.getShield().isOn());
        if (s.getSystem() != null) {
            String st = s.getSystem().isActive() ? "active" : s.getSystem().isCoolingDown() ? "cooldown " + Math.round(s.getSystem().getCooldownRemaining()) + "s" : "ready";
            o.put("system", s.getSystem().getDisplayName() + ": " + st);
        }
        if (s.isRetreating()) o.put("retreating", true);
        try {
            JSONArray sp = specialModifiers(s);
            if (sp.length() > 0) o.put("specialModifiers", sp);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        if (s.getCaptain() != null && !s.getCaptain().isDefault()) o.put("captain", s.getCaptain().isPlayer() ? "PLAYER" : s.getCaptain().getNameString());
        if (own) {
            try {
                CombatFleetManagerAPI.AssignmentInfo a = engine.getFleetManager(0).getTaskManager(false).getAssignmentFor(s);
                if (a != null) o.put("order", a.getType().name());
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        return o;
    }

    private static float armorFraction(ShipAPI s) {
        float[][] g = s.getArmorGrid().getGrid();
        float max = s.getArmorGrid().getMaxArmorInCell();
        if (g == null || max <= 0f) return 0f;
        float sum = 0f;
        int n = 0;
        for (float[] row : g) for (float v : row) {
            sum += v;
            n++;
        }
        return n == 0 ? 0f : sum / (n * max);
    }

    private static void collect(java.util.Map<String, Object> m, String name, Object stat) {
        if (stat instanceof com.fs.starfarer.api.combat.MutableStat) {
            com.fs.starfarer.api.combat.MutableStat ms = (com.fs.starfarer.api.combat.MutableStat) stat;
            put(m, name, "x", ms.getMultMods());
            put(m, name, "%", ms.getPercentMods());
            put(m, name, "+", ms.getFlatMods());
        } else if (stat instanceof com.fs.starfarer.api.combat.StatBonus) {
            com.fs.starfarer.api.combat.StatBonus sb = (com.fs.starfarer.api.combat.StatBonus) stat;
            put(m, name, "x", sb.getMultBonuses());
            put(m, name, "%", sb.getPercentBonuses());
            put(m, name, "+", sb.getFlatBonuses());
        }
    }

    private static void put(java.util.Map<String, Object> m, String name, String kind,
                            java.util.Map<String, com.fs.starfarer.api.combat.MutableStat.StatMod> mods) {
        if (mods == null) return;
        for (java.util.Map.Entry<String, com.fs.starfarer.api.combat.MutableStat.StatMod> e : mods.entrySet()) {
            m.put(name + "|" + e.getKey(), kind + e.getValue().value);
        }
    }

    private static JSONArray specialModifiers(ShipAPI s) throws Exception {
        java.util.Set<String> known = new java.util.HashSet<String>();
        if (s.getVariant() != null) for (String h : s.getVariant().getHullMods()) known.add(h.toLowerCase());
        for (String id : Global.getSettings().getSortedSkillIds()) known.add(id.toLowerCase());
        com.fs.starfarer.api.combat.MutableShipStatsAPI st = s.getMutableStats();
        java.util.Map<String, Object> all = new java.util.LinkedHashMap<String, Object>();
        collect(all, "hullDamageTaken", st.getHullDamageTakenMult());
        collect(all, "armorDamageTaken", st.getArmorDamageTakenMult());
        collect(all, "shieldDamageTaken", st.getShieldDamageTakenMult());
        collect(all, "maxSpeed", st.getMaxSpeed());
        collect(all, "ballisticDamage", st.getBallisticWeaponDamageMult());
        collect(all, "energyDamage", st.getEnergyWeaponDamageMult());
        collect(all, "missileDamage", st.getMissileWeaponDamageMult());
        collect(all, "ballisticRange", st.getBallisticWeaponRangeBonus());
        collect(all, "energyRange", st.getEnergyWeaponRangeBonus());
        collect(all, "weaponMalfunction", st.getWeaponMalfunctionChance());
        collect(all, "criticalMalfunction", st.getCriticalMalfunctionChance());
        collect(all, "fluxDissipation", st.getFluxDissipation());
        collect(all, "timeMult", st.getTimeMult());
        collect(all, "fighterRefitTime", st.getFighterRefitTimeMult());
        JSONArray out = new JSONArray();
        for (java.util.Map.Entry<String, Object> e : all.entrySet()) {
            String[] parts = e.getKey().split("\\|", 2);
            String lid = parts[1].toLowerCase();
            boolean skip = lid.contains("officer") || lid.contains("doctrine") || lid.contains("cr_effect") || lid.contains("_skill");
            for (String k : known) if (!skip && lid.startsWith(k)) skip = true;
            if (skip || out.length() >= 30) continue;
            out.put(parts[0] + " " + parts[1] + " " + e.getValue());
        }
        if (s.isDefenseDisabled()) out.put("shield/phase disabled");
        if (s.getSystem() != null && s.getSystem().isOutOfAmmo() == false && s.isShipSystemDisabled()) out.put("ship system disabled");
        return out;
    }
}
