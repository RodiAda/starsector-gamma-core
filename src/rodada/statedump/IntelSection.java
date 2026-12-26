package rodada.statedump;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.intel.PersonBountyIntel;
import com.fs.starfarer.api.impl.campaign.intel.raid.RaidIntel;
import com.fs.starfarer.api.impl.campaign.missions.hub.BaseHubMission;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Set;

final class IntelSection {
    private static final int MAX_INTEL = 400;

    private IntelSection() {
    }

    static JSONArray intel(SectorAPI sector) throws Exception {
        java.util.List<IntelInfoPlugin> first = new java.util.ArrayList<IntelInfoPlugin>();
        java.util.List<IntelInfoPlugin> rest = new java.util.ArrayList<IntelInfoPlugin>();
        java.util.List<IntelInfoPlugin> all = new java.util.ArrayList<IntelInfoPlugin>(sector.getIntelManager().getIntel());
        java.util.Collections.reverse(all);
        for (IntelInfoPlugin i : all) {
            try {
                if (i.isEnded() || i.isHidden()) continue;
                String n = i.getClass().getSimpleName();
                if (n.equals("CodexUpdateIntel") || n.equals("SimUpdateIntel")) continue;
                java.util.Set<String> tags = i.getIntelTags(null);
                boolean mission = i.isImportant() || i instanceof com.fs.starfarer.api.impl.campaign.missions.hub.BaseHubMission
                        || (tags != null && (tags.contains(com.fs.starfarer.api.impl.campaign.ids.Tags.INTEL_ACCEPTED)
                        || tags.contains(com.fs.starfarer.api.impl.campaign.ids.Tags.INTEL_MISSIONS)
                        || tags.contains(com.fs.starfarer.api.impl.campaign.ids.Tags.INTEL_STORY)
                        || tags.contains(com.fs.starfarer.api.impl.campaign.ids.Tags.INTEL_BOUNTY)));
                (mission ? first : rest).add(i);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        first.addAll(rest);
        JSONArray a = new JSONArray();
        for (IntelInfoPlugin i : first) {
            if (a.length() >= MAX_INTEL) {
                Diag.note("IntelSection.list", "intel list cut at " + MAX_INTEL + " of " + first.size());
                break;
            }
            try {
                JSONObject o = one(i);
                if (i instanceof com.fs.starfarer.api.impl.campaign.missions.hub.BaseHubMission) o.put("mission", true);
                a.put(o);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        return a;
    }

    static JSONArray details(SectorAPI sector) throws Exception {
        JSONArray a = new JSONArray();
        for (IntelInfoPlugin i : sector.getIntelManager().getIntel()) {
            try {
                if (i.isEnded() || i.isHidden()) continue;
                JSONObject o = new JSONObject();
                o.put("title", i.getSmallDescriptionTitle());
                o.put("type", i.getClass().getSimpleName());
                String text = UiText.intel(i, true, 40);
                if (text != null) o.put("text", text);
                a.put(o);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        return a;
    }

    private static JSONObject one(final IntelInfoPlugin i) throws Exception {
        final JSONObject o = new JSONObject();
        o.put("title", i.getSmallDescriptionTitle());
        o.put("type", i.getClass().getSimpleName());
        if (i.isImportant()) o.put("important", true);
        Set<String> tags = null;
        try {
            tags = i.getIntelTags(null);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        if (tags != null) o.put("tags", new JSONArray(tags));
        try {
            SectorEntityToken loc = i.getMapLocation(null);
            if (loc != null) o.put("location", Json.where(loc));
        } catch (NullPointerException expected) {
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        float frac = i.getTimeRemainingFraction();
        if (frac > 0f && frac < 1f) o.put("timeRemaining%", Math.round(frac * 100f));
        if (i instanceof BaseHubMission) {
            BaseHubMission h = (BaseHubMission) i;
            if (h.getCreditsReward() > 0) o.put("reward", h.getCreditsReward());
            if (h.getPerson() != null) o.put("contact", h.getPerson().getNameString());
        }
        if (i instanceof PersonBountyIntel) {
            PersonBountyIntel b = (PersonBountyIntel) i;
            o.put("reward", Math.round(b.getBountyCredits()));
            o.put("daysLeft", Math.round(b.getDuration() - b.getElapsedDays()));
            CampaignFleetAPI f = b.getFleet();
            if (f != null) o.put("targetFleetPoints", f.getFleetPoints());
            if (b.getPerson() != null) o.put("target", b.getPerson().getNameString());
        }
        if (i instanceof com.fs.starfarer.api.impl.campaign.intel.bases.PirateBaseIntel) {
            try {
                com.fs.starfarer.api.impl.campaign.intel.bases.PirateBaseIntel pb = (com.fs.starfarer.api.impl.campaign.intel.bases.PirateBaseIntel) i;
                if (pb.getTier() != null) o.put("tier", pb.getTier().name());
                SectorEntityToken ent = pb.getEntity();
                if (ent != null && !ent.isDiscoverable() && pb.getMarket() != null) {
                    CampaignFleetAPI st = com.fs.starfarer.api.util.Misc.getStationFleet(pb.getMarket());
                    if (st != null) {
                        JSONArray hulls = new JSONArray();
                        float str = 0f;
                        for (com.fs.starfarer.api.fleet.FleetMemberAPI fm : st.getFleetData().getMembersListCopy()) {
                            hulls.put(fm.getHullSpec().getHullName());
                            str += com.fs.starfarer.api.util.Misc.getMemberStrength(fm);
                        }
                        o.put("station", hulls);
                        o.put("stationStrength", Math.round(str));
                    }
                } else o.put("located", false);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        if (i instanceof RaidIntel) {
            RaidIntel r = (RaidIntel) i;
            if (r.getFaction() != null) o.put("byFaction", r.getFaction().getDisplayName());
            if (r.getSystem() != null) o.put("targetSystem", r.getSystem().getName());
            o.put("etaDays", Math.round(r.getETA()));
        }
        if (i instanceof com.fs.starfarer.api.impl.campaign.intel.group.FleetGroupIntel && tags != null
                && tags.contains(com.fs.starfarer.api.impl.campaign.ids.Tags.INTEL_COLONIES)) {
            o.put("locationNote", "location is where the fleets start, the target is in text");
            String text = UiText.fresh(i);
            if (text != null) o.put("text", text);
        }
        if (ModSections.enabled("nexerelin")) {
            Json.put(o, "nex", new Json.Section() { public Object get() throws Exception { return NexIntel.describe(i); } });
        }
        return o;
    }
}
