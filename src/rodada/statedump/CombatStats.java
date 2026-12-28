package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.listeners.ApplyDamageResultAPI;
import com.fs.starfarer.api.combat.listeners.DamageListener;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

final class CombatStats implements DamageListener {
    static final String BATTLES_FILE = "claude_battles.json";
    private static final int KEEP = 10;

    private final CombatEngineAPI engine;
    private final Set<ShipAPI> hooked = Collections.newSetFromMap(new IdentityHashMap<ShipAPI, Boolean>());
    private final Set<ShipAPI> dead = Collections.newSetFromMap(new IdentityHashMap<ShipAPI, Boolean>());
    private final Map<ShipAPI, Rec> recs = new LinkedHashMap<ShipAPI, Rec>();
    private final Map<ShipAPI, ShipAPI> lastHitBy = new IdentityHashMap<ShipAPI, ShipAPI>();
    private boolean saved;

    private static final class Rec {
        float shieldDealt, armorDealt, hullDealt, empDealt, fighterDealt;
        float shieldTaken, armorTaken, hullTaken;
        int kills;
        final StringBuilder killed = new StringBuilder();
        float firstSeen = -1f;
        float hullAtStart = -1f;
    }

    CombatStats(CombatEngineAPI engine) {
        this.engine = engine;
    }

    boolean isFor(CombatEngineAPI e) {
        return e == engine;
    }

    private static ShipAPI owner(Object source) {
        ShipAPI s = null;
        if (source instanceof ShipAPI) s = (ShipAPI) source;
        else if (source instanceof DamagingProjectileAPI) s = ((DamagingProjectileAPI) source).getSource();
        else if (source instanceof BeamAPI) s = ((BeamAPI) source).getSource();
        if (s != null && s.isFighter() && s.getWing() != null && s.getWing().getSourceShip() != null) s = s.getWing().getSourceShip();
        if (s != null && s.isStationModule() && s.getParentStation() != null) s = s.getParentStation();
        return s;
    }

    private Rec rec(ShipAPI s) {
        Rec r = recs.get(s);
        if (r == null) {
            r = new Rec();
            recs.put(s, r);
        }
        return r;
    }

    private static boolean tracked(ShipAPI s) {
        return s != null && !s.isFighter() && !s.isDrone() && s.getFleetMember() != null;
    }

