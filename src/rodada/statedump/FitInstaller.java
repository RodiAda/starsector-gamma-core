package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.characters.MutableCharacterStatsAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.loading.FighterWingSpecAPI;
import com.fs.starfarer.api.loading.HullModSpecAPI;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import com.fs.starfarer.coreui.refit.auto.SavedVariantData;
import com.fs.starfarer.loading.specs.HullVariantSpec;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

final class FitInstaller {
    static final String LEGACY_PREFIX = "Claude";

    private FitInstaller() {
    }

    static List<String> install(ChatLog.Message m) {
        List<String> out = new ArrayList<String>();
        for (String raw : m.fits) {
            try {
                out.add(installOne(new JSONObject(raw)));
            } catch (Throwable t) {
                Global.getLogger(FitInstaller.class).warn("FIT failed: " + raw, t);
                out.add("Autofit: could not add a fit (" + t.getMessage() + ")");
            }
        }
        return out;
    }

    private static String installOne(JSONObject f) throws Exception {
        String shipName = f.optString("ship", "").trim();
        JSONObject wanted = f.optJSONObject("weapons");
        FleetMemberAPI mem = member(shipName, f.optString("hull", ""), wanted);
        if (mem == null) return "Autofit: no ship \"" + shipName + "\" in the fleet, fit skipped";
        HullVariantSpec v = ((HullVariantSpec) mem.getVariant()).clone();
        ShipHullSpecAPI hull = v.getHullSpec();
        if (wanted != null && wanted.length() > 0 && fitting(hull, wanted) * 2 < wanted.length())
            return "Autofit: the weapons do not match the slots of " + mem.getShipName() + " (" + hull.getHullName() + "), fit skipped";
        List<String> warn = new ArrayList<String>();

        for (String slot : new ArrayList<String>(v.getNonBuiltInWeaponSlots())) v.clearSlot(slot);
        for (int i = 0; i < hull.getFighterBays(); i++) if (!hull.isBuiltInWing(i)) v.setWingId(i, null);
        JSONArray mods = f.optJSONArray("hullmods");
        if (mods != null && mods.length() > 0) {
            for (String id : new ArrayList<String>(v.getNonBuiltInHullmods())) {
                if (v.getSMods().contains(id) || v.getPermaMods().contains(id) || isDmod(id)) continue;
                v.removeMod(id);
            }
        }

        JSONObject ws = f.optJSONObject("weapons");
        if (ws != null) {
            Iterator<?> it = ws.keys();
            while (it.hasNext()) {
                String key = String.valueOf(it.next());
                WeaponSlotAPI slot = slot(hull, key);
                WeaponSpecAPI spec = weapon(ws.optString(key));
                if (slot == null) {
                    warn.add("no slot " + key);
                    continue;
                }
                if (spec == null) {
                    warn.add("unknown weapon " + ws.optString(key));
                    continue;
                }
                if (!slot.weaponFits(spec)) {
                    warn.add(spec.getWeaponName() + " does not fit " + slot.getId());
                    continue;
                }
                v.addWeapon(slot.getId(), spec.getWeaponId());
            }
        }

        JSONArray wings = f.optJSONArray("wings");
        int bay = 0;
        for (int i = 0; wings != null && i < wings.length(); i++) {
            FighterWingSpecAPI w = wing(wings.optString(i));
            if (w == null) {
                warn.add("unknown wing " + wings.optString(i));
                continue;
            }
            while (bay < hull.getFighterBays() && hull.isBuiltInWing(bay)) bay++;
            if (bay >= hull.getFighterBays()) {
                warn.add("no free bay for " + w.getWingName());
                break;
            }
            v.setWingId(bay++, w.getId());
        }

        for (int i = 0; mods != null && i < mods.length(); i++) {
            HullModSpecAPI h = hullmod(mods.optString(i));
            if (h == null) {
                warn.add("unknown hullmod " + mods.optString(i));
                continue;
            }
            if (!v.hasHullMod(h.getId())) v.addMod(h.getId());
        }

        if (f.has("vents")) v.setNumFluxVents(Math.max(0, f.optInt("vents")));
        if (f.has("caps")) v.setNumFluxCapacitors(Math.max(0, f.optInt("caps")));

        String label = f.optString("name", "").trim();
        String prefix = Cfg.advisorName();
        String name = label.isEmpty() ? prefix : prefix + " " + label;
        if (name.length() > 24) name = name.substring(0, 24);
        v.setVariantDisplayName(name);

        MutableCharacterStatsAPI stats = Global.getSector().getPlayerStats();
        int op = v.computeOPCost(stats);
        int max = hull.getOrdnancePoints(stats);
        if (op > max) warn.add("over OP " + op + "/" + max);

        int at = place(v);
        String res = "Autofit: \"" + name + "\" for " + mem.getShipName() + " (" + hull.getHullName() + ") in slot " + (at + 1) + ", OP " + op + "/" + max;
        if (!warn.isEmpty()) res += "; " + String.join("; ", warn);
        Global.getLogger(FitInstaller.class).info(res);
        return res;
    }

    private static int ownVariant(List<SavedVariantData.VariantResolver> list, String exactName) {
        for (int i = 0; i < list.size(); i++) {
            SavedVariantData.VariantResolver r = list.get(i);
            if (r == null || r.variantIdIfStock != null || r.variant == null) continue;
            String dn = r.variant.getDisplayName();
            if (dn == null) continue;
            boolean own = dn.startsWith(LEGACY_PREFIX) || dn.startsWith(Cfg.advisorName());
            if (own && (exactName == null || exactName.equals(dn))) return i;
        }
        return -1;
    }

