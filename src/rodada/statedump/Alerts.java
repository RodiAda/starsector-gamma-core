package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.ai.FleetAssignmentDataAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.ai.CampaignFleetAIAPI;
import com.fs.starfarer.api.campaign.ai.ModularFleetAIAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.util.Misc;
import org.lazywizard.lazylib.ui.LazyFont;
import org.lwjgl.opengl.GL11;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class Alerts {
    private static final long CHECK_MS = 1000;
    private static final String[] WATCHERS = {"IndEvo_Watchtower", "IndEvo_Lighthouse", "IndEvo_Searchlight"};
    private static long lastCheck;
    private static final Set<String> firedOnce = new HashSet<String>();
    private static final Map<String, Float> lastFired = new HashMap<String, Float>();
    private static final List<Banner> banners = new ArrayList<Banner>();
    private static LazyFont font;
    private static LocationAPI lastLocation;

    private static final class Banner {
        final String text;
        final long until;
        final boolean urgent;
        LazyFont.DrawableString d;

        Banner(String text, long until, boolean urgent) {
            this.text = text;
            this.until = until;
            this.urgent = urgent;
        }
    }

    private Alerts() {
    }

    static void check(SectorAPI sector) {
        long now = System.currentTimeMillis();
        if (now - lastCheck < CHECK_MS) return;
        lastCheck = now;
        if (!Cfg.b("sd_al_enabled", true) || sector == null || sector.getPlayerFleet() == null) return;
        if (sector.isPaused() && sector.getCampaignUI().isShowingDialog()) return;
        Set<String> active = new HashSet<String>();
        try {
            checkAll(sector, active);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        lastFired.keySet().retainAll(active);
    }

    private static void raise(SectorAPI sector, Set<String> active, String key, String text) {
        active.add(key);
        float day = sector.getClock().getDay() + sector.getClock().getMonth() * 31f + sector.getClock().getCycle() * 400f;
        Float last = lastFired.get(key);
        if (last != null && day - last < Cfg.i("sd_al_cooldownDays", 3)) return;
        lastFired.put(key, day);
        banners.add(new Banner(text, System.currentTimeMillis() + Cfg.i("sd_al_seconds", 12) * 1000L, false));
        while (banners.size() > 3) banners.remove(0);
        if (Cfg.b("sd_al_sound", true)) {
            try {
                Global.getSoundPlayer().playUISound("cr_allied_warning", 1f, 1f);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
    }

    static void emergency(SectorAPI sector, String key, String text) {
        if (!firedOnce.add(key)) return;
        banners.add(new Banner(text, System.currentTimeMillis() + Cfg.i("sd_al_seconds", 12) * 2500L, true));
        while (banners.size() > 3) banners.remove(0);
        try {
            sector.getCampaignUI().addMessage(text, Misc.getNegativeHighlightColor());
            if (Cfg.b("sd_al_sound", true)) Global.getSoundPlayer().playUISound("cr_allied_critical", 1f, 1f);
            if (Cfg.b("sd_al_emergencyPause", true) && sector.getCampaignUI().getCurrentInteractionDialog() == null) sector.setPaused(true);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }

    private static void checkAll(SectorAPI sector, Set<String> active) {
        CampaignFleetAPI pf = sector.getPlayerFleet();
        boolean docked = sector.getCampaignUI().getCurrentInteractionDialog() != null;
        if (Cfg.b("sd_al_raid", true) || Cfg.b("sd_al_crisis", true)) {
            try {
                ColonyThreats.check(sector);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        if (Cfg.b("sd_al_supplies", true)) {
            float perDay = pf.getLogistics().getTotalSuppliesPerDay();
            float days = perDay > 0 ? pf.getCargo().getSupplies() / perDay : 999f;
            if (days < Cfg.i("sd_al_suppliesDays", 10)) raise(sector, active, "supplies", "Supplies for " + Math.round(days) + " days left");
        }
        if (Cfg.b("sd_al_fuel", true) && !docked) {
            float perLY = pf.getLogistics().getFuelCostPerLightYear();
            float range = perLY > 0 ? pf.getCargo().getFuel() / perLY : 999f;
            float nearest = Float.MAX_VALUE;
            String where = null;
            for (MarketAPI m : sector.getEconomy().getMarketsCopy()) {
                if (m.isHidden() || m.getPrimaryEntity() == null || m.getFaction().isHostileTo(pf.getFaction())) continue;
                float d = Misc.getDistanceLY(pf.getLocationInHyperspace(), m.getPrimaryEntity().getLocationInHyperspace());
                if (d < nearest) {
                    nearest = d;
                    where = m.getName();
                }
            }
            if (where != null && nearest > 0.5f && range < nearest * Cfg.f("sd_al_fuelMargin", 1.3f)) {
                raise(sector, active, "fuel", "Fuel for " + Math.round(range * 10f) / 10f + " LY, nearest friendly market " + where + " is " + Math.round(nearest * 10f) / 10f + " LY away");
            }
        }
        LocationAPI loc = pf.getContainingLocation();
        if (Cfg.b("sd_al_pursuit", true) && loc != null) {
            float mine = Math.max(1f, pf.getEffectiveStrength());
            for (CampaignFleetAPI f : loc.getFleets()) {
                if (f == pf || f.isStationMode() || !f.isHostileTo(pf) || !f.isVisibleToPlayerFleet()) continue;
                if (!(f.getAI() instanceof ModularFleetAIAPI)) continue;
                ModularFleetAIAPI ai = (ModularFleetAIAPI) f.getAI();
                if (ai.getTacticalModule() == null || ai.getTacticalModule().getTarget() != pf) continue;
                float ratio = f.getEffectiveStrength() / mine;
                if (ratio >= Cfg.f("sd_al_pursuitRatio", 1.0f)) {
                    raise(sector, active, "pursuit:" + f.getId(), f.getFullName() + " is chasing you, strength " + Math.round(ratio * 100f) / 100f + "x yours");
                }
            }
        }
        if (Cfg.b("sd_al_artillery", true) && loc != null && Global.getSettings().getModManager().isModEnabled("IndEvo")) {
            float range = 4000f;
            Object r = Global.getSettings().getModManager().isModEnabled("lunalib") ? LunaBridge.get("IndEvo", "IndEvo_Artillery_WatchtowerRange", 4000f) : null;
            if (r instanceof Number) range = ((Number) r).floatValue();
            boolean hostileArtillery = false;
            for (SectorEntityToken e : loc.getAllEntities()) {
                String type = e.getCustomEntityType();
                if (type == null || e.getFaction() == null || !e.getFaction().isHostileTo(pf.getFaction())) continue;
                if ("IndEvo_ArtilleryStation".equals(type)) hostileArtillery = true;
                for (String w : WATCHERS) {
                    if (w.equals(type) && Misc.getDistance(e, pf) < range) {
                        raise(sector, active, "spotted:" + loc.getId(), "Hostile " + e.getName() + " sees you: artillery in " + loc.getName() + " can fire");
                    }
                }
            }
            if (hostileArtillery && loc != lastLocation) raise(sector, active, "artillery:" + loc.getId(), "Hostile artillery in " + loc.getName() + ": stay out of watchtower range");
            if (hostileArtillery) active.add("artillery:" + loc.getId());
        }
        lastLocation = loc;
        for (MarketAPI m : Misc.getPlayerMarkets(true)) {
            if (Cfg.b("sd_al_colonyStability", true) && m.getStabilityValue() <= Cfg.i("sd_al_stabilityAt", 2)) {
                raise(sector, active, "stability:" + m.getId(), m.getName() + ": stability " + Math.round(m.getStabilityValue()));
            }
            if (Cfg.b("sd_al_colonyAttack", true) && m.getContainingLocation() != null) {
                SectorEntityToken home = m.getPrimaryEntity();
                for (CampaignFleetAPI f : m.getContainingLocation().getFleets()) {
                    if (f == pf || f.isStationMode() || !f.getFaction().isHostileTo(m.getFaction())) continue;
                    if (targets(f, home, m)) {
                        raise(sector, active, "attack:" + m.getId() + ":" + f.getId(), m.getName() + " is under attack by " + f.getFullName());
                    }
                }
            }
        }
        if (Cfg.b("sd_al_cr", false)) {
            int at = Cfg.i("sd_al_crAt", 40);
            for (FleetMemberAPI fm : pf.getFleetData().getMembersListCopy()) {
                if (fm.isMothballed() || fm.isCivilian() || fm.getRepairTracker() == null) continue;
                if (fm.getRepairTracker().getCR() * 100f < at) {
                    raise(sector, active, "cr:" + fm.getId(), fm.getShipName() + " CR " + Math.round(fm.getRepairTracker().getCR() * 100f) + "%");
                }
            }
        }
        if (Cfg.b("sd_al_levelUp", false) && sector.getPlayerStats().getPoints() > 0) {
            raise(sector, active, "skills", sector.getPlayerStats().getPoints() + " unspent skill points");
        }
        if (Cfg.b("sd_al_cargoFull", false) && pf.getCargo().getSpaceUsed() >= pf.getCargo().getMaxCapacity() * 0.98f) {
            raise(sector, active, "cargo", "Cargo hold full");
        }
    }

    private static boolean targets(CampaignFleetAPI f, SectorEntityToken home, MarketAPI m) {
        CampaignFleetAIAPI ai = f.getAI();
        if (ai == null) return false;
        FleetAssignmentDataAPI a = ai.getCurrentAssignment();
        SectorEntityToken t = a == null ? null : a.getTarget();
        if (t != null && (t == home || t.getMarket() == m)) return true;
        if (ai instanceof ModularFleetAIAPI && ((ModularFleetAIAPI) ai).getTacticalModule() != null) {
            SectorEntityToken tt = ((ModularFleetAIAPI) ai).getTacticalModule().getTarget();
            return tt != null && tt.getMarket() == m;
        }
        return false;
    }

    static void draw() {
        if (banners.isEmpty() || ChatWindow.openOn != null) return;
        long now = System.currentTimeMillis();
        for (Iterator<Banner> it = banners.iterator(); it.hasNext(); ) if (it.next().until < now) it.remove();
        if (banners.isEmpty()) return;
        try {
            if (font == null) font = LazyFont.loadFont("graphics/fonts/insignia15LTaa.fnt");
            float sw = Global.getSettings().getScreenWidth(), sh = Global.getSettings().getScreenHeight();
            Color text = new Color(255, 225, 180), urgentText = new Color(255, 240, 235);
            float y = sh - 70f;
            for (Banner b : banners) {
                if (b.d == null) b.d = font.createText(b.text, b.urgent ? urgentText : text, 16f, 700f);
                float w = b.d.getWidth() + 36f, h = b.d.getHeight() + 14f, x = (sw - w) / 2f;
                float fade = Math.min(1f, (b.until - now) / 800f);
                GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
                GL11.glDisable(GL11.GL_TEXTURE_2D);
                GL11.glEnable(GL11.GL_BLEND);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GL11.glColor4f(b.urgent ? 0.38f : 0.08f, b.urgent ? 0.03f : 0.04f, 0.02f, (b.urgent ? 0.92f : 0.85f) * fade);
                GL11.glBegin(GL11.GL_QUADS);
                GL11.glVertex2f(x, y - h);
                GL11.glVertex2f(x + w, y - h);
                GL11.glVertex2f(x + w, y);
                GL11.glVertex2f(x, y);
                GL11.glEnd();
                float pulse = 0.6f + 0.4f * (float) Math.sin(now / 200.0);
                GL11.glColor4f(1f, b.urgent ? 0.1f : 0.45f, b.urgent ? 0.1f : 0.15f, pulse * fade);
                GL11.glBegin(GL11.GL_QUADS);
                GL11.glVertex2f(x, y - h);
                GL11.glVertex2f(x + 5f, y - h);
                GL11.glVertex2f(x + 5f, y);
                GL11.glVertex2f(x, y);
                GL11.glEnd();
                GL11.glPopAttrib();
                b.d.draw(x + 20f, y - 7f);
                y -= h + 6f;
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }
}
