package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.listeners.CampaignUIRenderingListener;
import com.fs.starfarer.api.combat.ViewportAPI;
import org.lwjgl.input.Keyboard;

import java.util.List;

final class Toast implements CampaignUIRenderingListener {
    private static final float WIDTH = 640f;
    private static final float PIN_WIDTH = 520f;
    private static final float FADE = 2f;
    private static final Panel toastPanel = new Panel(WIDTH);
    private static final Panel pinPanel = new Panel(PIN_WIDTH);
    private static final Panel thinkPanel = new Panel(210f);
    private static String toastTitle = "";
    private static List<String> toastLines = new java.util.ArrayList<String>();
    private static long until;
    private static boolean pinned;
    private static boolean pinLeft;
    private static boolean pinKeyWasDown;

    private static String toastStatus;
    private static String toastFooter;
    private static boolean toastThinking;

    static void thinking() {
        show(Cfg.advisorName(), null, new java.util.ArrayList<String>(), Cfg.askName() + " chat", 90f);
        toastThinking = true;
    }

    static void answer(ChatLog.Message m) {
        float secs = Math.min(45f, 10f + 2.5f * m.lines.size());
        show(Cfg.advisorName() + "  " + m.date, "advice".equals(m.kind) ? "advice" : "answer", m.lines,
                Cfg.askName() + " chat   " + Cfg.pinName() + " pin", secs);
    }

    static void show(String title, List<String> lines, float seconds) {
        show(title, null, lines, null, seconds);
    }

    static void show(String title, String status, List<String> lines, String footer, float seconds) {
        toastThinking = false;
        toastStatus = status;
        toastFooter = footer;
        toastTitle = title;
        toastLines = new java.util.ArrayList<String>(lines);
        if (pinned) {
            until = 0;
            return;
        }
        until = System.currentTimeMillis() + Math.round(seconds * 1000f);
    }

    static void hide() {
        until = 0;
    }

    static void togglePin() {
        pinned = !pinned;
    }

    static boolean answerVisible() {
        return !toastThinking && System.currentTimeMillis() < until;
    }

    static boolean isPinned() {
        return pinned;
    }

    static void pollPinKey() {
        boolean down = Keyboard.isKeyDown(Cfg.keyPin());
        if (down && !pinKeyWasDown) {
            boolean shift = Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);
            if (shift && pinned) pinLeft = !pinLeft;
            else togglePin();
        }
        pinKeyWasDown = down;
    }

    private static ChatLog.Message lastAnswer() {
        List<ChatLog.Message> all = ChatLog.messages();
        for (int i = all.size() - 1; i >= 0; i--) {
            ChatLog.Message m = all.get(i);
            if (!"you".equals(m.role)) return m;
        }
        return null;
    }

    @Override
    public void renderInUICoordsBelowUI(ViewportAPI viewport) {
        MapMarkers.render(viewport);
    }

    @Override
    public void renderInUICoordsAboveUIBelowTooltips(ViewportAPI viewport) {
    }

    @Override
    public void renderInUICoordsAboveUIAndTooltips(ViewportAPI viewport) {
        CoreHook.lastListenerRender = System.currentTimeMillis();
        try {
            CoreHook.ensure();
            StateDumpScript.pollMarkKey();
            StateDumpScript.pollChat();
            pollPinKey();
            Highlighter.advance();
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
        draw();
    }

    static void draw() {
        MapMarkers.renderMap();
        Highlighter.render();
        Alerts.draw();
        if (ChatWindow.openOn != null) return;
        try {
            float sw = Global.getSettings().getScreenWidth();
            float sh = Global.getSettings().getScreenHeight();
            long now = System.currentTimeMillis();
            if (pinned) until = 0;
            if (now < until) {
                float alpha = Math.min(1f, (until - now) / (FADE * 1000f));
                String st = toastStatus;
                if (toastThinking) {
                    if (!ChatLog.pending() && now - (until - 90000L) > 3000L) until = 0;
                    st = "thinking" + "...".substring(0, (int) ((now / 400L) % 4L));
                }
                if (until > 0 && toastThinking) {
                    thinkPanel.set(Cfg.advisorName(), st, toastLines, null, 0f);
                    thinkPanel.draw((sw - 210f) / 2f, sh - 70f, alpha);
                } else if (until > 0) {
                    toastPanel.set(toastTitle, st, toastLines, toastFooter, sh - 200f);
                    toastPanel.draw((sw - WIDTH) / 2f, sh - 70f, alpha);
                }
            }
            if (pinned) {
                ChatLog.Message m = lastAnswer();
                if (m != null) {
                    boolean thinking = ChatLog.pending();
                    String k = Cfg.pinName();
                    pinPanel.set(Cfg.advisorName() + "  " + m.date, thinking ? "thinking..." : "pinned", m.lines,
                            k + " unpin   Shift+" + k + " move", sh - 160f);
                    float x = pinLeft ? 12f : sw - PIN_WIDTH - 12f;
                    pinPanel.draw(x, sh - 110f, 1f);
                }
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
            until = 0;
            pinned = false;
        }
    }
}
