package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.AsteroidAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.JumpPointAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.ui.PositionAPI;
import com.fs.starfarer.api.util.Misc;
import org.lazywizard.lazylib.ui.LazyFont;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class MapMarkers {
    private static final long SCAN_MS = 500;
    private static long lastScan;
    private static List<Mark> marks = new ArrayList<Mark>();
    private static LazyFont font;
    private static final Map<String, LazyFont.DrawableString> labels = new HashMap<String, LazyFont.DrawableString>();

    private static final class Mark {
        final SectorEntityToken e;
        final String label;
        final boolean via;

        Mark(SectorEntityToken e, String label, boolean via) {
            this.e = e;
            this.label = label;
            this.via = via;
        }
    }

    private MapMarkers() {
    }

    private static boolean match(String s) {
        return s != null && (Route.isTarget(s) || Highlighter.matchesMap(s));
    }

    private static boolean matches(SectorEntityToken e) {
        if (match(e.getName())) return true;
        MarketAPI m = e.getMarket();
        return m != null && !m.isPlanetConditionMarketOnly() && match(m.getName());
    }

    private static boolean candidate(SectorEntityToken e) {
        if (e instanceof AsteroidAPI || e instanceof CampaignFleetAPI) return false;
        return e instanceof PlanetAPI || e instanceof JumpPointAPI || e.getMarket() != null || e.getCustomEntityType() != null;
    }

    private static SectorEntityToken remoteTarget(StarSystemAPI sys) {
        for (MarketAPI m : Global.getSector().getEconomy().getMarkets(sys)) {
            if (m.isHidden() || m.getPrimaryEntity() == null) continue;
            if (match(m.getName()) || match(m.getPrimaryEntity().getName())) return m.getPrimaryEntity();
        }
        for (SectorEntityToken e : sys.getCustomEntities()) {
            if (e.isDiscoverable() || e.hasTag("non_clickable")) continue;
            if (match(e.getName())) return e;
        }
        for (com.fs.starfarer.api.campaign.PlanetAPI p : sys.getPlanets()) {
            if (p.isStar()) continue;
            if (match(p.getName())) return p;
        }
        return null;
    }

    private static void scan() {
        List<Mark> out = new ArrayList<Mark>();
        if (Highlighter.mapTargets().isEmpty() && !Route.active()) {
            marks = out;
            return;
        }
        CampaignFleetAPI pf = Global.getSector().getPlayerFleet();
        LocationAPI here = pf.getContainingLocation();
        if (here == null) {
            marks = out;
            return;
        }
        for (SectorEntityToken e : here.getAllEntities()) {
            if (candidate(e) && matches(e)) out.add(new Mark(e, e.getName(), false));
        }
        List<StarSystemAPI> remote = new ArrayList<StarSystemAPI>();
        for (StarSystemAPI sys : Global.getSector().getStarSystems()) {
            if (sys == here) continue;
            boolean hit = match(sys.getBaseName()) || match(sys.getName());
            String what = sys.getBaseName();
            SectorEntityToken target = null;
            if (!hit) {
                SectorEntityToken t = remoteTarget(sys);
                if (t != null) {
                    hit = true;
                    target = t;
                    what = (t.getMarket() != null && !t.getMarket().isPlanetConditionMarketOnly() ? t.getMarket().getName() : t.getName()) + " (" + sys.getBaseName() + ")";
                }
            }
            if (hit) {
                remote.add(sys);
                if (here.isHyperspace()) {
                    SectorEntityToken well = well(here, sys, target);
                    if (well != null) out.add(new Mark(well, what, false));
                }
                else if (!here.isHyperspace()) {
                    SectorEntityToken jp = nearestExit(here, pf);
                    if (jp != null) out.add(new Mark(jp, "to " + what, true));
                }
            }
        }
        marks = out;
    }

    private static SectorEntityToken well(LocationAPI hyper, StarSystemAPI sys, SectorEntityToken target) {
        SectorEntityToken star = null, any = null;
        for (SectorEntityToken e : hyper.getJumpPoints()) {
            if (!(e instanceof JumpPointAPI)) continue;
            JumpPointAPI jp = (JumpPointAPI) e;
            boolean into = jp.getDestinationStarSystem() == sys;
            if (!into && jp.getDestinations() != null) {
                for (JumpPointAPI.JumpDestination d : jp.getDestinations()) {
                    if (d.getDestination() != null && d.getDestination().getContainingLocation() == sys) into = true;
                }
            }
            if (!into) continue;
            if (target != null && jp.getDestinationVisualEntity() == target) return jp;
            if (target != null && jp.getDestinations() != null) {
                for (JumpPointAPI.JumpDestination d : jp.getDestinations()) {
                    SectorEntityToken t = d.getDestination();
                    if (t != null && (t == target || t.getOrbitFocus() == target)) return jp;
                }
            }
            if (jp.isStarAnchor() && star == null) star = jp;
            if (any == null) any = jp;
        }
        if (star != null) return star;
        if (any != null) return any;
        return sys.getHyperspaceAnchor();
    }

    private static SectorEntityToken nearestExit(LocationAPI here, CampaignFleetAPI pf) {
        SectorEntityToken best = null;
        float bd = Float.MAX_VALUE;
        for (SectorEntityToken e : here.getJumpPoints()) {
            float d = Misc.getDistance(e, pf);
            if (d < bd) {
                bd = d;
                best = e;
            }
        }
        return best;
    }

    static void render(ViewportAPI vp) {
        try {
            long now = System.currentTimeMillis();
            if (now - lastScan > SCAN_MS) {
                lastScan = now;
                scan();
            }
            if (marks.isEmpty() || vp == null || ChatWindow.openOn != null) return;
            CampaignUIAPI ui = Global.getSector().getCampaignUI();
            if (ui.isShowingDialog() || ui.isShowingMenu() || ui.getCurrentCoreTab() != null) return;
            ViewportAPI world = Global.getSector().getViewport();
            draw(world != null ? world : vp, now);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }

    private static void draw(ViewportAPI vp, long now) {
        float sw = Global.getSettings().getScreenWidth(), sh = Global.getSettings().getScreenHeight();
        float wave = 0.5f + 0.5f * (float) Math.sin(now / 420.0);
        float spin = (now % 12000L) / 12000f * (float) (2 * Math.PI);
        Color c = Misc.getBrightPlayerColor();
        float r = c.getRed() / 255f, g = c.getGreen() / 255f, b = c.getBlue() / 255f;
        Vector2f me = Global.getSector().getPlayerFleet().getLocation();
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glHint(GL11.GL_LINE_SMOOTH_HINT, GL11.GL_NICEST);
        List<float[]> texts = new ArrayList<float[]>();
        List<String> textLabels = new ArrayList<String>();
        for (Mark m : marks) {
            Vector2f loc = m.e.getLocation();
            float mult = vp.getViewMult();
            float x = (loc.x - vp.getLLX()) / mult, y = (loc.y - vp.getLLY()) / mult;
            float rad = Math.max(16f, m.e.getRadius() / mult + 12f);
            boolean on = x > -rad && x < sw + rad && y > -rad && y < sh + rad;
            if (on) {
                brackets(x, y, rad + 3f * wave, spin, r, g, b, 0.55f + 0.35f * wave, m.via);
                texts.add(new float[]{x, y - rad - 10f});
                textLabels.add(m.label);
            } else {
                float cx = sw / 2f, cy = sh / 2f, dx = x - cx, dy = y - cy;
                float t = Math.min((sw / 2f - 60f) / Math.max(1e-3f, Math.abs(dx)), (sh / 2f - 60f) / Math.max(1e-3f, Math.abs(dy)));
                float ex = cx + dx * t, ey = cy + dy * t;
                float ang = (float) Math.atan2(dy, dx);
                chevron(ex, ey, ang, r, g, b, 0.5f + 0.4f * wave);
                float ox = -(float) Math.cos(ang) * 24f, oy = -(float) Math.sin(ang) * 24f;
                texts.add(new float[]{ex + ox, ey + oy + 6f});
                float ly = Misc.getDistance(me, loc) / 2000f;
                textLabels.add(m.label + (ly >= 0.1f ? "  " + Math.round(ly * 10f) / 10f + " LY" : ""));
            }
        }
        GL11.glPopAttrib();
        try {
            if (font == null) font = LazyFont.loadFont("graphics/fonts/insignia15LTaa.fnt");
            for (int i = 0; i < texts.size(); i++) {
                String s = textLabels.get(i);
                LazyFont.DrawableString d = labels.get(s);
                if (d == null) {
                    if (labels.size() > 50) labels.clear();
                    d = font.createText(s, c, 14f);
                    labels.put(s, d);
                }
                d.setBaseColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 230));
                d.draw(texts.get(i)[0] - d.getWidth() / 2f, texts.get(i)[1]);
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }

    private static Object mapWidget;
    private static long mapFound;
    private static int mapLogs;

    private static Object findMap(Object node, int depth) {
        if (node == null || depth > 16) return null;
        if (Refl.call(node, "getFactor") instanceof Float && Boolean.FALSE.equals(Refl.call(node, "isRadarMode"))
                && Refl.call(node, "getLocation") instanceof LocationAPI) return node;
        if (node instanceof com.fs.starfarer.api.ui.UIPanelAPI) {
            for (com.fs.starfarer.api.ui.UIComponentAPI c : ((com.fs.starfarer.api.ui.UIPanelAPI) node).getChildrenCopy2()) {
                Object r = findMap(c, depth + 1);
                if (r != null) return r;
            }
        }
        return null;
    }

    static void renderMap() {
        try {
            CampaignUIAPI ui = Global.getSector().getCampaignUI();
            if (ui.getCurrentCoreTab() != com.fs.starfarer.api.campaign.CoreUITabId.MAP || ChatWindow.openOn != null) {
                mapWidget = null;
                return;
            }
            if (Highlighter.mapTargets().isEmpty() && !Route.active()) return;
            long now = System.currentTimeMillis();
            if (mapWidget == null || now - mapFound > 1000) {
                mapWidget = findMap(CoreHook.coreUI(), 0);
                mapFound = now;
            }
            if (!(mapWidget instanceof com.fs.starfarer.api.ui.UIComponentAPI)) return;
            LocationAPI loc = (LocationAPI) Refl.call(mapWidget, "getLocation");
            if (loc == null) return;
            List<SectorEntityToken> ents = new ArrayList<SectorEntityToken>();
            List<String> names = new ArrayList<String>();
            if (loc.isHyperspace()) {
                for (StarSystemAPI sys : Global.getSector().getStarSystems()) {
                    String what = null;
                    if (match(sys.getBaseName()) || match(sys.getName())) what = sys.getBaseName();
                    else {
                        SectorEntityToken t = remoteTarget(sys);
                        if (t != null) what = (t.getMarket() != null && !t.getMarket().isPlanetConditionMarketOnly() ? t.getMarket().getName() : t.getName()) + " (" + sys.getBaseName() + ")";
                    }
                    if (what != null && sys.getHyperspaceAnchor() != null) {
                        ents.add(sys.getHyperspaceAnchor());
                        names.add(what);
                    }
                }
            } else {
                for (SectorEntityToken e : loc.getAllEntities()) {
                    if (candidate(e) && matches(e)) {
                        ents.add(e);
                        names.add(e.getName());
                    }
                }
            }
            if (ents.isEmpty()) return;
            PositionAPI pos = ((com.fs.starfarer.api.ui.UIComponentAPI) mapWidget).getPosition();
            float k = Global.getSettings().getScreenScaleMult();
            Color c = Misc.getBrightPlayerColor();
            float r = c.getRed() / 255f, g = c.getGreen() / 255f, b = c.getBlue() / 255f;
            float wave = 0.5f + 0.5f * (float) Math.sin(now / 420.0);
            float spin = (now % 12000L) / 12000f * (float) (2 * Math.PI);
            List<float[]> at = new ArrayList<float[]>();
            GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glScissor((int) (pos.getX() * k), (int) (pos.getY() * k), (int) (pos.getWidth() * k), (int) (pos.getHeight() * k));
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glEnable(GL11.GL_LINE_SMOOTH);
            for (int i = 0; i < ents.size(); i++) {
                Vector2f l = ents.get(i).getLocation();
                Object o = Refl.call2f(mapWidget, "getScreenLocation", l.x, l.y);
                if (!(o instanceof Vector2f)) continue;
                Vector2f p = (Vector2f) o;
                if (mapLogs < 3) {
                    mapLogs++;
                    Global.getLogger(MapMarkers.class).info("map marker " + names.get(i) + " world=" + l + " screen=" + p + " widget=" + pos.getX() + "," + pos.getY() + " " + pos.getWidth() + "x" + pos.getHeight() + " k=" + k);
                }
                brackets(p.x, p.y, 16f + 3f * wave, spin, r, g, b, 0.6f + 0.35f * wave, false);
                at.add(new float[]{p.x, p.y - 30f, i});
            }
            GL11.glPopAttrib();
            if (font == null) font = LazyFont.loadFont("graphics/fonts/insignia15LTaa.fnt");
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glScissor((int) (pos.getX() * k), (int) (pos.getY() * k), (int) (pos.getWidth() * k), (int) (pos.getHeight() * k));
            for (float[] a : at) {
                String s = names.get((int) a[2]);
                LazyFont.DrawableString d = labels.get(s);
                if (d == null) {
                    if (labels.size() > 50) labels.clear();
                    d = font.createText(s, c, 14f);
                    labels.put(s, d);
                }
                d.draw(a[0] - d.getWidth() / 2f, a[1]);
            }
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
        } catch (Throwable ignored) { Diag.swallow(ignored);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
        }
    }

    private static void brackets(float x, float y, float rad, float spin, float r, float g, float b, float a, boolean dashed) {
        int arcs = dashed ? 8 : 4;
        float span = (float) (2 * Math.PI / arcs) * (dashed ? 0.45f : 0.6f);
        for (int pass = 0; pass < 2; pass++) {
            GL11.glLineWidth(pass == 0 ? 4f : 1.5f);
            GL11.glColor4f(r, g, b, pass == 0 ? a * 0.15f : a);
            for (int i = 0; i < arcs; i++) {
                double start = spin + 2 * Math.PI * i / arcs;
                GL11.glBegin(GL11.GL_LINE_STRIP);
                for (int j = 0; j <= 10; j++) {
                    double t = start + span * j / 10.0;
                    GL11.glVertex2f(x + (float) Math.cos(t) * rad, y + (float) Math.sin(t) * rad);
                }
                GL11.glEnd();
            }
        }
    }

    private static void chevron(float x, float y, float ang, float r, float g, float b, float a) {
        float c = (float) Math.cos(ang), s = (float) Math.sin(ang);
        float len = 9f, w = 7f;
        for (int pass = 0; pass < 2; pass++) {
            GL11.glLineWidth(pass == 0 ? 4f : 1.5f);
            GL11.glColor4f(r, g, b, pass == 0 ? a * 0.15f : a);
            for (int k = 0; k < 2; k++) {
                float ox = -c * k * 6f, oy = -s * k * 6f;
                GL11.glBegin(GL11.GL_LINE_STRIP);
                GL11.glVertex2f(x + ox - c * len / 2f - s * w, y + oy - s * len / 2f + c * w);
                GL11.glVertex2f(x + ox + c * len / 2f, y + oy + s * len / 2f);
                GL11.glVertex2f(x + ox - c * len / 2f + s * w, y + oy - s * len / 2f - c * w);
                GL11.glEnd();
            }
        }
    }
}