    @Override
    public void reportDamageApplied(Object source, CombatEntityAPI target, ApplyDamageResultAPI result) {
        try {
            if (!(target instanceof ShipAPI) || result == null) return;
            ShipAPI t = (ShipAPI) target;
            ShipAPI a = owner(source);
            ShipAPI tt = t.isStationModule() && t.getParentStation() != null ? t.getParentStation() : t;
            if (tracked(a) && a.getOwner() != tt.getOwner()) {
                Rec r = rec(a);
                if (t.isFighter()) r.fighterDealt += result.getDamageToHull() + result.getTotalDamageToArmor() + result.getDamageToShields();
                else {
                    r.shieldDealt += result.getDamageToShields();
                    r.armorDealt += result.getTotalDamageToArmor();
                    r.hullDealt += result.getDamageToHull();
                    r.empDealt += result.getEmpDamage();
                }
            }
            if (tracked(tt) && !t.isFighter()) {
                Rec r = rec(tt);
                r.shieldTaken += result.getDamageToShields();
                r.armorTaken += result.getTotalDamageToArmor();
                r.hullTaken += result.getDamageToHull();
                if (tracked(a) && a.getOwner() != tt.getOwner()) lastHitBy.put(tt, a);
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }

    void advance() {
        float time = engine.getTotalElapsedTime(false);
        for (ShipAPI s : engine.getShips()) {
            if (!tracked(s)) continue;
            if (hooked.add(s)) {
                try {
                    s.addListener(this);
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
                Rec r = rec(s);
                r.firstSeen = time;
                r.hullAtStart = s.getHitpoints() / Math.max(1f, s.getMaxHitpoints());
            }
            if ((s.isHulk() || !s.isAlive()) && dead.add(s)) {
                ShipAPI k = lastHitBy.get(s);
                if (k != null) {
                    Rec r = rec(k);
                    r.kills++;
                    if (r.killed.length() > 0) r.killed.append(", ");
                    r.killed.append(s.getHullSpec().getHullName());
                }
            }
        }
    }

    JSONObject summary() throws Exception {
        JSONObject root = new JSONObject();
        float time = engine.getTotalElapsedTime(false);
        root.put("seconds", Math.round(time));
        JSONArray own = new JSONArray(), enemy = new JSONArray();
        float[] ownT = new float[4], enT = new float[4];
        for (Map.Entry<ShipAPI, Rec> e : recs.entrySet()) {
            ShipAPI s = e.getKey();
            Rec r = e.getValue();
            if (s.getOwner() == 1 && !engine.getFogOfWar(0).isVisible(s) && !s.isHulk() && r.hullTaken + r.armorTaken + r.shieldTaken <= 0f) continue;
            JSONObject o = new JSONObject();
            o.put("hull", s.getHullSpec().getHullName());
            if (s.getName() != null) o.put("name", s.getName());
            if (s.getCaptain() != null && !s.getCaptain().isDefault()) {
                o.put("captain", s.getCaptain().getNameString());
                if (s.getOwner() == 0) {
                    o.put("captainId", s.getCaptain().getId());
                    try {
                        o.put("captainLevel", s.getCaptain().getStats().getLevel());
                        if (s.getCaptain().getPersonalityAPI() != null) o.put("personality", s.getCaptain().getPersonalityAPI().getDisplayName());
                    } catch (Throwable ignored) { Diag.swallow(ignored);
                    }
                }
            }
            if (s.getOwner() == 0 && s.getFleetMember() != null) {
                o.put("memberId", s.getFleetMember().getId());
                try {
                    o.put("build", build(s.getVariant()));
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
            }
            if (s.getFleetMember() != null) o.put("dp", Math.round(s.getFleetMember().getDeploymentPointsCost()));
            o.put("dealt", new JSONObject().put("shield", Math.round(r.shieldDealt)).put("armor", Math.round(r.armorDealt))
                    .put("hull", Math.round(r.hullDealt)).put("emp", Math.round(r.empDealt)).put("toFighters", Math.round(r.fighterDealt)));
            o.put("taken", new JSONObject().put("shield", Math.round(r.shieldTaken)).put("armor", Math.round(r.armorTaken)).put("hull", Math.round(r.hullTaken)));
            o.put("kills", r.kills);
            if (r.killed.length() > 0) o.put("killed", r.killed.toString());
            if (r.firstSeen >= 0) o.put("deployedSeconds", Math.round(time - r.firstSeen));
            o.put("hull%End", Math.round(100f * s.getHitpoints() / Math.max(1f, s.getMaxHitpoints())));
            if (s.getOwner() == 0) o.put("cr%End", Math.round(100f * s.getCurrentCR()));
            String fate = s.isHulk() || !s.isAlive() ? "destroyed or disabled" : !engine.isEntityInPlay(s) ? "retreated" : "survived";
            o.put("fate", fate);
            float total = r.armorDealt + r.hullDealt;
            float dp = s.getFleetMember() == null ? 0f : s.getFleetMember().getDeploymentPointsCost();
            if (dp > 0) o.put("armorHullDealtPerDP", Math.round(total / dp));
            float[] acc = s.getOwner() == 0 ? ownT : enT;
            acc[0] += r.shieldDealt;
            acc[1] += r.armorDealt + r.hullDealt;
            acc[2] += r.armorTaken + r.hullTaken;
            acc[3] += r.kills;
            (s.getOwner() == 0 ? own : enemy).put(o);
        }
        root.put("own", own);
        root.put("enemySeen", enemy);
        root.put("ownTotals", new JSONObject().put("shieldDealt", Math.round(ownT[0])).put("armorHullDealt", Math.round(ownT[1])).put("armorHullTaken", Math.round(ownT[2])).put("kills", Math.round(ownT[3])));
        return root;
    }

    static JSONObject build(com.fs.starfarer.api.combat.ShipVariantAPI v) throws Exception {
        JSONObject b = new JSONObject();
        java.util.TreeMap<String, Integer> weapons = new java.util.TreeMap<String, Integer>();
        for (String slot : v.getFittedWeaponSlots()) {
            com.fs.starfarer.api.loading.WeaponSlotAPI ws = v.getSlot(slot);
            if (ws != null && (ws.isBuiltIn() || ws.isDecorative() || ws.isSystemSlot())) continue;
            String w = v.getWeaponId(slot);
            if (w != null) weapons.put(w, weapons.containsKey(w) ? weapons.get(w) + 1 : 1);
        }
        JSONObject wo = new JSONObject();
        for (Map.Entry<String, Integer> e : weapons.entrySet()) wo.put(e.getKey(), e.getValue());
        b.put("weapons", wo);
        java.util.TreeSet<String> mods = new java.util.TreeSet<String>(v.getNonBuiltInHullmods());
        b.put("hullmods", new JSONArray(mods));
        java.util.TreeSet<String> smods = new java.util.TreeSet<String>(v.getSMods());
        if (!smods.isEmpty()) b.put("smods", new JSONArray(smods));
        java.util.List<String> wings = new java.util.ArrayList<String>(v.getNonBuiltInWings());
        java.util.Collections.sort(wings);
        if (!wings.isEmpty()) b.put("wings", new JSONArray(wings));
        b.put("vents", v.getNumFluxVents());
        b.put("caps", v.getNumFluxCapacitors());
        b.put("key", Integer.toHexString((wo.toString() + mods + smods + wings).hashCode()));
        return b;
    }

    private static final String HISTORY_FILE = "claude_battle_history.json";

    private static void addTo(JSONObject acc, JSONObject o) throws Exception {
        acc.put("battles", acc.optInt("battles") + 1);
        acc.put("deployedSeconds", acc.optLong("deployedSeconds") + o.optLong("deployedSeconds"));
        acc.put("dpSum", acc.optLong("dpSum") + o.optLong("dp"));
        JSONObject d = o.optJSONObject("dealt"), t = o.optJSONObject("taken");
        if (d != null) for (String k : new String[]{"shield", "armor", "hull", "emp", "toFighters"}) acc.put("dealt_" + k, acc.optLong("dealt_" + k) + d.optLong(k));
        if (t != null) for (String k : new String[]{"shield", "armor", "hull"}) acc.put("taken_" + k, acc.optLong("taken_" + k) + t.optLong(k));
        acc.put("kills", acc.optInt("kills") + o.optInt("kills"));
        String fate = o.optString("fate");
        if (fate.startsWith("destroyed")) acc.put("lost", acc.optInt("lost") + 1);
        else if (fate.equals("retreated")) acc.put("retreated", acc.optInt("retreated") + 1);
        long dp = acc.optLong("dpSum");
        long ah = acc.optLong("dealt_armor") + acc.optLong("dealt_hull");
        if (dp > 0) acc.put("armorHullDealtPerDP", Math.round((double) ah * acc.optInt("battles") / dp));
        long mins = Math.max(1L, acc.optLong("deployedSeconds") / 60L);
        acc.put("armorHullDealtPerMinute", Math.round((double) ah / mins));
        acc.put("armorHullTakenPerMinute", Math.round((double) (acc.optLong("taken_armor") + acc.optLong("taken_hull")) / mins));
    }

    private static void recordHistory(JSONObject battle) {
        try {
            String player = Global.getSector().getPlayerPerson().getNameString();
            JSONObject root = new JSONObject();
            if (Global.getSettings().fileExistsInCommon(HISTORY_FILE)) {
                try {
                    JSONObject old = new JSONObject(Global.getSettings().readTextFileFromCommon(HISTORY_FILE));
                    if (player.equals(old.optString("player"))) root = old;
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
            }
            root.put("player", player);
            root.put("note", "Running totals over all real battles (not simulator). ships: per fleet member, split by build (weapons, hullmods, vents/caps; key changes when the loadout changes). captains: per officer. armorHullDealtPerDP is per battle per DP.");
            JSONObject ships = root.optJSONObject("ships");
            if (ships == null) ships = new JSONObject();
            JSONObject caps = root.optJSONObject("captains");
            if (caps == null) caps = new JSONObject();
            JSONArray own = battle.optJSONArray("own");
            for (int i = 0; own != null && i < own.length(); i++) {
                JSONObject o = own.getJSONObject(i);
                String mid = o.optString("memberId", null);
                if (mid == null) continue;
                JSONObject sh = ships.optJSONObject(mid);
                if (sh == null) sh = new JSONObject();
                sh.put("name", o.optString("name"));
                sh.put("hull", o.optString("hull"));
                JSONObject builds = sh.optJSONObject("builds");
                if (builds == null) builds = new JSONObject();
                JSONObject b = o.optJSONObject("build");
                String key = b == null ? "unknown" : b.optString("key", "unknown");
                JSONObject entry = builds.optJSONObject(key);
                if (entry == null) {
                    entry = new JSONObject();
                    if (b != null) entry.put("build", b);
                    entry.put("firstDate", battle.optString("date"));
                }
                JSONObject stats = entry.optJSONObject("stats");
                if (stats == null) stats = new JSONObject();
                addTo(stats, o);
                entry.put("stats", stats);
                entry.put("lastDate", battle.optString("date"));
                JSONObject byCap = entry.optJSONObject("byCaptain");
                if (byCap == null) byCap = new JSONObject();
                String cn = o.optString("captain", "no officer");
                byCap.put(cn, byCap.optInt(cn) + 1);
                entry.put("byCaptain", byCap);
                builds.put(key, entry);
                sh.put("builds", builds);
                JSONObject tot = sh.optJSONObject("total");
                if (tot == null) tot = new JSONObject();
                addTo(tot, o);
                sh.put("total", tot);
                ships.put(mid, sh);
                String cid = o.optString("captainId", null);
                if (cid != null) {
                    JSONObject c = caps.optJSONObject(cid);
                    if (c == null) c = new JSONObject();
                    c.put("name", o.optString("captain"));
                    if (o.has("personality")) c.put("personality", o.optString("personality"));
                    if (o.has("captainLevel")) c.put("level", o.optInt("captainLevel"));
                    JSONObject onShips = c.optJSONObject("ships");
                    if (onShips == null) onShips = new JSONObject();
                    String sn = o.optString("name") + " (" + o.optString("hull") + ")";
                    onShips.put(sn, onShips.optInt(sn) + 1);
                    c.put("ships", onShips);
                    JSONObject ct = c.optJSONObject("total");
                    if (ct == null) ct = new JSONObject();
                    addTo(ct, o);
                    c.put("total", ct);
                    caps.put(cid, c);
                }
            }
            root.put("ships", ships);
            root.put("captains", caps);
            root.put("battles", root.optInt("battles") + 1);
            Store.write(HISTORY_FILE, root.toString(), true);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }

    void saveIfOver() {
        if (saved || !engine.isCombatOver() || engine.isSimulation()) return;
        saved = true;
        try {
            JSONObject s = summary();
            if (Global.getSector() != null && Global.getSector().getClock() != null) s.put("date", Global.getSector().getClock().getDateString());
            s.put("savedAtMillis", System.currentTimeMillis());
            JSONArray list = new JSONArray();
            if (Global.getSettings().fileExistsInCommon(BATTLES_FILE)) {
                try {
                    list = new JSONObject(Global.getSettings().readTextFileFromCommon(BATTLES_FILE)).getJSONArray("battles");
                } catch (Throwable ignored) { Diag.swallow(ignored);
                }
            }
            list.put(s);
            JSONArray keep = new JSONArray();
            for (int i = Math.max(0, list.length() - KEEP); i < list.length(); i++) keep.put(list.get(i));
            JSONObject root = new JSONObject();
            root.put("note", "Last battles, newest last. dealt/taken are damage by each ship (its fighters and missiles included); kills credit the last enemy hit.");
            root.put("battles", keep);
            Store.write(BATTLES_FILE, root.toString(), true);
            Hooks.battleEnded(s);
            recordHistory(s);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }
}
