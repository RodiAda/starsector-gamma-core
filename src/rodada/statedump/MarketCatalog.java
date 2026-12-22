package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import org.apache.log4j.Logger;
import org.json.JSONObject;

final class MarketCatalog {
    static final String FILE_NAME = "claude_catalog.json";
    private static final int SHARD_LIMIT = 900_000;
    private static final int SHARD_TARGET = 400_000;
    private int shardCount;

    static String shardName(int i) {
        return "claude_catalog_part" + i + ".json";
    }
    private static final Logger LOG = Global.getLogger(MarketCatalog.class);

    private final String playerName;
    private JSONObject markets = new JSONObject();
    private boolean dirty = false;
    private String lastDocked;

    MarketCatalog() {
        playerName = Global.getSector().getPlayerPerson().getNameString();
        try {
            if (Global.getSettings().fileExistsInCommon(FILE_NAME)) {
                JSONObject old = new JSONObject(Global.getSettings().readTextFileFromCommon(FILE_NAME));
                if (playerName.equals(old.optString("player"))) {
                    markets = old.getJSONObject("markets");
                    int shards = old.optInt("shards", 0);
                    for (int i = 1; i <= shards; i++) {
                        String sn = shardName(i);
                        if (!Global.getSettings().fileExistsInCommon(sn)) continue;
                        JSONObject part = new JSONObject(Global.getSettings().readTextFileFromCommon(sn)).getJSONObject("markets");
                        java.util.Iterator<?> it = part.keys();
                        while (it.hasNext()) {
                            String k = (String) it.next();
                            markets.put(k, part.get(k));
                        }
                    }
                }
            }
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }

    void poll(SectorAPI sector) {
        InteractionDialogAPI dialog = sector.getCampaignUI().getCurrentInteractionDialog();
        MarketAPI m = null;
        if (dialog != null && dialog.getInteractionTarget() != null) {
            m = dialog.getInteractionTarget().getMarket();
            if (m != null && m.isPlanetConditionMarketOnly()) m = null;
        }
        String docked = m == null ? null : m.getId();
        try {
            if (m != null) {
                JSONObject snap = MarketSection.full(m, sector);
                org.json.JSONArray subs = snap.optJSONArray("submarkets");
                if (subs != null) {
                    org.json.JSONArray kept = new org.json.JSONArray();
                    for (int i = 0; i < subs.length(); i++) {
                        String sid = subs.getJSONObject(i).optString("id");
                        if (!"storage".equals(sid) && !"local_resources".equals(sid)) kept.put(subs.get(i));
                    }
                    snap.put("submarkets", kept);
                    snap.put("playerStorage", "the player's storage and colony stockpiles here are in world.storage (live), not in this snapshot");
                }
                snap.put("seenDate", sector.getClock().getDateString());
                snap.put("seenTimestamp", sector.getClock().getTimestamp());
                markets.put(m.getId(), snap);
                dirty = true;
            }
            if (lastDocked != null && !lastDocked.equals(docked)) flush();
        } catch (Throwable t) {
            LOG.warn("Market catalog update failed", t);
        }
        lastDocked = docked;
    }

    boolean docked() {
        return lastDocked != null;
    }

    void flush() {
        if (!dirty) return;
        try {
            int total = 0;
            java.util.List<String> ids = new java.util.ArrayList<String>();
            java.util.Iterator<?> it = markets.keys();
            while (it.hasNext()) {
                String k = (String) it.next();
                ids.add(k);
                total += markets.get(k).toString().length() + k.length() + 8;
            }
            java.util.Collections.sort(ids);
            int n = Math.max(shardCount, Math.max(1, (total + SHARD_TARGET - 1) / SHARD_TARGET));
            JSONObject[] shards;
            while (true) {
                shards = new JSONObject[n];
                int[] size = new int[n];
                for (int i = 0; i < n; i++) shards[i] = new JSONObject();
                boolean over = false;
                for (String k : ids) {
                    int b = (k.hashCode() & 0x7fffffff) % n;
                    shards[b].put(k, markets.get(k));
                    size[b] += markets.get(k).toString().length() + k.length() + 8;
                    if (size[b] > SHARD_LIMIT) over = true;
                }
                if (!over || n >= 64) break;
                n++;
            }
            shardCount = n;
            boolean ok = true;
            for (int i = 0; i < n; i++) {
                JSONObject part = new JSONObject();
                part.put("markets", shards[i]);
                ok &= Store.write(shardName(i + 1), part.toString(), false);
            }
            if (!ok) return;
            JSONObject root = new JSONObject();
            root.put("player", playerName);
            root.put("gameDate", Global.getSector().getClock().getDateString());
            root.put("dumpedAtMillis", System.currentTimeMillis());
            root.put("note", "Snapshots taken while docked; prices and stock are as of seenDate, not live.");
            root.put("markets", new JSONObject());
            root.put("shards", n);
            root.put("shardNote", "all markets are in claude_catalog_part1.json .. _partN; merge their markets objects");
            if (Store.write(FILE_NAME, root.toString(), false)) dirty = false;
        } catch (Throwable t) {
            LOG.warn("Market catalog write failed", t);
        }
    }
}
