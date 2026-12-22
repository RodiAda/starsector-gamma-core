package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.impl.campaign.intel.bar.PortsideBarEvent;
import com.fs.starfarer.api.impl.campaign.intel.bar.events.BarEventManager;
import com.fs.starfarer.api.impl.campaign.intel.bar.events.BaseBarEvent;
import com.fs.starfarer.api.impl.campaign.intel.bar.events.BaseBarEventWithPerson;
import com.fs.starfarer.api.impl.campaign.missions.hub.BaseHubMission;
import com.fs.starfarer.api.impl.campaign.missions.hub.BaseMissionHub;
import com.fs.starfarer.api.impl.campaign.missions.hub.HubMission;
import com.fs.starfarer.api.impl.campaign.missions.hub.HubMissionBarEventWrapper;
import com.fs.starfarer.api.impl.campaign.missions.hub.MissionHub;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashSet;
import java.util.Set;

final class BarSection {
    private BarSection() {
    }

    static JSONObject missions(SectorAPI sector) throws Exception {
        MarketAPI market = MarketSection.currentMarket(sector);
        JSONObject o = new JSONObject();
        if (market != null) {
            o.put("market", market.getName());
            o.put("bar", bar(market));
        }
        o.put("contactOffers", contacts(sector, market));
        o.put("note", "Bar events are listed only after the bar was opened at this market; contact offers only after the contact's mission list was opened.");
        return o;
    }

    private static JSONArray bar(MarketAPI market) throws Exception {
        JSONArray a = new JSONArray();
        BarEventManager mgr = BarEventManager.getInstance();
        if (mgr == null) return a;
        for (PortsideBarEvent e : mgr.getActive().getItems()) {
            if (!(e instanceof BaseBarEvent)) continue;
            if (((BaseBarEvent) e).getShownAt() != market) continue;
            JSONObject eo = new JSONObject();
            eo.put("event", e.getBarEventId() != null ? e.getBarEventId() : e.getClass().getSimpleName());
            eo.put("class", e.getClass().getSimpleName());
            eo.put("daysLeft", Math.round(mgr.getActive().getRemaining(e)));
            if (e instanceof BaseBarEventWithPerson) {
                PersonAPI p = ((BaseBarEventWithPerson) e).getPerson();
                if (p != null) eo.put("person", person(p));
            }
            if (e instanceof HubMissionBarEventWrapper) {
                HubMission m = ((HubMissionBarEventWrapper) e).getMission();
                if (m != null) eo.put("mission", mission(m));
            }
            try {
                JSONObject f = fields(e);
                if (e instanceof HubMissionBarEventWrapper && ((HubMissionBarEventWrapper) e).getMission() != null) f.put("mission", fields(((HubMissionBarEventWrapper) e).getMission()));
                if (f.length() > 0) eo.put("fields", f);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            a.put(eo);
        }
        return a;
    }

    private static JSONObject fields(Object obj) throws Exception {
        JSONObject o = new JSONObject();
        for (java.util.Map.Entry<String, Object> e : Refl.namedFields(obj, "BaseBarEvent", "BaseBarEventWithPerson", "BaseHubMission").entrySet()) {
            if (o.length() >= 40) {
                Diag.note("BarSection.fields", "field list cut at 40");
                break;
            }
            Object out = simple(e.getValue());
            if (out != null && !o.has(e.getKey())) o.put(e.getKey(), out);
        }
        return o;
    }

    private static Object simple(Object v) {
        if (v == null) return null;
        if (v instanceof Number || v instanceof Boolean) return v;
        if (v instanceof String) return ((String) v).length() > 300 ? ((String) v).substring(0, 300) : v;
        if (v instanceof Enum) return v.toString();
        if (v instanceof com.fs.starfarer.api.campaign.econ.MarketAPI) return ((com.fs.starfarer.api.campaign.econ.MarketAPI) v).getName();
        if (v instanceof com.fs.starfarer.api.campaign.FactionAPI) return ((com.fs.starfarer.api.campaign.FactionAPI) v).getDisplayName();
        if (v instanceof com.fs.starfarer.api.campaign.SectorEntityToken) return ((com.fs.starfarer.api.campaign.SectorEntityToken) v).getName();
        if (v instanceof PersonAPI) return ((PersonAPI) v).getNameString();
        if (v instanceof com.fs.starfarer.api.fleet.FleetMemberAPI) return ((com.fs.starfarer.api.fleet.FleetMemberAPI) v).getHullSpec().getHullName();
        if (v instanceof java.util.Collection) {
            JSONArray a = new JSONArray();
            for (Object x : (java.util.Collection<?>) v) {
                Object s = simple(x);
                if (s != null) a.put(s);
                if (a.length() >= 25) { Diag.note("BarSection:106", "list cut at " + 25); break; }
            }
            return a.length() > 0 ? a : null;
        }
        return null;
    }

    private static JSONArray contacts(SectorAPI sector, MarketAPI market) throws Exception {
        Set<PersonAPI> people = new LinkedHashSet<PersonAPI>();
        if (market != null) people.addAll(market.getPeopleCopy());
        for (IntelInfoPlugin i : sector.getIntelManager().getIntel(com.fs.starfarer.api.impl.campaign.intel.contacts.ContactIntel.class)) {
            PersonAPI p = ((com.fs.starfarer.api.impl.campaign.intel.contacts.ContactIntel) i).getPerson();
            if (p != null) people.add(p);
        }
        JSONArray a = new JSONArray();
        for (PersonAPI p : people) {
            MissionHub hub = BaseMissionHub.get(p);
            if (!(hub instanceof BaseMissionHub)) continue;
            java.util.List<HubMission> offered = ((BaseMissionHub) hub).getOfferedMissions();
            if (offered == null || offered.isEmpty()) continue;
            JSONObject po = person(p);
            if (p.getMarket() != null) po.put("market", p.getMarket().getName());
            po.put("daysSinceOpened", Math.round(BaseMissionHub.getDaysSinceLastOpened(p)));
            JSONArray ms = new JSONArray();
            for (HubMission m : offered) ms.put(mission(m));
            po.put("offered", ms);
            a.put(po);
        }
        return a;
    }

    private static JSONObject person(PersonAPI p) throws Exception {
        JSONObject o = new JSONObject();
        o.put("name", p.getNameString());
        if (p.getFaction() != null) o.put("faction", p.getFaction().getDisplayName());
        if (p.getPost() != null) o.put("post", p.getPost());
        if (p.getRelToPlayer() != null) o.put("relation", p.getRelToPlayer().getLevel().getDisplayName());
        return o;
    }

    private static JSONObject mission(HubMission m) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", m.getMissionId());
        if (m.getBlurbText() != null) o.put("blurb", m.getBlurbText());
        if (m instanceof BaseHubMission) {
            BaseHubMission b = (BaseHubMission) m;
            try { o.put("name", b.getBaseName()); } catch (Throwable ignored) { Diag.swallow(ignored); }
            if (b.getCreditsReward() > 0) o.put("reward", b.getCreditsReward());
            if (b.getXPReward() > 0) o.put("xp", b.getXPReward());
            o.put("aborted", b.isMissionCreationAborted());
            if (!b.isMissionCreationAborted()) {
                String text = UiText.intel(b, true, 10);
                if (text != null) o.put("text", text);
            }
            try { o.put("quality", Json.round1(b.getQuality())); } catch (Throwable ignored) { Diag.swallow(ignored); }
            try {
                if (b.getPerson() != null) o.put("giver", b.getPerson().getNameString());
            } catch (Throwable ignored) { Diag.swallow(ignored); }
        }
        return o;
    }
}
