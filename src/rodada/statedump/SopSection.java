package rodada.statedump;

import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import data.scripts.managers.AoTDFactionManager;
import data.scripts.managers.FactionPolicySpecManager;
import data.scripts.models.BaseFactionPolicy;
import data.scripts.models.FactionPolicySpec;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

final class SopSection {
    private SopSection() {
    }

    static JSONObject seatsOfPower() throws Exception {
        AoTDFactionManager mgr = AoTDFactionManager.getInstance();
        if (mgr == null) return null;
        JSONObject o = new JSONObject();
        o.put("level", mgr.getEffectiveLevel());
        o.put("maxLevel", mgr.getMaxLevel());
        o.put("xp", mgr.getEffectiveXP());
        try {
            o.put("xpPerMonth", Math.round(mgr.getXpPointsPerMonth().getModifiedValue()));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        MarketAPI cap = mgr.getCapitalMarket();
        o.put("capital", cap == null ? "not declared" : cap.getName());
        try {
            o.put("policySlots", Math.round(mgr.availablePolicies.getModifiedValue()));
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        Set<String> active = new HashSet<String>();
        JSONArray cur = new JSONArray();
        for (BaseFactionPolicy p : mgr.getCurrentFactionPolicies()) {
            if (p.getSpec() == null) continue;
            active.add(p.getSpec().getId());
            cur.put(policy(p.getSpec(), p));
        }
        o.put("activePolicies", cur);
        JSONArray all = new JSONArray();
        for (FactionPolicySpec s : FactionPolicySpecManager.getFactionPolicySpecs().values()) {
            if (active.contains(s.getId())) continue;
            BaseFactionPolicy p = null;
            try {
                p = s.getPlugin();
                if (p != null && !p.showInUI()) continue;
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            all.put(policy(s, p));
        }
        o.put("otherPolicies", all);
        return o;
    }

    private static JSONObject policy(FactionPolicySpec s, final BaseFactionPolicy p) throws Exception {
        JSONObject o = new JSONObject();
        o.put("name", s.getName());
        if (s.getType() != null) o.put("type", s.getType().toString());
        if (p != null) {
            try {
                o.put("canUse", p.canUsePolicy());
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            String t = UiText.render(new UiText.Painter() {
                public void paint(TooltipMakerAPI tt) {
                    p.createTooltipDescription(tt);
                }
            });
            if (t != null) o.put("text", t);
        }
        if (!s.getIncompatiblePolicyIds().isEmpty()) {
            JSONArray inc = new JSONArray();
            for (String id : s.getIncompatiblePolicyIds()) {
                FactionPolicySpec o2 = FactionPolicySpecManager.getSpec(id);
                inc.put(o2 == null ? id : o2.getName());
            }
            o.put("incompatibleWith", inc);
        }
        return o;
    }
}