    private static int place(HullVariantSpec v) {
        SavedVariantData svd = (SavedVariantData) Global.getSector().getAutofitVariants();
        String base = SavedVariantData.getBaseHullId((com.fs.starfarer.loading.specs.g) v.getHullSpec());
        SavedVariantData.VariantArray va = svd.getVisible(base);
        List<SavedVariantData.VariantResolver> list = va.getVariants();
        int at = ownVariant(list, v.getDisplayName());
        if (at >= 0) va.remove(at, list.get(at).variant.getHullVariantId(), svd.getVariantMap());
        for (int i = 0; i < list.size() && at < 0; i++) if (list.get(i) == null) at = i;
        if (at < 0) {
            at = ownVariant(list, null);
            if (at >= 0) va.remove(at, list.get(at).variant.getHullVariantId(), svd.getVariantMap());
        }
        if (at < 0) {
            at = list.size() - 1;
            SavedVariantData.VariantResolver r = list.get(at);
            if (r.variantIdIfStock != null) svd.removeFromVisible(at, r.variantIdIfStock);
            else svd.removeFromVisible(at, r.variant);
        }
        svd.addToVisible(at, v);
        return at;
    }

    private static int fitting(ShipHullSpecAPI hull, JSONObject weapons) {
        int n = 0;
        Iterator<?> it = weapons.keys();
        while (it.hasNext()) {
            String key = String.valueOf(it.next());
            WeaponSlotAPI slot = slot(hull, key);
            WeaponSpecAPI spec = weapon(weapons.optString(key));
            if (slot != null && spec != null && slot.weaponFits(spec)) n++;
        }
        return n;
    }

    private static boolean sameHull(FleetMemberAPI m, String hull) {
        String h = norm(hull).replace(" (d)", "");
        if (h.isEmpty()) return false;
        return norm(m.getHullSpec().getHullName()).replace(" (d)", "").equals(h) || norm(m.getHullId()).equals(h)
                || norm(m.getHullSpec().getBaseHullId()).equals(h);
    }

    private static FleetMemberAPI choose(List<FleetMemberAPI> found, String hull, JSONObject weapons) {
        FleetMemberAPI best = null;
        int bestScore = -1;
        for (FleetMemberAPI m : found) {
            int score = (sameHull(m, hull) ? 1000 : 0) + (weapons == null ? 0 : fitting(m.getHullSpec(), weapons));
            if (score > bestScore) {
                best = m;
                bestScore = score;
            }
        }
        return best;
    }

    private static FleetMemberAPI member(String name, String hull, JSONObject weapons) {
        String n = norm(name);
        if (n.isEmpty()) return null;
        List<FleetMemberAPI> all = Global.getSector().getPlayerFleet().getFleetData().getMembersListCopy();
        List<FleetMemberAPI> found = new ArrayList<FleetMemberAPI>();
        for (FleetMemberAPI m : all) if (norm(m.getShipName()).equals(n)) found.add(m);
        if (found.isEmpty()) for (FleetMemberAPI m : all) if (norm(m.getShipName()).endsWith(n)) found.add(m);
        if (!found.isEmpty()) return choose(found, hull, weapons);
        FleetMemberAPI only = null;
        for (FleetMemberAPI m : all) {
            if (norm(m.getHullSpec().getHullName()).equals(n) || norm(m.getHullId()).equals(n)) {
                if (only != null) return null;
                only = m;
            }
        }
        return only;
    }

    private static WeaponSlotAPI slot(ShipHullSpecAPI hull, String id) {
        WeaponSlotAPI s = hull.getWeaponSlotAPI(id);
        if (s != null) return s;
        String n = norm(id).replace(" ", "");
        for (WeaponSlotAPI w : hull.getAllWeaponSlotsCopy()) if (norm(w.getId()).replace(" ", "").equals(n)) return w;
        return null;
    }

    private static WeaponSpecAPI weapon(String s) {
        String t = strip(s);
        try {
            WeaponSpecAPI w = Global.getSettings().getWeaponSpec(t);
            if (w != null) return w;
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        String n = norm(t);
        for (WeaponSpecAPI w : Global.getSettings().getAllWeaponSpecs()) if (norm(w.getWeaponName()).equals(n)) return w;
        return null;
    }

    private static FighterWingSpecAPI wing(String s) {
        String t = strip(s);
        try {
            FighterWingSpecAPI w = Global.getSettings().getFighterWingSpec(t);
            if (w != null) return w;
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        String n = norm(t);
        for (FighterWingSpecAPI w : Global.getSettings().getAllFighterWingSpecs()) if (norm(w.getWingName()).equals(n)) return w;
        return null;
    }

    private static HullModSpecAPI hullmod(String s) {
        String t = strip(s);
        try {
            HullModSpecAPI h = Global.getSettings().getHullModSpec(t);
            if (h != null) return h;
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        String n = norm(t);
        for (HullModSpecAPI h : Global.getSettings().getAllHullModSpecs()) if (norm(h.getDisplayName()).equals(n)) return h;
        return null;
    }

    private static boolean isDmod(String id) {
        try {
            HullModSpecAPI h = Global.getSettings().getHullModSpec(id);
            return h != null && h.hasTag("dmod");
        } catch (Throwable t) { Diag.swallow(t);
            return false;
        }
    }

    private static String strip(String s) {
        String t = s == null ? "" : s.trim();
        return t.startsWith("id:") ? t.substring(3).trim() : t;
    }

    private static String norm(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }
}
