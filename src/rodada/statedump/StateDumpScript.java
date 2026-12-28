package rodada.statedump;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import org.apache.log4j.Logger;
import org.lwjgl.input.Keyboard;

public class StateDumpScript implements EveryFrameScript {
    private static final Logger LOG = Global.getLogger(StateDumpScript.class);
    private static final float STATE_INTERVAL = 3f;
    private static final float WORLD_INTERVAL = 60f;
    private static final int MARK_KEY = Keyboard.KEY_F9;
    private static final int ASK_KEY = Keyboard.KEY_F10;
    private static final String PING_FILE = "claude_ping.json";

    private final EventLog events;
    private final MarketCatalog catalog;
    private float sinceState = STATE_INTERVAL;
    private float sinceAdvice = 0f;
    private float sinceWorld = WORLD_INTERVAL - 5f;
    private static boolean markKeyWasDown = false;
    private static StateDumpScript instance;
    private static boolean askKeyWasDown = false;
    private boolean worldErrorLogged = false;
    private long lastPing = -1L;

    public StateDumpScript(EventLog events, MarketCatalog catalog) {
        this.events = events;
        this.catalog = catalog;
        instance = this;
    }

    private static long lastChatPoll;

    static void pollChat() {
        long now = System.currentTimeMillis();
        if (now - lastChatPoll < 400) return;
        lastChatPoll = now;
        for (ChatLog.Message m : ChatLog.poll()) {
            if (m.mcp && !Cfg.b("sd_mcp_control", true)) {
                m.lines.clear();
                m.highlight.clear();
                m.lines.add("Refused: control from MCP is off in the Gamma Core settings");
                ChatLog.reply(m, true);
                continue;
            }
            if (!m.fits.isEmpty()) m.lines.addAll(FitInstaller.install(m));
            if (m.toggle != null) m.lines.addAll(Cfg.toggle(m.toggle));
            if (m.route != null) m.lines.addAll(Route.handle(m.route));
            if (m.mcp) ChatLog.reply(m, false);
            if (ChatWindow.openOn != null) continue;
            if (Toast.isPinned()) {
                Toast.hide();
                continue;
            }
            Toast.answer(m);
        }
    }

    static void flushOnSave() {
        if (instance == null) return;
        try {
            instance.catalog.flush();
            instance.events.flush(true);
        } catch (Throwable t) {
            Diag.swallow(t);
        }
    }

    static void pollAskKey() {
        boolean askDown = Keyboard.isKeyDown(Cfg.keyAsk());
        if (askDown && !askKeyWasDown) openChat();
        askKeyWasDown = askDown;
    }

    static void openChat() {
        try {
            if (ChatWindow.openOn != null) return;
            SectorAPI sector = Global.getSector();
            com.fs.starfarer.api.campaign.CampaignUIAPI ui = sector.getCampaignUI();
            com.fs.starfarer.api.campaign.InteractionDialogAPI d = ui.getCurrentInteractionDialog();
            if (d != null) ChatWindow.open(d, false);
            else if (ui.getCurrentCoreTab() != null) {
                ui.showInteractionDialogFromCargo(new ChatHostDialog(), sector.getPlayerFleet(), new com.fs.starfarer.api.campaign.CampaignUIAPI.DismissDialogDelegate() {
                    public void dialogDismissed() {
                        ChatWindow.openOn = null;
                    }
                });
            } else ui.showInteractionDialog(new ChatHostDialog(), sector.getPlayerFleet());
        } catch (Throwable t) {
            LOG.warn("Ask dialog failed", t);
        }
    }

    static void pollMarkKey() {
        boolean markDown = Keyboard.isKeyDown(Cfg.keyMark());
        if (markDown && !markKeyWasDown && instance != null) instance.mark(Global.getSector());
        markKeyWasDown = markDown;
    }

    private void mark(SectorAPI sector) {
        StateDumper.dumpSafely("mark", StateDumper.MARK_FILE_NAME);
        org.json.JSONObject ctx = null;
        try {
            ctx = new org.json.JSONObject();
            ctx.put("where", sector.getPlayerFleet().getContainingLocation().getName());
            ctx.put("screen", StateDumper.screen(sector));
            org.json.JSONObject dlg = DialogSection.dialog(sector);
            if (dlg != null) ctx.put("dialog", dlg);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        events.add("player pressed " + Cfg.markName() + ": question for Claude (see claude_mark.json)", ctx);
        try {
            events.flush();
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        Toast.thinking();
    }

    @Override
    public boolean isDone() {
        return false;
    }

    @Override
    public boolean runWhilePaused() {
        return true;
    }

    private void checkPing(SectorAPI sector) {
        try {
            if (!Global.getSettings().fileExistsInCommon(PING_FILE)) return;
            org.json.JSONObject p = new org.json.JSONObject(Global.getSettings().readTextFileFromCommon(PING_FILE));
            long t = p.optLong("millis", 0L);
            if (lastPing < 0) {
                lastPing = t;
                return;
            }
            if (t > lastPing) {
                lastPing = t;
                String what = p.optString("what", "state");
                sector.getCampaignUI().addMessage(Cfg.advisorName() + " accessed: " + what);
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }

    @Override
    public void advance(float amount) {
        SectorAPI sector = Global.getSector();
        float dt = Math.max(amount, 1f / 60f);
        sinceState += dt;
        sinceWorld += dt;

        CoreHook.ensure();
        pollMarkKey();
        Toast.pollPinKey();
        Highlighter.advance();
        SalvageSection.tick();
        Alerts.check(sector);
        Route.check(sector);
        Checks.check(sector);
        Hooks.check(sector);

        pollAskKey();
        ChatWindow.reopenIfPending();

        sinceAdvice += dt;
        if (sinceAdvice >= 0.5f) {
            sinceAdvice = 0f;
            pollChat();
        }

        if (sinceState >= STATE_INTERVAL) {
            sinceState = 0f;
            StateDumper.dumpSafely("interval");
            try {
                events.poll(sector);
                events.flush();
                catalog.poll(sector);
                checkPing(sector);
                OmniDumper.dumpBattle(sector);
            } catch (Throwable t) {
                LOG.warn("Event log failed", t);
            }
        }
        if (sinceWorld >= WORLD_INTERVAL) {
            sinceWorld = 0f;
            if (Store.due("world-block", WORLD_INTERVAL)) try {
                Store.touch("world-block");
                WorldDumper.dump(sector);
                if (!catalog.docked()) catalog.flush();
                OmniDumper.dumpMarkets(sector);
                Diag.write();
                worldErrorLogged = false;
            } catch (Throwable t) {
                if (!worldErrorLogged) LOG.error("World dump failed", t);
                worldErrorLogged = true;
            }
        }
    }
}
