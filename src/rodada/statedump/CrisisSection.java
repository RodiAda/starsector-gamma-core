package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.impl.campaign.intel.events.BaseEventIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.EventFactor;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import org.json.JSONArray;
import org.json.JSONObject;

final class CrisisSection {
    private CrisisSection() {
    }

    static JSONArray events() throws Exception {
        JSONArray a = new JSONArray();
        for (IntelInfoPlugin i : Global.getSector().getIntelManager().getIntel()) {
            if (!(i instanceof BaseEventIntel) || i.isEnded()) continue;
            final BaseEventIntel e = (BaseEventIntel) i;
            try {
                JSONObject o = new JSONObject();
                o.put("name", e.getSmallDescriptionTitle());
                o.put("type", e.getClass().getSimpleName());
                o.put("progress", e.getProgress() + "/" + e.getMaxProgress());
                o.put("monthlyProgress", e.getMonthlyProgress());
                if (e.getMonthlyProgress() > 0 && e.getMaxProgress() > e.getProgress()) o.put("monthsToMaxApprox", Json.round1((e.getMaxProgress() - e.getProgress()) / (float) e.getMonthlyProgress()));
                JSONArray factors = new JSONArray();
                for (EventFactor f : e.getFactors()) {
                    try {
                        if (!f.shouldShow(e)) continue;
                        JSONObject fo = new JSONObject();
                        fo.put("factor", f.getDesc(e));
                        String ps = f.getProgressStr(e);
                        fo.put("progress", ps == null || ps.isEmpty() ? String.valueOf(f.getProgress(e)) : ps);
                        if (f.isOneTime()) fo.put("oneTime", true);
                        final EventFactor ff = f;
                        final TooltipMakerAPI.TooltipCreator tc = f.getMainRowTooltip(e);
                        if (tc != null) {
                            String t = UiText.render(new UiText.Painter() {
                                public void paint(TooltipMakerAPI tt) {
                                    tc.createTooltip(tt, false, null);
                                }
                            });
                            if (t != null) fo.put("explanation", t);
                        }
                        if (f instanceof com.fs.starfarer.api.impl.campaign.intel.events.BaseHostileActivityFactor) {
                            JSONArray causes = new JSONArray();
                            for (com.fs.starfarer.api.impl.campaign.intel.events.HostileActivityCause2 c : ((com.fs.starfarer.api.impl.campaign.intel.events.BaseHostileActivityFactor) f).getCauses()) {
                                try {
                                    if (!c.shouldShow()) continue;
                                    JSONObject co = new JSONObject();
                                    co.put("cause", c.getDesc());
                                    co.put("progress", c.getProgressStr());
                                    final TooltipMakerAPI.TooltipCreator ct = c.getTooltip();
                                    if (ct != null) {
                                        String t = UiText.render(new UiText.Painter() {
                                            public void paint(TooltipMakerAPI tt) {
                                                ct.createTooltip(tt, false, null);
                                            }
                                        });
                                        if (t != null) co.put("explanation", t);
                                    }
                                    causes.put(co);
                                } catch (Throwable ignored) { Diag.swallow(ignored);
                                }
                            }
                            if (causes.length() > 0) fo.put("causes", causes);
                        }
                        factors.put(fo);
                    } catch (Throwable ignored) { Diag.swallow(ignored);
                    }
                }
                o.put("factors", factors);
                JSONArray stages = new JSONArray();
                for (BaseEventIntel.EventStageData s : e.getStages()) {
                    final Object id = s.id;
                    JSONObject so = new JSONObject();
                    so.put("stage", String.valueOf(id));
                    so.put("atProgress", s.progress);
                    so.put("reached", e.isStageActive(id) || s.wasEverReached);
                    if (s.isRepeatable) so.put("repeatable", true);
                    String t = UiText.render(new UiText.Painter() {
                        public void paint(TooltipMakerAPI tt) {
                            e.addStageDescriptionText(tt, 600f, id);
                        }
                    });
                    if (t != null) so.put("text", t);
                    try {
                        final TooltipMakerAPI.TooltipCreator st = e.getStageTooltipImpl(id);
                        if (st != null) {
                            String tt2 = UiText.render(new UiText.Painter() {
                                public void paint(TooltipMakerAPI tt) {
                                    st.createTooltip(tt, false, null);
                                }
                            });
                            if (tt2 != null) so.put("tooltip", tt2);
                        }
                    } catch (Throwable ignored) { Diag.swallow(ignored);
                    }
                    stages.put(so);
                }
                o.put("stages", stages);
                String full = UiText.intel(e, true, 1);
                if (full != null) o.put("screenText", full);
                a.put(o);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }
        return a;
    }
}
