package rodada.statedump;

import assortment_of_things.artifacts.ArtifactSpec;
import assortment_of_things.artifacts.ArtifactUtils;
import assortment_of_things.artifacts.BaseArtifactPlugin;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import org.json.JSONArray;
import org.json.JSONObject;

final class RatSection {
    private RatSection() {
    }

    static JSONObject artifacts() throws Exception {
        ArtifactUtils u = ArtifactUtils.INSTANCE;
        JSONObject o = new JSONObject();
        ArtifactSpec act = u.getActiveArtifact();
        o.put("active", act == null ? "none" : act.getName());
        JSONArray owned = new JSONArray();
        for (ArtifactSpec s : u.getArtifactsInFleet()) owned.put(describe(u, s));
        o.put("inFleet", owned);
        o.put("note", "One artifact can be active at a time; it is set on the fleet screen.");
        return o;
    }

    private static JSONObject describe(ArtifactUtils u, ArtifactSpec s) throws Exception {
        JSONObject o = new JSONObject();
        o.put("name", s.getName());
        o.put("design", s.getDesignType());
        final BaseArtifactPlugin p = u.getPlugin(s);
        if (p != null) {
            String t = UiText.render(new UiText.Painter() {
                public void paint(TooltipMakerAPI tt) {
                    p.addDescription(tt);
                }
            });
            if (t != null) o.put("effect", t);
        }
        return o;
    }
}
