package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.characters.OfficerDataAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.characters.SkillSpecAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.intel.PersonBountyIntel;
import com.fs.starfarer.api.impl.campaign.missions.hub.BaseHubMission;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONArray;
import org.json.JSONObject;

final class PersonLinks {
    private PersonLinks() {
    }

    static JSONArray missionsFor(PersonAPI p, CampaignFleetAPI fleet) {
        JSONArray a = new JSONArray();
        String name = p == null ? null : p.getNameString();
        if (name != null && name.trim().length() < 4) name = null;
        for (IntelInfoPlugin i : Global.getSector().getIntelManager().getIntel()) {
            try {
                if (i.isEnded() || i.isHidden()) continue;
                boolean match = false;
                JSONObject o = new JSONObject();
                if (i instanceof PersonBountyIntel) {
                    PersonBountyIntel b = (PersonBountyIntel) i;
                    if ((p != null && b.getPerson() == p) || (fleet != null && b.getFleet() == fleet)) match = true;
                    if (match) {
                        o.put("reward", Math.round(b.getBountyCredits()));
                        o.put("daysLeft", Math.round(b.getDuration() - b.getElapsedDays()));
                    }
                }
                if (!match && name != null) {
                    String text = UiText.intel(i, true, 40);
                    if (text != null && text.contains(name)) match = true;
                }
                if (!match) continue;
                o.put("intel", i.getSmallDescriptionTitle());
                o.put("type", i.getClass().getSimpleName());
                if (i instanceof BaseHubMission && ((BaseHubMission) i).getCreditsReward() > 0) o.put("reward", ((BaseHubMission) i).getCreditsReward());
                if (!o.has("reward")) o.put("rewardNote", "no reward field in the API for this intel type; read its text in intelDetails");
                a.put(o);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        return a;
    }

    static JSONObject describe(PersonAPI p) {
        if (p == null) return null;
        try {
            JSONObject o = new JSONObject();
            o.put("name", p.getNameString());
            if (p.getRank() != null) o.put("rank", p.getRank());
            if (p.getPost() != null) o.put("post", p.getPost());
            if (p.getFaction() != null) o.put("faction", p.getFaction().getDisplayName());
            if (p.getPersonalityAPI() != null) o.put("personality", p.getPersonalityAPI().getDisplayName());
            o.put("level", p.getStats().getLevel());
            CampaignFleetAPI pf = Global.getSector().getPlayerFleet();
            OfficerDataAPI od = pf.getFleetData().getOfficerData(p);
            if (od != null) {
                o.put("isYourOfficer", true);
                FleetMemberAPI m = pf.getFleetData().getMemberWithCaptain(p);
                if (m != null) o.put("commands", m.getShipName() + " (" + m.getHullSpec().getHullName() + ")");
                JSONArray sk = new JSONArray();
                for (com.fs.starfarer.api.characters.MutableCharacterStatsAPI.SkillLevelAPI s : p.getStats().getSkillsCopy()) {
                    SkillSpecAPI spec = s.getSkill();
                    if (s.getLevel() <= 0 || spec == null || spec.isAptitudeEffect()) continue;
                    sk.put(spec.getName() + (s.getLevel() >= 2 ? " (elite)" : ""));
                }
                o.put("skills", sk);
            }
            if (Misc.isMercenary(p)) {
                float dur = Global.getSettings().getFloat("officerMercContractDur");
                float since = Misc.getMercDaysSinceHired(p);
                o.put("mercenary", true);
                o.put("contractDays", Math.round(dur));
                o.put("daysSinceHired", Math.round(since));
                o.put("contractDaysLeft", Math.round(dur - since));
            }
            JSONArray ms = missionsFor(p, null);
            if (ms.length() > 0) o.put("missions", ms);
            return o;
        } catch (Throwable t) { Diag.swallow(t);
            return null;
        }
    }
}
