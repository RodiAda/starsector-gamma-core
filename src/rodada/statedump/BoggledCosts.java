package rodada.statedump;

import boggled.campaign.econ.boggledTools;

final class BoggledCosts {
    private BoggledCosts() {
    }

    static boolean getBooleanSetting(String k) {
        return boggledTools.getBooleanSetting(k);
    }

    static int getIntSetting(String k) {
        return boggledTools.getIntSetting(k);
    }

    static int[] getQuantitiesForStableLocationConstruction(String type) {
        return boggledTools.getQuantitiesForStableLocationConstruction(type);
    }
}
