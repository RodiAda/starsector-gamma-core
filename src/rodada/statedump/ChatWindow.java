package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CustomDialogDelegate;
import com.fs.starfarer.api.campaign.CustomUIPanelPlugin;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.ui.CustomPanelAPI;
import com.fs.starfarer.api.ui.Fonts;
import com.fs.starfarer.api.ui.PositionAPI;
import com.fs.starfarer.api.ui.TextFieldAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONObject;

import java.awt.Color;
import java.util.List;

final class ChatWindow {
    static final String QUESTION_FILE = "claude_question.json";
    private static final float WIDTH = Math.min(1180f, Global.getSettings().getScreenWidth() - 200f);
    private static final float HEIGHT = Math.min(760f, Global.getSettings().getScreenHeight() - 220f);
    private static final float INPUT_H = 60f;
    private static final Color CLAUDE = new Color(140, 200, 255);
    private static final int MAX_SHOWN = 24;

    static boolean reopenPending;
    static InteractionDialogAPI openOn;
    static boolean showing;
    static boolean cancelled;
    private static String draft = "";

    private ChatWindow() {
    }

    static void open(final InteractionDialogAPI dialog, final boolean dismissHostOnClose) {
        openOn = dialog;
        showing = true;
        cancelled = false;
        Toast.hide();
        dialog.showCustomDialog(WIDTH, HEIGHT, new CustomDialogDelegate() {
            private CustomPanelAPI panel;
            private CustomPanelAPI historyBox;
            private com.fs.starfarer.api.ui.ScrollPanelAPI scroller;
            private TextFieldAPI field;
            private com.fs.starfarer.api.ui.ButtonAPI pinButton;
            private long shownVersion = -1;
            private boolean shownPending;
            private int shortcutTries;
            private String hidden = "";
            private com.fs.starfarer.api.ui.LabelAPI hintLabel;
            private boolean backOnEmpty;

            private String fullText() {
                return field == null ? hidden : hidden + field.getText();
            }

            private void scrollField() {
                if (field == null) return;
                com.fs.starfarer.api.ui.LabelAPI l = field.getTextLabelAPI();
                float max = WIDTH - 230f;
                String t = field.getText();
                if (backOnEmpty) {
                    backOnEmpty = false;
                    if (t.isEmpty() && !hidden.isEmpty()) {
                        int cut = Math.max(0, hidden.length() - 60);
                        t = hidden.substring(cut);
                        hidden = hidden.substring(0, cut);
                        field.setText(t);
                        updateHint();
                    }
                }
                if (l == null || l.computeTextWidth(t) <= max) return;
                int keep = t.length();
                while (keep > 1 && l.computeTextWidth(t.substring(t.length() - keep)) > max * 0.6f) keep--;
                hidden += t.substring(0, t.length() - keep);
                field.setText(t.substring(t.length() - keep));
                updateHint();
            }

            private void updateHint() {
                if (hintLabel == null) return;
                if (hidden.isEmpty()) {
                    hintLabel.setText("Ask the " + Cfg.advisorName() + " (Enter: send, Esc: close). /goal <text>: campaign goal. Start with ! to allow hidden data:");
                    return;
                }
                String h = hidden;
                while (h.length() > 1 && hintLabel.computeTextWidth("... " + h) > WIDTH - 20f) h = h.substring(1);
                hintLabel.setText((h.length() < hidden.length() ? "... " : "") + h);
            }

            private void buildHistory() {
                if (historyBox != null) panel.removeComponent(historyBox);
                historyBox = panel.createCustomPanel(WIDTH, HEIGHT - INPUT_H, null);
                TooltipMakerAPI history = historyBox.createUIElement(WIDTH, HEIGHT - INPUT_H, true);
                try {
                    TooltipMakerAPI intro = history.beginImageWithText(Cfg.advisorIconPath(), 40f);
                    intro.addPara(Cfg.advisorName(), Misc.getBrightPlayerColor(), 0f);
                    intro.addPara("Linked to your fleet and colony data. " + Cfg.markName() + ": advice for this moment.", Misc.getGrayColor(), 2f);
                    history.addImageWithText(0f);
                } catch (Throwable t) { Diag.swallow(t);
                }
                List<ChatLog.Message> all = ChatLog.messages();
                if (all.isEmpty()) history.addPara("No messages yet. " + Cfg.markName() + " asks for advice, or type a question below.", Misc.getGrayColor(), 4f);
                Color dark = Misc.getDarkPlayerColor();
                Color base = Misc.getBasePlayerColor();
                for (int i = Math.max(0, all.size() - MAX_SHOWN); i < all.size(); i++) {
                    ChatLog.Message m = all.get(i);
                    if ("you".equals(m.role)) {
                        history.setBulletedListMode(null);
                        com.fs.starfarer.api.ui.LabelAPI q = history.addPara("You  " + m.date, Misc.getGrayColor(), 16f);
                        q.setHighlight("You");
                        q.setHighlightColor(Misc.getHighlightColor());
                        history.addPara(Panel.clean(String.join(" ", m.lines)), Misc.getHighlightColor(), 3f);
                    } else {
                        String head = Cfg.advisorName() + "   " + m.date + ("advice".equals(m.kind) ? "   advice (" + Cfg.markName() + ")" : "   answer");
                        history.addSectionHeading(head, base, dark, com.fs.starfarer.api.ui.Alignment.LMID, 16f);
                        history.setBulletedListMode("    \u2022 ");
                        history.setBulletColor(Misc.getHighlightColor());
                        boolean first = true;
                        for (String l : m.lines) {
                            String t = Panel.clean(l);
                            com.fs.starfarer.api.ui.LabelAPI lab = history.addPara(t, Misc.getTextColor(), first ? 8f : 6f);
                            String[] nums = Panel.numbers(t);
                            if (nums.length > 0) {
                                lab.setHighlightColor(Misc.getHighlightColor());
                                lab.setHighlight(nums);
                            }
                            first = false;
                        }
                        history.setBulletedListMode(null);
                    }
                }
                if (ChatLog.pending()) history.addPara(Cfg.advisorName() + " is processing...", Misc.getGrayColor(), 10f);
                historyBox.addUIElement(history).inTL(0f, 0f);
                panel.addComponent(historyBox).inTL(0f, 0f);
                com.fs.starfarer.api.ui.ScrollPanelAPI sc = history.getExternalScroller();
                scroller = sc;
                if (sc != null) sc.setYOffset(Math.max(0f, history.getHeightSoFar() - (HEIGHT - INPUT_H) + 10f));
                shownVersion = ChatLog.version();
                shownPending = ChatLog.pending();
            }

            @Override
            public void createCustomDialog(CustomPanelAPI p, CustomDialogCallback callback) {
                panel = p;
                buildHistory();
                TooltipMakerAPI input = panel.createUIElement(WIDTH, INPUT_H, false);
                hintLabel = input.addPara("Ask the " + Cfg.advisorName() + " (Enter: send, Esc: close). /goal <text>: campaign goal. Start with ! to allow hidden data:", Misc.getGrayColor(), 0f);
                field = input.addTextField(WIDTH - 300f, 28f, Fonts.DEFAULT_SMALL, 4f);
                field.setMaxChars(2000);
                field.setLimitByStringWidth(false);
                hidden = "";
                if (!draft.isEmpty()) field.setText(draft);
                field.grabFocus(false);
                panel.addUIElement(input).inTL(0f, HEIGHT - INPUT_H);
                TooltipMakerAPI side = panel.createUIElement(290f, INPUT_H, false);
                com.fs.starfarer.api.ui.ButtonAPI ask = side.addButton("Ask", "ask", 100f, 28f, 0f);
                pinButton = side.addButton(pinLabel(), "pin", 175f, 28f, 0f);
                pinButton.getPosition().rightOfTop(ask, 10f);
                panel.addUIElement(side).inTL(WIDTH - 290f, HEIGHT - INPUT_H + 22f);
            }

            @Override
            public boolean hasCancelButton() {
                return true;
            }

            @Override
            public String getConfirmText() {
                return "Ask";
            }

            @Override
            public String getCancelText() {
                return "Close";
            }

            private void sendFromField() {
                String q = fullText().trim();
                if (q.isEmpty()) return;
                draft = "";
                hidden = "";
                field.setText("");
                updateHint();
                send(q);
            }

            @Override
            public void customDialogConfirm() {
                showing = false;
                String q = fullText().trim();
                draft = "";
                hidden = "";
                if (!q.isEmpty()) send(q);
                reopenPending = true;
            }

            @Override
            public void customDialogCancel() {
                showing = false;
                cancelled = true;
                draft = fullText();
                openOn = null;
                if (dismissHostOnClose) dialog.dismiss();
            }

            @Override
            public CustomUIPanelPlugin getCustomPanelPlugin() {
                return new CustomUIPanelPlugin() {
                    @Override
                    public void positionChanged(PositionAPI position) {
                    }

                    @Override
                    public void renderBelow(float alphaMult) {
                    }

                    @Override
                    public void render(float alphaMult) {
                    }

                    @Override
                    public void advance(float amount) {
                        if (shortcutTries < 120 && panel != null) {
                            shortcutTries++;
                            Object root = panel;
                            for (int i = 0; i < 8; i++) {
                                Object up = Refl.call(root, "getParent");
                                if (up == null) break;
                                root = up;
                            }
                            fixAskShortcut(root, 0);
                            Object up2 = panel;
                            for (int i = 0; i < 8 && up2 != null; i++) {
                                Object b = Refl.field(up2, "\u00f6\u00f4\u00d6000");
                                if (b instanceof com.fs.starfarer.api.ui.ButtonAPI) {
                                    com.fs.starfarer.api.ui.ButtonAPI ab = (com.fs.starfarer.api.ui.ButtonAPI) b;
                                    ab.setShortcut(0, false);
                                    ab.setOpacity(0f);
                                    ab.setEnabled(false);
                                    shortcutTries = 1000;
                                    break;
                                }
                                up2 = Refl.call(up2, "getParent");
                            }
                        }
                        scrollField();
                        ChatLog.poll();
                        if (panel != null && (ChatLog.version() != shownVersion || ChatLog.pending() != shownPending)) buildHistory();
                    }

                    @Override
                    public void processInput(List<InputEventAPI> events) {
                        for (InputEventAPI e : events) {
                            if (e.isMouseScrollEvent() && scroller != null) {
                                int v = e.getEventValue();
                                if (v != 0) {
                                    scroller.setYOffset(scroller.getYOffset() - Math.signum(v) * 70f);
                                    scroller.clampOffset();
                                }
                                continue;
                            }
                            if (e.isConsumed() || !e.isKeyDownEvent()) continue;
                            int k = e.getEventValue();
                            if (k == org.lwjgl.input.Keyboard.KEY_BACK && field != null && field.getText().isEmpty() && !hidden.isEmpty()) backOnEmpty = true;
                            if (k == org.lwjgl.input.Keyboard.KEY_RETURN || k == org.lwjgl.input.Keyboard.KEY_NUMPADENTER) {
                                e.consume();
                                sendFromField();
                            }
                        }
                    }

                    @Override
                    public void buttonPressed(Object buttonId) {
                        if ("ask".equals(buttonId)) {
                            sendFromField();
                            return;
                        }
                        if (!"pin".equals(buttonId)) return;
                        Toast.togglePin();
                        if (pinButton != null) pinButton.setText(pinLabel());
                    }
                };
            }
        });
    }

