package rodada.statedump;

import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.InteractionDialogPlugin;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.combat.EngagementResultAPI;

import java.util.Map;

final class ChatHostDialog implements InteractionDialogPlugin {
    private InteractionDialogAPI dialog;
    private boolean opened;
    private boolean closing;

    @Override
    public void init(InteractionDialogAPI dialog) {
        this.dialog = dialog;
        dialog.getOptionPanel().addOption("Close", "close");
    }

    @Override
    public void optionSelected(String optionText, Object optionData) {
        closing = true;
        dialog.dismiss();
    }

    @Override
    public void optionMousedOver(String optionText, Object optionData) {
    }

    @Override
    public void advance(float amount) {
        if (!opened) {
            opened = true;
            ChatWindow.open(dialog, true);
            return;
        }
        ChatWindow.reopenIfPending();
        if (!ChatWindow.showing && !closing && !ChatWindow.cancelled) ChatWindow.open(dialog, true);
    }

    @Override
    public void backFromEngagement(EngagementResultAPI battleResult) {
    }

    @Override
    public Object getContext() {
        return null;
    }

    @Override
    public Map<String, MemoryAPI> getMemoryMap() {
        return null;
    }
}
