package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.PersistentUIDataAPI;
import com.fs.starfarer.api.campaign.listeners.CampaignInputListener;
import com.fs.starfarer.api.characters.AbilityPlugin;
import com.fs.starfarer.api.input.InputEventAPI;
import org.lwjgl.input.Keyboard;

import java.util.List;

final class ShiftDigitFix implements CampaignInputListener {
    public int getListenerInputPriority() {
        return 0;
    }

    public void processCampaignInputPreCore(List<InputEventAPI> events) {
        if (Global.getSector().getCampaignUI().getCurrentInteractionDialog() != null) return;
        if (Global.getSector().getCampaignUI().getCurrentCoreTab() != null) return;
        for (InputEventAPI e : events) {
            if (e.isConsumed() || !e.isKeyDownEvent() || e.isRepeat() || !e.isShiftDown()) continue;
            int slot = slotFor(e.getEventValue());
            if (slot < 0) continue;
            if (press(slot)) e.consume();
        }
    }

    private static int slotFor(int key) {
        switch (key) {
            case Keyboard.KEY_AT:
                return 1;
            case Keyboard.KEY_SEMICOLON:
                return 3;
            case Keyboard.KEY_CIRCUMFLEX:
            case Keyboard.KEY_COLON:
                return 5;
            default:
                return -1;
        }
    }

    private static boolean press(int slotId) {
        try {
            CampaignFleetAPI pf = Global.getSector().getPlayerFleet();
            boolean hyper = pf.isInHyperspace();
            for (PersistentUIDataAPI.AbilitySlotAPI s : Global.getSector().getUIData().getAbilitySlotsAPI().getCurrSlotsCopy()) {
                if (s.getSlotId() != slotId) continue;
                String id = hyper && s.getInHyperAbilityId() != null ? s.getInHyperAbilityId() : s.getAbilityId();
                if (id == null) return false;
                AbilityPlugin ab = pf.getAbility(id);
                if (ab == null || !ab.isUsable() && !ab.isActiveOrInProgress()) return false;
                ab.pressButton();
                return true;
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        return false;
    }

    public void processCampaignInputPreFleetControl(List<InputEventAPI> events) {
    }

    public void processCampaignInputPostCore(List<InputEventAPI> events) {
    }
}
