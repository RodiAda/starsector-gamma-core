package rodada.statedump;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.CoreUITabId;
import com.fs.starfarer.api.campaign.CustomUIPanelPlugin;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.listeners.CoreUITabListener;
import com.fs.starfarer.api.characters.MutableCharacterStatsAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.combat.WeaponAPI.WeaponSize;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.loading.FighterWingSpecAPI;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import com.fs.starfarer.api.ui.CustomPanelAPI;
import com.fs.starfarer.api.ui.PositionAPI;
import com.fs.starfarer.api.ui.UIPanelAPI;
import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.util.List;

final class CoreHook implements CoreUITabListener {
    private static WeakReference<Object> hostedIn = new WeakReference<Object>(null);
    static long lastListenerRender;

    @Override
    public void reportAboutToOpenCoreTab(CoreUITabId tab, Object param) {
        ensure();
    }

    @Override
    public void reportOpenedCoreTab(CoreUITabId tab, Object param) {
        ensure();
    }

    static UIPanelAPI coreUI() {
        try {
            CampaignUIAPI ui = Global.getSector().getCampaignUI();
            InteractionDialogAPI d = ui.getCurrentInteractionDialog();
            Object core = d == null ? ui.getCore2() : Refl.call(d, "getCoreUI");
            if (core == null) core = d == null ? Refl.field(ui, "core") : null;
            return core instanceof UIPanelAPI ? (UIPanelAPI) core : null;
        } catch (Throwable t) { Diag.swallow(t);
            return null;
        }
    }

    static void ensure() {
        try {
            if (Global.getSector().getCampaignUI().getCurrentCoreTab() == null) return;
            UIPanelAPI core = coreUI();
            if (core == null || hostedIn.get() == core) return;
            CustomPanelAPI p = Global.getSettings().createCustom(1f, 1f, new Plugin());
            core.addComponent(p).inTL(0f, 0f);
            hostedIn = new WeakReference<Object>(core);
        } catch (Throwable ignored) { Diag.swallow(ignored);
        }
    }

    private static boolean refitErrorLogged;

