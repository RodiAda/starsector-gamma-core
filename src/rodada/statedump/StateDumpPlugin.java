package rodada.statedump;

import com.fs.starfarer.api.BaseModPlugin;
import com.fs.starfarer.api.Global;

public class StateDumpPlugin extends BaseModPlugin {
    @Override
    public void onApplicationLoad() {
        Advisor.writeLoadedMods();
    }

    @Override
    public void onGameLoad(boolean newGame) {
        Advisor.ensureRunning();
        PhantomListeners.purge();
        EventLog events = new EventLog();
        Global.getSector().addTransientListener(events);
        Global.getSector().getListenerManager().addListener(new LootTracker(events), true);
        Global.getSector().getListenerManager().addListener(new Toast(), true);
        Global.getSector().getListenerManager().addListener(new CoreHook(), true);
        Global.getSector().getListenerManager().addListener(new Hooks(), true);
        Global.getSector().getListenerManager().addListener(new ShiftDigitFix(), true);
        Global.getSector().addTransientScript(new StateDumpScript(events, new MarketCatalog()));
        StateDumper.dumpSafely("load");
        RefDumper.dumpHullmods();
        RefDumper.dumpSkills();
    }

    @Override
    public void beforeGameSave() {
        StateDumper.dumpSafely("save");
        StateDumpScript.flushOnSave();
        PhantomListeners.purge();
    }
}
