package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.impl.campaign.DModManager;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.special.ShipRecoverySpecial;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.ui.ButtonAPI;
import com.fs.starfarer.api.ui.LabelAPI;
import com.fs.starfarer.api.ui.UIComponentAPI;
import com.fs.starfarer.api.ui.UIPanelAPI;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

final class DialogSection {
    private static final int MAX_PARAGRAPHS = 40;
    private static final int MAX_DEPTH = 8;

    private DialogSection() {
    }

    static JSONObject dialog(SectorAPI sector) throws Exception {
        InteractionDialogAPI d = sector.getCampaignUI().getCurrentInteractionDialog();
        if (d == null) return null;
        JSONObject o = new JSONObject();
        if (d.getInteractionTarget() != null) o.put("target", d.getInteractionTarget().getName());
        if (d.getPlugin() != null) o.put("plugin", d.getPlugin().getClass().getSimpleName());
        if (d.getInteractionTarget() != null && d.getInteractionTarget().getActivePerson() != null) {
            JSONObject who = PersonLinks.describe(d.getInteractionTarget().getActivePerson());
            if (who != null) o.put("talkingTo", who);
        }
        if (d.getInteractionTarget() instanceof com.fs.starfarer.api.campaign.CampaignFleetAPI) {
            com.fs.starfarer.api.campaign.CampaignFleetAPI tf = (com.fs.starfarer.api.campaign.CampaignFleetAPI) d.getInteractionTarget();
            JSONArray ms = PersonLinks.missionsFor(tf.getCommander(), tf);
            if (ms.length() > 0) o.put("targetFleetMissions", ms);
        }
        List<String> text = new ArrayList<String>();
        collectLabels(d.getTextPanel(), text, 0);
        JSONArray t = new JSONArray();
        for (int i = Math.max(0, text.size() - MAX_PARAGRAPHS); i < text.size(); i++) t.put(text.get(i));
        o.put("text", t);
        JSONArray options = new JSONArray();
        collectButtons(d.getOptionPanel(), options, 0);
        o.put("options", options);
        if (options.toString().toLowerCase().contains("recover")) {
            JSONArray rec = derelictRecovery(d.getInteractionTarget());
            if (rec != null) o.put("recoverableDerelicts", rec);
        }
        return o;
    }

    private static JSONArray derelictRecovery(SectorEntityToken target) throws Exception {
        if (target == null) return null;
        Object special = Misc.getSalvageSpecial(target);
        if (!(special instanceof ShipRecoverySpecial.ShipRecoverySpecialData)) return null;
        JSONArray a = new JSONArray();
        for (ShipRecoverySpecial.PerShipData sd : ((ShipRecoverySpecial.ShipRecoverySpecialData) special).ships) {
            ShipVariantAPI v = sd.variant != null ? sd.variant : sd.variantId != null ? Global.getSettings().getVariant(sd.variantId) : null;
            if (v == null) continue;
            ShipHullSpecAPI h = v.getHullSpec();
            JSONObject s = new JSONObject();
            s.put("hull", h.getHullName());
            s.put("size", h.getHullSize().name());
            s.put("variant", v.getDisplayName());
            s.put("condition", sd.condition.name());
            int existing = DModManager.getNumDMods(v);
            int[] add = sd.addDmods ? dmodsForCondition(sd.condition) : new int[]{0, 0};
            s.put("expectedDMods", existing + add[0] == existing + add[1] ? String.valueOf(existing + add[0]) : (existing + add[0]) + "-" + (existing + add[1]));
            s.put("dp", Math.round(h.getSuppliesToRecover()));
            s.put("suppliesPerMonth", Math.round(h.getSuppliesPerMonth()));
            s.put("baseValue", Math.round(h.getBaseValue()));
            s.put("cargo", Math.round(h.getCargo()));
            s.put("fuel", Math.round(h.getFuel()));
            s.put("minCrew", Math.round(h.getMinCrew()));
            s.put("civilian", h.isCivilianNonCarrier());
            if (sd.shipName != null && ShipRecoverySpecial.isNameKnown(sd.condition)) s.put("name", sd.shipName);
            a.put(s);
        }
        return a;
    }

    private static int[] dmodsForCondition(ShipRecoverySpecial.ShipCondition c) {
        switch (c) {
            case PRISTINE: return new int[]{0, 0};
            case GOOD: return new int[]{1, 1};
            case AVERAGE: return new int[]{1, 2};
            case BATTERED: return new int[]{2, 3};
            default: return new int[]{3, 4};
        }
    }

    private static void collectLabels(Object node, List<String> out, int depth) {
        if (node == null || depth > MAX_DEPTH) return;
        if (node instanceof LabelAPI) {
            String s = ((LabelAPI) node).getText();
            if (s != null && !s.trim().isEmpty()) out.add(s.trim());
            return;
        }
        if (node instanceof UIPanelAPI) {
            for (UIComponentAPI c : ((UIPanelAPI) node).getChildrenCopy2()) collectLabels(c, out, depth + 1);
        }
    }

    private static void collectButtons(Object node, JSONArray out, int depth) throws Exception {
        if (node == null || depth > MAX_DEPTH) return;
        if (node instanceof ButtonAPI) {
            ButtonAPI b = (ButtonAPI) node;
            String s = b.getText();
            if (s != null && !s.trim().isEmpty()) out.put(b.isEnabled() ? s.trim() : s.trim() + " [disabled]");
            return;
        }
        if (node instanceof LabelAPI) return;
        if (node instanceof UIPanelAPI) {
            for (UIComponentAPI c : ((UIPanelAPI) node).getChildrenCopy2()) collectButtons(c, out, depth + 1);
        } else {
            String s = Refl.text(node);
            if (s != null && !s.trim().isEmpty()) out.put(s.trim());
        }
    }
}
