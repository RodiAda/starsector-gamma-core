package rodada.statedump;

import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MonthlyReport;
import com.fs.starfarer.api.impl.campaign.shared.SharedData;
import com.fs.starfarer.api.util.Misc;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class MonthForecast {
    private static final String STOCK_DRAWS = "Stockpiles drawn";

    private MonthForecast() {
    }

    static JSONObject forMarket(MarketAPI m) throws Exception {
        JSONObject o = new JSONObject();
        boolean tot = ModSections.enabled("aotd_theory_of_toolbox");
        float net = tot ? TotEconomy.expectedNet(m) : m.getNetIncome();
        float extra = Math.max(0f, counteringBilled(m) - m.getShortageCounteringCost());
        if (extra >= 1f) o.put("counteringBilledAboveEstimate", Math.round(extra));
        o.put("expectedNet", Math.round(net - extra));
        if (tot) o.put("expectedExports", TotEconomy.expectedExports(m));
        return o;
    }

    static JSONObject total() throws Exception {
        SharedData sd = SharedData.getData();
        if (sd == null || sd.getCurrentReport() == null || sd.getPreviousReport() == null) return null;
        JSONObject o = new JSONObject();
        Set<String> ids = new HashSet<String>();
        long colonies = 0;
        for (MarketAPI m : Misc.getPlayerMarkets(true)) {
            ids.add(m.getId());
            colonies += forMarket(m).getLong("expectedNet");
        }
        JSONObject others = new JSONObject();
        long fixed = others(sd.getPreviousReport(), ids, false, others);
        long draws = others(sd.getCurrentReport(), ids, true, new JSONObject());
        o.put("coloniesExpectedNet", colonies);
        o.put("otherLinesFromLastMonth", others);
        if (draws != 0) o.put("fleetStockpileDrawsSoFar", draws);
        o.put("expectedNet", colonies + fixed + draws);
        o.put("note", "estimate for the whole month: colonies by the economy's own expected income, salaries, fleet and commission as last month, plus stockpile draws already made. Most food and organics exports are booked only at month end, so thisMonthSoFar looks far worse than the final result; use this instead");
        return o;
    }

    private static long others(MonthlyReport r, Set<String> marketIds, boolean draws, JSONObject out) throws Exception {
        r.computeTotals();
        long sum = 0;
        for (Map.Entry<String, MonthlyReport.FDNode> e : r.getRoot().getChildren().entrySet()) {
            if (!MonthlyReport.OUTPOSTS.equals(e.getKey())) {
                if (!draws) sum += line(e.getKey(), e.getValue(), out);
                continue;
            }
            for (Map.Entry<String, MonthlyReport.FDNode> c : e.getValue().getChildren().entrySet()) {
                if (marketIds.contains(c.getKey())) continue;
                boolean isDraw = c.getValue().name != null && c.getValue().name.startsWith(STOCK_DRAWS);
                if (isDraw == draws) sum += line(c.getKey(), c.getValue(), out);
            }
        }
        return sum;
    }

    private static long line(String key, MonthlyReport.FDNode n, JSONObject out) throws Exception {
        long v = Math.round(n.totalIncome - n.totalUpkeep);
        if (v != 0) out.put(n.name == null ? key : n.name, v);
        return v;
    }

    private static float counteringBilled(MarketAPI m) {
        SharedData sd = SharedData.getData();
        if (sd == null || sd.getCurrentReport() == null) return 0f;
        sd.getCurrentReport().computeTotals();
        MonthlyReport.FDNode n = sd.getCurrentReport().getRoot().getChildren().get(MonthlyReport.OUTPOSTS);
        n = n == null ? null : n.getChildren().get(m.getId());
        n = n == null ? null : n.getChildren().get(MonthlyReport.STOCKPILING);
        return n == null ? 0f : n.totalUpkeep;
    }
}
