package rodada.statedump;

import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

final class MarketGuard {
    private final MarketAPI market;
    private final List<Industry> industries;
    private final Map<Industry, MarketAPI> owners = new IdentityHashMap<Industry, MarketAPI>();

    MarketGuard(MarketAPI market) {
        this.market = market;
        industries = new ArrayList<Industry>(market.getIndustries());
        for (Industry i : industries) owners.put(i, i.getMarket());
    }

    void restore() {
        boolean dirty = false;
        List<Industry> live = market.getIndustries();
        for (Industry i : new ArrayList<Industry>(live)) {
            if (owners.containsKey(i)) continue;
            dirty = true;
            try {
                i.unapply();
            } catch (Throwable t) {
                Diag.swallow(t);
            }
            PhantomListeners.detach(i, market);
        }
        if (live.size() != industries.size() || !live.equals(industries)) {
            dirty = true;
            live.clear();
            live.addAll(industries);
        }
        for (Industry i : industries) {
            MarketAPI owner = owners.get(i);
            if (i.getMarket() == owner) continue;
            dirty = true;
            i.init(i.getId(), owner);
        }
        if (!dirty) return;
        com.fs.starfarer.api.Global.getLogger(MarketGuard.class).warn("preview left traces in " + market.getName() + ", restored");
        market.setRetainSuppressedConditionsSetWhenEmpty(null);
        market.reapplyConditions();
        market.reapplyIndustries();
    }
}