    static void reopenIfPending() {
        if (!reopenPending) return;
        reopenPending = false;
        try {
            InteractionDialogAPI d = Global.getSector().getCampaignUI().getCurrentInteractionDialog();
            boolean host = d != null && d.getPlugin() instanceof ChatHostDialog;
            if (d != null) open(d, host);
            else openOn = null;
        } catch (Throwable t) { Diag.swallow(t);
            openOn = null;
        }
    }

    private static void fixAskShortcut(Object node, int depth) {
        if (node == null || depth > 14) return;
        if (node instanceof com.fs.starfarer.api.ui.ButtonAPI) {
            com.fs.starfarer.api.ui.ButtonAPI b = (com.fs.starfarer.api.ui.ButtonAPI) node;
            String t = b.getText();
            if (t != null && t.trim().startsWith("Ask") && !"ask".equals(b.getCustomData())) {
                b.setShortcut(0, false);
                b.setOpacity(0f);
                b.setEnabled(false);
            }
            return;
        }
        if (node instanceof com.fs.starfarer.api.ui.UIPanelAPI) {
            for (com.fs.starfarer.api.ui.UIComponentAPI c : ((com.fs.starfarer.api.ui.UIPanelAPI) node).getChildrenCopy2()) fixAskShortcut(c, depth + 1);
        }
    }

    private static String pinLabel() {
        return Toast.isPinned() ? "Unpin answer (" + Cfg.pinName() + ")" : "Pin last answer (" + Cfg.pinName() + ")";
    }

    static void send(String question) {
        try {
            StateDumper.dumpSafely("question", StateDumper.MARK_FILE_NAME);
            JSONObject o = new JSONObject();
            o.put("id", System.currentTimeMillis());
            o.put("question", question);
            Store.write(QUESTION_FILE, o.toString(), true);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }
}
