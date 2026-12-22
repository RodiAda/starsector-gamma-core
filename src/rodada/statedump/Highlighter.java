package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.SpecialItemData;
import com.fs.starfarer.api.characters.SkillSpecAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.loading.FighterWingSpecAPI;
import com.fs.starfarer.api.loading.HullModSpecAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import com.fs.starfarer.api.plugins.AutofitPlugin;
import com.fs.starfarer.api.ui.ButtonAPI;
import com.fs.starfarer.api.ui.LabelAPI;
import com.fs.starfarer.api.ui.PositionAPI;
import com.fs.starfarer.api.ui.UIComponentAPI;
import com.fs.starfarer.api.ui.UIPanelAPI;
import com.fs.starfarer.api.util.Misc;
import org.lwjgl.opengl.GL11;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class Highlighter {
    private static final long SCAN_MS = 500;
    private static final long SHOW_MS = 120_000;
    private static final int MAX_DEPTH = 28;
    private static final int MAX_NODES = 10000;
    private static final float MAX_TILE = 360f;
    private static final String TEXT_COLOR_GET = "ÓÒ0000";
    private static final String TEXT_COLOR_SET = "õ00000";

    private enum Kind {LABEL, BUTTON, TILE}

    private static final Map<Long, Long> firstSeen = new HashMap<Long, Long>();
    private static List<String> targets = new ArrayList<String>();
    private static List<Hit> found = new ArrayList<Hit>();
    private static List<Cover> covers = new ArrayList<Cover>();
    private static final IdentityHashMap<Object, Saved> styled = new IdentityHashMap<Object, Saved>();

    private static final class Hit {
        final UIComponentAPI c;
        final UIComponentAPI[] clips;
        final int order;
        final Kind kind;

        Hit(UIComponentAPI c, UIComponentAPI[] clips, int order, Kind kind) {
            this.c = c;
            this.clips = clips;
            this.order = order;
            this.kind = kind;
        }
    }

    private static final class Cover {
        final UIComponentAPI c;
        final int first;

        Cover(UIComponentAPI c, int first) {
            this.c = c;
            this.first = first;
        }
    }

    private static final class Saved {
        Color labelColor;
        Object renderer;
        Color textColor;
        boolean wasHighlighted;
        float highlightBrightness;
    }

    private static final UIComponentAPI[] NO_CLIPS = new UIComponentAPI[0];
    private static final Map<Class<?>, Boolean> dialogClasses = new HashMap<Class<?>, Boolean>();
    private static final Map<Class<?>, String> objectMethod = new HashMap<Class<?>, String>();
    private static final java.util.Map<Class<?>, Boolean> describedItem = new java.util.HashMap<Class<?>, Boolean>();
    private static final String[] OBJECT_METHODS = {"getInfo", "getSpec", "getHullMod", "getMod", "getSkill", "getMember", "getData"};
    private static long lastScan;
    private static StringBuilder diag;
    private static int diagDepth;
    private static long lastDiag;
    private static int diagCount;
    private static int nodes;

    private Highlighter() {
    }

    private static boolean glow() {
        return Cfg.glowStyle();
    }

    private static void add(List<String> out, String s) {
        if (s != null && !s.trim().isEmpty()) out.add(s);
    }

    private static boolean objectKeys(Object o, List<String> out) {
        try {
            if (o instanceof AutofitPlugin.AvailableWeapon) {
                AutofitPlugin.AvailableWeapon w = (AutofitPlugin.AvailableWeapon) o;
                add(out, w.getSpec().getWeaponName());
                add(out, w.getId());
                return true;
            }
            if (o instanceof AutofitPlugin.AvailableFighter) {
                AutofitPlugin.AvailableFighter f = (AutofitPlugin.AvailableFighter) o;
                add(out, f.getWingSpec().getWingName());
                add(out, f.getId());
                return true;
            }
            if (o instanceof HullModSpecAPI) {
                add(out, ((HullModSpecAPI) o).getDisplayName());
                add(out, ((HullModSpecAPI) o).getId());
                return true;
            }
            if (o instanceof WeaponSpecAPI) {
                add(out, ((WeaponSpecAPI) o).getWeaponName());
                add(out, ((WeaponSpecAPI) o).getWeaponId());
                return true;
            }
            if (o instanceof FighterWingSpecAPI) {
                add(out, ((FighterWingSpecAPI) o).getWingName());
                add(out, ((FighterWingSpecAPI) o).getId());
                return true;
            }
            if (o instanceof SkillSpecAPI) {
                add(out, ((SkillSpecAPI) o).getName());
                add(out, ((SkillSpecAPI) o).getId());
                return true;
            }
            if (o instanceof FleetMemberAPI) {
                FleetMemberAPI m = (FleetMemberAPI) o;
                add(out, m.getShipName());
                if (m.getHullSpec() != null) add(out, m.getHullSpec().getHullName());
                add(out, m.getHullId());
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static final java.util.Map<Class<?>, Integer> specField = new java.util.HashMap<Class<?>, Integer>();

    private static boolean fieldKeys(Object node, List<String> out) {
        Class<?> k = node.getClass();
        Integer idx = specField.get(k);
        if (idx != null && idx < 0) return false;
        try {
            if (((UIComponentAPI) node).getPosition().getHeight() > 120f) return false;
        } catch (Throwable t) {
            return false;
        }
        List<Object> vals = Refl.fieldValues(node);
        if (idx != null) return idx < vals.size() && objectKeys(vals.get(idx), out);
        for (int i = 0; i < vals.size(); i++) {
            if (vals.get(i) instanceof FleetMemberAPI) continue;
            if (objectKeys(vals.get(i), out)) {
                specField.put(k, i);
                return true;
            }
        }
        specField.put(k, -1);
        return false;
    }

    private static boolean objectPanelKeys(Object node, List<String> out) {
        Class<?> k = node.getClass();
        if (objectMethod.containsKey(k)) {
            String m = objectMethod.get(k);
            return m != null && ("getMember".equals(m) ? small(node) : true) && objectKeys(Refl.call(node, m), out);
        }
        for (String m : OBJECT_METHODS) {
            if ("getMember".equals(m) && !small(node)) continue;
            if (objectKeys(Refl.call(node, m), out)) {
                objectMethod.put(k, m);
                return true;
            }
        }
        objectMethod.put(k, null);
        return false;
    }

    private static void stackKeys(CargoStackAPI st, List<String> out) {
        try {
            add(out, st.getDisplayName());
            if (st.isCommodityStack()) add(out, st.getCommodityId());
            if (st.isWeaponStack() && st.getWeaponSpecIfWeapon() != null) add(out, st.getWeaponSpecIfWeapon().getWeaponId());
            if (st.isFighterWingStack() && st.getFighterWingSpecIfWing() != null) add(out, st.getFighterWingSpecIfWing().getId());
            if (st.getHullModSpecIfHullMod() != null) add(out, st.getHullModSpecIfHullMod().getId());
            SpecialItemData sp = st.getSpecialDataIfSpecial();
            if (sp != null) {
                add(out, sp.getId());
                add(out, sp.getData());
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean small(Object node) {
        try {
            PositionAPI p = ((UIComponentAPI) node).getPosition();
            return p.getWidth() <= MAX_TILE && p.getHeight() <= MAX_TILE;
        } catch (Throwable t) {
            return false;
        }
    }

    private static List<String> keys(Object node) {
        List<String> out = new ArrayList<String>(3);
        String cls = node.getClass().getName();
        if (cls.endsWith(".CargoStackView")) {
            Object st = Refl.call(node, "getStack");
            if (st instanceof CargoStackAPI) stackKeys((CargoStackAPI) st, out);
            return out;
        }
        if (node instanceof LabelAPI) {
            add(out, ((LabelAPI) node).getText());
            return out;
        }
        if (node instanceof ButtonAPI) {
            ButtonAPI b = (ButtonAPI) node;
            add(out, b.getText());
            try {
                Object d = b.getCustomData();
                if (d instanceof String) add(out, (String) d);
                else if (d != null) objectKeys(d, out);
            } catch (Throwable ignored) {
            }
            return out;
        }
        if (cls.startsWith("com.fs.starfarer.") && !cls.startsWith("com.fs.starfarer.api.") && (objectPanelKeys(node, out) || fieldKeys(node, out))) return out;
        if (node instanceof UIPanelAPI) return out;
        add(out, Refl.text(node));
        return out;
    }

    private static Kind kind(Object node) {
        boolean text = Cfg.b("sd_hl_text", true);
        if (text && node instanceof LabelAPI) return Kind.LABEL;
        if (text && node instanceof ButtonAPI) return Kind.BUTTON;
        return Kind.TILE;
    }

    private static String lastTargetsKey = "";
    private static List<String> allTargets = new ArrayList<String>();
    private static long targetsAge = Long.MAX_VALUE;

    private static void refreshTargets(long now) {
        allTargets = new ArrayList<String>();
        targetsAge = Long.MAX_VALUE;
        List<ChatLog.Message> all = ChatLog.messages();
        for (int i = all.size() - 1; i >= 0; i--) {
            ChatLog.Message m = all.get(i);
            if ("you".equals(m.role)) continue;
            if (m.highlight.isEmpty()) break;
            Long seen = firstSeen.get(m.id);
            if (seen == null) {
                seen = now;
                firstSeen.put(m.id, seen);
            }
            targetsAge = now - seen;
            for (String h : m.highlight) {
                String t = h.trim().toLowerCase(Locale.ROOT);
                if (t.startsWith("id:")) {
                    String id = h.trim().substring(3).trim();
                    t = id.toLowerCase(Locale.ROOT);
                    String name = nameForId(id);
                    if (name != null) allTargets.add(name.toLowerCase(Locale.ROOT));
                }
                if (t.length() >= 3) allTargets.add(t);
            }
            break;
        }
        String tk = allTargets.toString();
        if (!tk.equals(lastTargetsKey)) {
            lastTargetsKey = tk;
            diagCount = 0;
        }
        boolean ui = Cfg.b("sd_hl_ui", true) && (Toast.isPinned() || Toast.answerVisible());
        targets = ui ? allTargets : new ArrayList<String>();
    }

    private static String nameForId(String id) {
        try {
            com.fs.starfarer.api.SettingsAPI st = Global.getSettings();
            try {
                WeaponSpecAPI w = st.getWeaponSpec(id);
                if (w != null) return w.getWeaponName();
            } catch (Throwable ignored) {
            }
            try {
                HullModSpecAPI h = st.getHullModSpec(id);
                if (h != null) return h.getDisplayName();
            } catch (Throwable ignored) {
            }
            try {
                FighterWingSpecAPI f = st.getFighterWingSpec(id);
                if (f != null) return f.getWingName();
            } catch (Throwable ignored) {
            }
            try {
                com.fs.starfarer.api.campaign.econ.CommoditySpecAPI c = st.getCommoditySpec(id);
                if (c != null) return c.getName();
            } catch (Throwable ignored) {
            }
            try {
                com.fs.starfarer.api.campaign.SpecialItemSpecAPI sp = st.getSpecialItemSpec(id);
                if (sp != null) return sp.getName();
            } catch (Throwable ignored) {
            }
            try {
                com.fs.starfarer.api.combat.ShipHullSpecAPI hs = st.getHullSpec(id);
                if (hs != null) return hs.getHullName();
            } catch (Throwable ignored) {
            }
            try {
                SkillSpecAPI sk = st.getSkillSpec(id);
                if (sk != null) return sk.getName();
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static List<String> mapTargets() {
        boolean on = Cfg.b("sd_hl_map", true) && Toast.isPinned();
        return on ? allTargets : new ArrayList<String>();
    }

    static boolean matchesMap(String text) {
        List<String> keep = targets;
        targets = mapTargets();
        try {
            return matches(text);
        } finally {
            targets = keep;
        }
    }

    private static List<Object> roots() {
        List<Object> r = new ArrayList<Object>();
        CampaignUIAPI ui = Global.getSector().getCampaignUI();
        Object screen = Refl.field(ui, "screenPanel");
        if (screen != null) r.add(screen);
        try {
            UIPanelAPI core0 = CoreHook.coreUI();
            Object up = core0 == null ? null : Refl.call(core0, "getParent");
            if (up != null && up != screen) r.add(up);
        } catch (Throwable ignored) {
        }
        if (screen != null) return r;
        UIPanelAPI core = CoreHook.coreUI();
        if (core != null) r.add(core);
        InteractionDialogAPI d = ui.getCurrentInteractionDialog();
        if (d != null) {
            r.add(d.getOptionPanel());
            r.add(d.getTextPanel());
            if (d instanceof UIPanelAPI) r.add(d);
        }
        return r;
    }

    private static boolean matches(List<String> keys) {
        for (String k : keys) if (matches(k)) return true;
        return false;
    }

    static List<String> currentTargets() {
        return targets;
    }

    static boolean matches(String text) {
        if (text == null) return false;
        String s = text.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) return false;
        if (targets.contains(s)) return true;
        int a = 0, b = s.length();
        while (a < b && !Character.isLetter(s.charAt(a))) a++;
        while (b > a && !Character.isLetter(s.charAt(b - 1))) b--;
        if (a >= b) return false;
        String core = s.substring(a, b);
        for (String t : targets) {
            if (!core.startsWith(t)) continue;
            if (!hasLetter(core.substring(t.length()))) return true;
        }
        return false;
    }

    private static boolean hasLetter(String s) {
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) return true;
        return false;
    }

    private static boolean hidden(UIComponentAPI c) {
        try {
            return c.getOpacity() < 0.05f;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean visible(UIComponentAPI c) {
        for (int i = 0; c != null && i < 40; i++) {
            if (hidden(c)) return false;
            if (i > 0 && isDialog(c)) return true;
            try {
                c = c.getParent();
            } catch (Throwable t) {
                return true;
            }
        }
        return true;
    }

    private static final Map<Class<?>, Boolean> gridClasses = new HashMap<Class<?>, Boolean>();

    private static List<?> gridItems(Object node) {
        Class<?> k = node.getClass();
        Boolean g = gridClasses.get(k);
        if (g == null) {
            g = Refl.call(node, "getItemWidth") instanceof Float && Refl.call(node, "getColumns") instanceof Integer;
            gridClasses.put(k, g);
        }
        if (!g) return null;
        Object l = Refl.field(node, "\u00f6\u00d3OO00");
        return l instanceof List ? (List<?>) l : null;
    }

    private static boolean isDialog(Object node) {
        Class<?> k = node.getClass();
        Boolean d = dialogClasses.get(k);
        if (d == null) {
            d = false;
            for (Class<?> c = k; c != null && !d; c = c.getSuperclass()) d = c.getName().equals("com.fs.starfarer.ui.oo0O");
            if (!d) d = Refl.call(node, "getDialogParent") != null && Refl.call(node, "getBackgroundDimAmount") instanceof Float;
            dialogClasses.put(k, d);
        }
        return d;
    }

    private static void walk(Object node, UIComponentAPI[] clips, int depth, List<Hit> out, List<Cover> cov, IdentityHashMap<Object, Boolean> seen) {
        walk(node, clips, depth, out, cov, seen, true);
    }

    private static void walk(Object node, UIComponentAPI[] clips, int depth, List<Hit> out, List<Cover> cov, IdentityHashMap<Object, Boolean> seen, boolean shown) {
        if (node == null || depth > MAX_DEPTH || nodes++ > MAX_NODES || seen.put(node, Boolean.TRUE) != null) return;
        boolean isHidden = node instanceof UIComponentAPI && hidden((UIComponentAPI) node);
        if (isHidden) {
            if (diag != null && node.getClass().getName().contains("refit")) diag.append(" hidden:").append(node.getClass().getSimpleName()).append("@").append(depth);
            if (!(node instanceof UIPanelAPI)) return;
            shown = false;
        } else if (node instanceof UIComponentAPI && depth > 0 && isDialog(node)) {
            shown = true;
        }
        int order = nodes;
        if (diag != null) {
            String cn = node.getClass().getName();
            if (node instanceof UIComponentAPI && depth > 0 && isDialog(node)) diag.append(" DIALOG:").append(cn.substring(cn.lastIndexOf('.') + 1)).append("@").append(depth).append(shown ? "" : "(unshown)");
            if (gridItems(node) != null) diag.append(" GRID:").append(cn.substring(cn.lastIndexOf('.') + 1)).append("@").append(depth).append("n=").append(gridItems(node).size());
            String tx = Refl.text(node);
            if (tx != null) {
                String lt = tx.toLowerCase(Locale.ROOT);
                for (String t : targets) {
                    if (lt.contains(t)) {
                        diag.append(" TEXT:").append(cn.substring(cn.lastIndexOf('.') + 1)).append("@").append(depth).append("='").append(tx.length() > 40 ? tx.substring(0, 40) : tx).append("'").append(shown ? "" : "(unshown)");
                        break;
                    }
                }
            }
            if (cn.contains("WeaponPicker") || cn.contains("ModPicker") || cn.contains("HullMod") || cn.endsWith("refit.OoOo")) {
                diag.append(" ").append(cn.substring(cn.lastIndexOf('.') + 1)).append("@").append(depth).append(keys(node));
                if (diag.length() > 6000) diag.setLength(6000);
            }
            if (depth > diagDepth) diagDepth = depth;
        }
        if (shown && node instanceof UIComponentAPI && matches(keys(node))) {
            if (!Cfg.b("sd_hl_tiles", true) && !(node instanceof LabelAPI) && !(node instanceof ButtonAPI)) return;
            out.add(new Hit((UIComponentAPI) node, clips, order, kind(node)));
            return;
        }
        Cover cover = null;
        if (shown && depth > 0 && node instanceof UIComponentAPI && isDialog(node)) {
            cover = new Cover((UIComponentAPI) node, order);
            cov.add(cover);
        }
        Object scroller = node instanceof com.fs.starfarer.api.ui.ScrollPanelAPI ? node : null;
        if (scroller == null && node.getClass().getName().endsWith(".CargoDataGridView")) scroller = Refl.field(node, "scroller");
        if (scroller instanceof UIComponentAPI && !contains(clips, scroller)) {
            UIComponentAPI[] more = new UIComponentAPI[clips.length + 1];
            System.arraycopy(clips, 0, more, 0, clips.length);
            more[clips.length] = (UIComponentAPI) scroller;
            clips = more;
        }
        if (node instanceof UIPanelAPI) {
            try {
                for (UIComponentAPI c : ((UIPanelAPI) node).getChildrenCopy2()) walk(c, clips, depth + 1, out, cov, seen, shown);
            } catch (Throwable ignored) {
            }
        }
        List<?> items = gridItems(node);
        if (items != null) {
            Object gs = Refl.call(node, "getScroller");
            UIComponentAPI[] gc = clips;
            if (gs instanceof UIComponentAPI && !contains(clips, gs)) {
                gc = new UIComponentAPI[clips.length + 1];
                System.arraycopy(clips, 0, gc, 0, clips.length);
                gc[clips.length] = (UIComponentAPI) gs;
            }
            if (diag != null && !items.isEmpty() && !describedItem.containsKey(items.get(0).getClass())) {
                describedItem.put(items.get(0).getClass(), Boolean.TRUE);
                Global.getLogger(Highlighter.class).info("hl item " + Refl.describe(items.get(0)) + " keys=" + keys(items.get(0)));
            }
            for (Object it : items) walk(it, gc, depth + 1, out, cov, seen, shown);
        }
        String pcn = node.getClass().getName();
        if (pcn.endsWith("refit.WeaponPickerDialog") || pcn.endsWith("refit.FighterPickerDialog")) {
            Object grid = Refl.field(node, pcn.endsWith("WeaponPickerDialog") ? "\u00d2\u00d3o000" : "\u00f8oo000");
            if (grid != null) walk(grid, clips, depth + 1, out, cov, seen, shown);
        }
    }

    private static boolean contains(UIComponentAPI[] a, Object o) {
        for (UIComponentAPI c : a) if (c == o) return true;
        return false;
    }

    private static boolean covered(Hit hit, float x, float y, float w, float h) {
        for (Cover cv : covers) {
            if (cv.first <= hit.order) continue;
            try {
                if (!visible(cv.c)) continue;
                PositionAPI p = cv.c.getPosition();
                if (p.getWidth() < 1f || p.getHeight() < 1f) continue;
                if (x < p.getX() + p.getWidth() && x + w > p.getX() && y < p.getY() + p.getHeight() && y + h > p.getY()) return true;
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    static void advance() {
        long now = System.currentTimeMillis();
        if (now - lastScan < SCAN_MS) return;
        lastScan = now;
        try {
            refreshTargets(now);
            List<Hit> out = new ArrayList<Hit>();
            List<Cover> cov = new ArrayList<Cover>();
            if (!targets.isEmpty() && ChatWindow.openOn == null) {
                nodes = 0;
                IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<Object, Boolean>();
                boolean dg = diagCount < 16 && now - lastDiag > 8000 && Global.getSector().getCampaignUI().getCurrentCoreTab() != null;
                diag = dg ? new StringBuilder() : null;
                diagDepth = 0;
                List<Object> rs = roots();
                for (Object r : rs) walk(r, NO_CLIPS, 0, out, cov, seen);
                if (dg) {
                    lastDiag = now;
                    diagCount++;
                    StringBuilder rn = new StringBuilder();
                    for (Object r : rs) rn.append(r == null ? "null" : r.getClass().getSimpleName()).append(' ');
                    Global.getLogger(Highlighter.class).info("hl diag roots=" + rn + "nodes=" + nodes + " maxDepth=" + diagDepth + " hits=" + out.size() + " covers=" + cov.size() + " tab=" + Global.getSector().getCampaignUI().getCurrentCoreTab() + " targets=" + targets + " found:" + diag);
                }
                diag = null;
            }
            found = out;
            covers = cov;
        } catch (Throwable t) {
            found = new ArrayList<Hit>();
            covers = new ArrayList<Cover>();
        }
        restoreStale();
    }

    private static void restoreStale() {
        if (styled.isEmpty()) return;
        IdentityHashMap<Object, Boolean> live = new IdentityHashMap<Object, Boolean>();
        if (glow() && ChatWindow.openOn == null) for (Hit h : found) live.put(h.c, Boolean.TRUE);
        for (Object o : new ArrayList<Object>(styled.keySet())) {
            if (live.containsKey(o)) continue;
            restore(o, styled.remove(o));
        }
    }

    private static void restore(Object o, Saved s) {
        try {
            if (o instanceof LabelAPI && s.labelColor != null) ((LabelAPI) o).setColor(s.labelColor);
            if (o instanceof ButtonAPI) {
                ButtonAPI b = (ButtonAPI) o;
                b.setHighlightBrightness(s.highlightBrightness);
                if (!s.wasHighlighted) b.unhighlight();
                if (s.renderer != null && s.textColor != null) Refl.call1(s.renderer, TEXT_COLOR_SET, s.textColor);
            }
        } catch (Throwable ignored) {
        }
    }

    private static Saved save(Hit hit) {
        Saved s = styled.get(hit.c);
        if (s != null) return s;
        s = new Saved();
        try {
            if (hit.c instanceof LabelAPI) s.labelColor = ((LabelAPI) hit.c).getColor();
            if (hit.c instanceof ButtonAPI) {
                ButtonAPI b = (ButtonAPI) hit.c;
                s.wasHighlighted = b.isHighlighted();
                s.highlightBrightness = b.getHighlightBrightness();
                Object r = Refl.call(b, "getRendererStandard");
                Object c = r == null ? null : Refl.call(r, TEXT_COLOR_GET);
                if (c instanceof Color) {
                    s.renderer = r;
                    s.textColor = (Color) c;
                }
            }
        } catch (Throwable ignored) {
        }
        styled.put(hit.c, s);
        return s;
    }

    private static Color mix(Color a, Color b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        return new Color(
                Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t),
                a.getAlpha());
    }

    private static Color glowTarget(Color base) {
        Color hl = Misc.getHighlightColor();
        int d = Math.abs(base.getRed() - hl.getRed()) + Math.abs(base.getGreen() - hl.getGreen()) + Math.abs(base.getBlue() - hl.getBlue());
        return d < 90 ? new Color(255, 250, 215) : hl;
    }

    private static void styleText(Hit hit, float wave) {
        Saved s = save(hit);
        if (hit.c instanceof LabelAPI && s.labelColor != null) {
            ((LabelAPI) hit.c).setColor(mix(s.labelColor, glowTarget(s.labelColor), 0.35f + 0.65f * wave));
        }
        if (hit.c instanceof ButtonAPI) {
            ButtonAPI b = (ButtonAPI) hit.c;
            if (s.renderer != null && s.textColor != null) Refl.call1(s.renderer, TEXT_COLOR_SET, mix(s.textColor, glowTarget(s.textColor), 0.35f + 0.65f * wave));
            b.setHighlightBrightness(0.12f + 0.33f * wave);
            if (!b.isHighlighted()) b.highlight();
        }
    }

    private static float[] visibleRect(Hit hit) {
        PositionAPI p = hit.c.getPosition();
        float x = p.getX(), y = p.getY(), w = p.getWidth(), h = p.getHeight();
        if (w < 2f || h < 2f) return null;
        if (covered(hit, x, y, w, h)) return null;
        float cx = x - 8f, cy = y - 8f, cw = w + 16f, ch = h + 16f;
        for (UIComponentAPI clip : hit.clips) {
            PositionAPI cp = clip.getPosition();
            float x2 = Math.min(cx + cw, cp.getX() + cp.getWidth()), y2 = Math.min(cy + ch, cp.getY() + cp.getHeight());
            cx = Math.max(cx, cp.getX());
            cy = Math.max(cy, cp.getY());
            cw = x2 - cx;
            ch = y2 - cy;
        }
        float ix = Math.min(x + w, cx + cw) - Math.max(x, cx), iy = Math.min(y + h, cy + ch) - Math.max(y, cy);
        if (ix < 6f || iy < 6f) return null;
        return new float[]{x, y, w, h, cx, cy, cw, ch};
    }

    private static void scissor(float x, float y, float w, float h) {
        float k = 1f;
        try {
            k = Global.getSettings().getScreenScaleMult();
        } catch (Throwable ignored) {
        }
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor((int) Math.floor(x * k), (int) Math.floor(y * k), (int) Math.ceil(w * k), (int) Math.ceil(h * k));
    }

    private static void quad(float x, float y, float w, float h) {
        GL11.glVertex2f(x, y);
        GL11.glVertex2f(x + w, y);
        GL11.glVertex2f(x + w, y + h);
        GL11.glVertex2f(x, y + h);
    }

    private static void drawFrame(float x, float y, float w, float h, float pulse) {
        x -= 4f;
        y -= 3f;
        w += 8f;
        h += 6f;
        GL11.glColor4f(0.35f, 0.85f, 1f, 0.12f * pulse);
        GL11.glBegin(GL11.GL_QUADS);
        quad(x, y, w, h);
        GL11.glEnd();
        GL11.glColor4f(0.35f, 0.85f, 1f, pulse);
        GL11.glBegin(GL11.GL_LINE_LOOP);
        quad(x, y, w, h);
        GL11.glEnd();
    }

    private static void drawTile(float x, float y, float w, float h, float wave) {
        Color c = Misc.getBrightPlayerColor();
        float r = c.getRed() / 255f, g = c.getGreen() / 255f, b = c.getBlue() / 255f;
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        for (int i = 3; i >= 1; i--) {
            float e = i * 2.5f;
            GL11.glColor4f(r, g, b, (0.035f + 0.045f * wave) / i);
            GL11.glBegin(GL11.GL_QUADS);
            quad(x - e, y - e, w + 2 * e, h + 2 * e);
            GL11.glEnd();
        }
        GL11.glColor4f(r, g, b, 0.05f + 0.07f * wave);
        GL11.glBegin(GL11.GL_QUADS);
        quad(x, y, w, h);
        GL11.glEnd();
        float o = 1f + 3f * (1f - wave);
        float bx = x - o, by = y - o, bw = w + 2 * o, bh = h + 2 * o;
        float len = Math.max(6f, Math.min(18f, Math.min(bw, bh) * 0.28f));
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glLineWidth(2f);
        GL11.glColor4f(r, g, b, 0.55f + 0.45f * wave);
        GL11.glBegin(GL11.GL_LINES);
        float[][] corners = {{bx, by, 1, 1}, {bx + bw, by, -1, 1}, {bx + bw, by + bh, -1, -1}, {bx, by + bh, 1, -1}};
        for (float[] k : corners) {
            GL11.glVertex2f(k[0], k[1]);
            GL11.glVertex2f(k[0] + k[2] * len, k[1]);
            GL11.glVertex2f(k[0], k[1]);
            GL11.glVertex2f(k[0], k[1] + k[3] * len);
        }
        GL11.glEnd();
    }

    static void render() {
        if (found.isEmpty() || ChatWindow.openOn != null) return;
        long t = System.currentTimeMillis();
        float wave = 0.5f + 0.5f * (float) Math.sin(t / 260.0);
        boolean glow = glow();
        if (glow) {
            for (Hit hit : found) {
                if (hit.kind == Kind.TILE) continue;
                try {
                    styleText(hit, wave);
                } catch (Throwable ignored) {
                }
            }
        }
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glLineWidth(2f);
        for (Hit hit : found) {
            if (glow && hit.kind != Kind.TILE) continue;
            try {
                if (!visible(hit.c)) continue;
                float[] v = visibleRect(hit);
                if (v == null) continue;
                scissor(v[4], v[5], v[6], v[7]);
                if (glow) drawTile(v[0], v[1], v[2], v[3], wave);
                else drawFrame(v[0], v[1], v[2], v[3], 0.55f + 0.45f * (float) Math.sin(t / 220.0));
                GL11.glDisable(GL11.GL_SCISSOR_TEST);
            } catch (Throwable ignored) {
                GL11.glDisable(GL11.GL_SCISSOR_TEST);
            }
        }
        GL11.glPopAttrib();
    }
}
