package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.ui.ButtonAPI;
import com.fs.starfarer.api.ui.CustomPanelAPI;
import com.fs.starfarer.api.ui.LabelAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.ui.UIComponentAPI;
import com.fs.starfarer.api.ui.UIPanelAPI;

import java.util.IdentityHashMap;
import java.util.Map;

final class UiText {
    private static final float W = 600f;
    private static final float H = 2000f;
    private static final int MAX_CHARS = 2500;
    private static final long TTL_MS = 300_000;

    private static final Map<Object, Object[]> cache = new IdentityHashMap<Object, Object[]>();
    private static int builtThisPass;

    private UiText() {
    }

    static void newPass() {
        builtThisPass = 0;
        if (cache.size() > 1500) cache.clear();
    }

    static String intel(IntelInfoPlugin i, boolean description, int maxBuilds) {
        long now = System.currentTimeMillis();
        Object[] c = cache.get(i);
        if (c != null && now - (Long) c[1] < TTL_MS) return (String) c[0];
        if (builtThisPass >= (c == null ? maxBuilds : maxBuilds / 2)) return c == null ? null : (String) c[0];
        builtThisPass++;
        String text = build(i, description);
        cache.put(i, new Object[]{text, now});
        return text;
    }

    static String fresh(IntelInfoPlugin i) {
        String text = build(i, true);
        cache.put(i, new Object[]{text, System.currentTimeMillis()});
        return text;
    }

    interface Painter {
        void paint(TooltipMakerAPI t) throws Exception;
    }

    static String render(Painter p) {
        StringBuilder sb = new StringBuilder();
        try {
            CustomPanelAPI panel = Global.getSettings().createCustom(W, H, null);
            TooltipMakerAPI t = panel.createUIElement(W, H, false);
            p.paint(t);
            collect(t, sb, 0);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        String s = sb.toString().trim();
        if (s.isEmpty()) return null;
        return s.length() > MAX_CHARS ? s.substring(0, MAX_CHARS) + "…" : s;
    }

    private static String build(IntelInfoPlugin i, boolean description) {
        StringBuilder sb = new StringBuilder();
        try {
            CustomPanelAPI panel = Global.getSettings().createCustom(W, H, null);
            TooltipMakerAPI info = panel.createUIElement(W, H, false);
            i.createIntelInfo(info, IntelInfoPlugin.ListInfoMode.INTEL);
            collect(info, sb, 0);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        if (description) {
            try {
                if (i.hasSmallDescription()) {
                    CustomPanelAPI panel = Global.getSettings().createCustom(W, H, null);
                    TooltipMakerAPI desc = panel.createUIElement(W, H, false);
                    i.createSmallDescription(desc, W, H);
                    if (sb.length() > 0) sb.append("\n--\n");
                    collect(desc, sb, 0);
                }
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        String s = sb.toString().trim();
        if (s.isEmpty()) return null;
        return s.length() > MAX_CHARS ? s.substring(0, MAX_CHARS) + "…" : s;
    }

    private static void collect(Object node, StringBuilder sb, int depth) {
        if (node == null || depth > 12 || sb.length() > MAX_CHARS) return;
        String t = null;
        if (node instanceof LabelAPI) t = ((LabelAPI) node).getText();
        else if (node instanceof ButtonAPI) t = ((ButtonAPI) node).getText();
        if (t != null) {
            t = t.trim();
            if (!t.isEmpty()) sb.append(t).append('\n');
            return;
        }
        if (node instanceof UIPanelAPI) {
            try {
                for (UIComponentAPI c : ((UIPanelAPI) node).getChildrenCopy2()) collect(c, sb, depth + 1);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
    }
}