    static JSONObject refit() {
        JSONObject o = new JSONObject();
        JSONArray errors = new JSONArray();
        try {
            UIPanelAPI core = coreUI();
            Object tab = Refl.call(core, "getCurrentTab");
            Object refit = Refl.call(tab, "getRefitPanel");
            Object display = Refl.call(refit, "getShipDisplay");
            Object shipObj = Refl.call(display, "getShip");
            Object member = Refl.call(refit, "getMember");
            Object variant = Refl.call(display, "getCurrentVariant");
            com.fs.starfarer.api.combat.ShipAPI ship = shipObj instanceof com.fs.starfarer.api.combat.ShipAPI ? (com.fs.starfarer.api.combat.ShipAPI) shipObj : null;
            if (!(member instanceof FleetMemberAPI) && ship != null) member = ship.getFleetMember();
            if (!(variant instanceof ShipVariantAPI) && ship != null) variant = ship.getVariant();
            if (!(member instanceof FleetMemberAPI) && !(variant instanceof ShipVariantAPI)) {
                errors.put("chain: core=" + cls(core) + " tab=" + cls(tab) + " refitPanel=" + cls(refit) + " shipDisplay=" + cls(display) + " ship=" + cls(shipObj));
            }
            if (member instanceof FleetMemberAPI) {
                try {
                    FleetMemberAPI m = (FleetMemberAPI) member;
                    o.put("ship", m.getShipName());
                    o.put("hull", m.getHullSpec().getHullName());
                    o.put("size", m.getHullSpec().getHullSize().name());
                    if (m.getCaptain() != null && !m.getCaptain().isDefault()) o.put("captain", m.getCaptain().getNameString());
                } catch (Throwable t) {
                    errors.put("member: " + t);
                }
            }
            if (variant instanceof ShipVariantAPI) {
                ShipVariantAPI v = (ShipVariantAPI) variant;
                try {
                    fit(o, v);
                } catch (Throwable t) {
                    errors.put("fit: " + t);
                }
                if (ship != null) {
                    try {
                        hullmodOptions(o, ship, v);
                    } catch (Throwable t) {
                        errors.put("hullmods: " + t);
                    }
                }
            }
            try {
                o.put("availableWeapons", available());
            } catch (Throwable t) {
                errors.put("weapons: " + t);
            }
            o.put("note", "the ship selected on the refit screen, with unsaved edits; hullmodsCanInstall/CannotInstall are checked by the game for this ship; availableWeapons is what can be fitted from cargo, storage or bought here");
        } catch (Throwable t) {
            errors.put("refit: " + t);
        }
        if (errors.length() > 0) {
            try {
                o.put("errors", errors);
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
            if (!refitErrorLogged) Global.getLogger(CoreHook.class).warn("Refit read failed: " + errors);
            refitErrorLogged = true;
        }
        return o;
    }

    private static String cls(Object o) {
        return o == null ? "null" : o.getClass().getName();
    }

    private static void fit(JSONObject o, ShipVariantAPI v) throws Exception {
        MutableCharacterStatsAPI stats = Global.getSector().getPlayerStats();
        o.put("opUsed", v.computeOPCost(stats));
        o.put("opMax", v.getHullSpec().getOrdnancePoints(stats));
        o.put("vents", v.getNumFluxVents());
        o.put("capacitors", v.getNumFluxCapacitors());
        JSONArray mods = new JSONArray();
        for (String id : v.getHullMods()) {
            String tag = v.getSMods().contains(id) ? " [s-mod]" : v.getHullSpec().isBuiltInMod(id) ? " [built-in]" : "";
            mods.put(Json.hullModName(id) + tag);
        }
        o.put("hullmods", mods);
        JSONArray slots = new JSONArray();
        for (WeaponSize sz : WeaponSize.values()) {
            for (String slotId : v.getNonBuiltInWeaponSlots()) {
                WeaponSlotAPI slot = v.getSlot(slotId);
                if (slot == null || slot.getSlotSize() != sz) continue;
                String w = v.getWeaponId(slotId);
                WeaponSpecAPI ws = w == null ? null : Global.getSettings().getWeaponSpec(w);
                slots.put(slotId + " " + sz.name() + " " + slot.getWeaponType().name() + ": " + (ws == null ? "empty" : ws.getWeaponName()));
            }
        }
        o.put("slots", slots);
        JSONArray wings = new JSONArray();
        for (String w : v.getFittedWings()) {
            FighterWingSpecAPI ws = Global.getSettings().getFighterWingSpec(w);
            wings.put(ws == null ? w : ws.getWingName());
        }
        if (wings.length() > 0) o.put("wings", wings);
    }

    private static void hullmodOptions(JSONObject o, com.fs.starfarer.api.combat.ShipAPI ship, ShipVariantAPI v) throws Exception {
        java.util.Set<String> known = Global.getSector().getPlayerFaction().getKnownHullMods();
        int maxLogi = Global.getSettings().getInt("maxLogisticsHullmods");
        java.util.List<String> logiNow = new java.util.ArrayList<String>();
        for (String id : v.getHullMods()) {
            com.fs.starfarer.api.loading.HullModSpecAPI hs = Global.getSettings().getHullModSpec(id);
            if (hs == null || !hs.getUITags().contains("Logistics")) continue;
            if (v.getSMods().contains(id) || v.getHullSpec().getBuiltInMods().contains(id)) continue;
            logiNow.add(hs.getDisplayName());
        }
        com.fs.starfarer.api.campaign.econ.MarketAPI dockMarket = MarketSection.currentMarket(Global.getSector());
        com.fs.starfarer.api.campaign.CampaignUIAPI.CoreUITradeMode mode = dockMarket == null ? com.fs.starfarer.api.campaign.CampaignUIAPI.CoreUITradeMode.NONE : com.fs.starfarer.api.campaign.CampaignUIAPI.CoreUITradeMode.OPEN;
        o.put("logisticsHullmods", logiNow.size() + "/" + maxLogi + (logiNow.isEmpty() ? "" : " " + logiNow));
        com.fs.starfarer.api.combat.ShipAPI.HullSize size = v.getHullSpec().getHullSize();
        JSONArray can = new JSONArray();
        JSONArray cannot = new JSONArray();
        for (com.fs.starfarer.api.loading.HullModSpecAPI spec : Global.getSettings().getAllHullModSpecs()) {
            if (spec.isHidden() || spec.isHiddenEverywhere() || spec.hasTag("dmod")) continue;
            if (!known.contains(spec.getId()) && !spec.isAlwaysUnlocked()) continue;
            if (v.getHullMods().contains(spec.getId())) continue;
            String label = spec.getDisplayName() + " (" + spec.getCostFor(size) + " OP)";
            try {
                boolean logi = spec.getUITags().contains("Logistics");
                if (logi && logiNow.size() >= maxLogi) {
                    cannot.put(label + ": Maximum of " + maxLogi + " non-built-in Logistics hullmods per hull (already " + logiNow + ")");
                } else if (spec.getEffect().isApplicableToShip(ship)) {
                    String dock = null;
                    try {
                        if (!spec.getEffect().canBeAddedOrRemovedNow(ship, dockMarket, mode)) dock = spec.getEffect().getCanNotBeInstalledNowReason(ship, dockMarket, mode);
                    } catch (Throwable ignored) { Diag.swallow(ignored);
                    }
                    can.put(label + (logi ? " [Logistics]" : "") + (dock == null ? "" : " [not now: " + dock + "]"));
                } else {
                    String why = spec.getEffect().getUnapplicableReason(ship);
                    cannot.put(label + ": " + (why == null ? "not applicable" : why));
                }
            } catch (Throwable t) { Diag.swallow(t);
                cannot.put(label + ": check failed");
            }
        }
        o.put("hullmodsCanInstall", can);
        o.put("hullmodsCannotInstall", cannot);
    }

    private static JSONObject available() throws Exception {
        JSONObject o = new JSONObject();
        MutableCharacterStatsAPI stats = Global.getSector().getPlayerStats();
        o.put("cargo", stacks(Global.getSector().getPlayerFleet().getCargo(), stats, 0f));
        InteractionDialogAPI d = Global.getSector().getCampaignUI().getCurrentInteractionDialog();
        com.fs.starfarer.api.campaign.econ.MarketAPI m = d == null || d.getInteractionTarget() == null ? null : d.getInteractionTarget().getMarket();
        if (m != null) {
            for (com.fs.starfarer.api.campaign.econ.SubmarketAPI s : m.getSubmarketsCopy()) {
                if (s.getPlugin() == null || s.getPlugin().isHidden() || s.getCargoNullOk() == null) continue;
                JSONArray a = stacks(s.getCargo(), stats, s.getPlugin().isFreeTransfer() ? -1f : s.getTariff());
                if (a.length() == 0) continue;
                String key = s.getPlugin().isFreeTransfer() ? "storage: " + s.getNameOneLine()
                        : "for sale: " + s.getNameOneLine() + (s.getPlugin().isBlackMarket() ? " (black market)" : "");
                o.put(key, a);
            }
        }
        return o;
    }

    private static JSONArray stacks(com.fs.starfarer.api.campaign.CargoAPI cargo, MutableCharacterStatsAPI stats, float tariff) {
        JSONArray a = new JSONArray();
        for (com.fs.starfarer.api.campaign.CargoStackAPI st : cargo.getStacksCopy()) {
            int n = Math.round(st.getSize());
            String price = tariff >= 0f ? ", ~" + Math.round(st.getBaseValuePerUnit() * (1f + tariff)) + " cr" : "";
            if (st.isWeaponStack() && st.getWeaponSpecIfWeapon() != null) {
                WeaponSpecAPI w = st.getWeaponSpecIfWeapon();
                a.put(w.getWeaponName() + " x" + n + " (" + w.getSize().name() + " " + w.getMountType().name() + ", " + Math.round(w.getOrdnancePointCost(stats)) + " OP" + price + ")");
            } else if (st.isFighterWingStack() && st.getFighterWingSpecIfWing() != null) {
                FighterWingSpecAPI f = st.getFighterWingSpecIfWing();
                a.put(f.getWingName() + " LPC x" + n + " (" + wingOp(f) + " OP" + price + ")");
            }
        }
        return a;
    }

    private static String wingOp(FighterWingSpecAPI f) {
        try {
            return String.valueOf(Math.round(f.getOpCost(null)));
        } catch (Throwable t) { Diag.swallow(t);
            return "?";
        }
    }

    private static final class Plugin implements CustomUIPanelPlugin {
        @Override
        public void positionChanged(PositionAPI position) {
        }

        @Override
        public void renderBelow(float alphaMult) {
        }

        @Override
        public void render(float alphaMult) {
            if (System.currentTimeMillis() - lastListenerRender > 100) Toast.draw();
        }

        @Override
        public void advance(float amount) {
            try {
                StateDumpScript.pollMarkKey();
                StateDumpScript.pollAskKey();
                ChatWindow.reopenIfPending();
                StateDumpScript.pollChat();
                Toast.pollPinKey();
                Highlighter.advance();
            } catch (Throwable ignored) { Diag.swallow(ignored);
            }
        }

        @Override
        public void processInput(List<InputEventAPI> events) {
        }

        @Override
        public void buttonPressed(Object buttonId) {
        }
    }
}
