package stellarvisuals;

import lunalib.lunaSettings.LunaSettings;

/** Reads the player's settings from LunaLib. Whatever has to follow a change in the menu at once asks in every frame. */
final class ModSettings {

    private ModSettings() {
    }

    /** Also if the setting is missing. */
    static boolean isOn(String setting) {
        return !Boolean.FALSE.equals(LunaSettings.getBoolean(StellarVisualsPlugin.MOD_ID, setting));
    }

    /** @return 1 if the setting is missing */
    static float strength(String setting) {
        return strength(setting, 1f);
    }

    static float strength(String setting, float ifMissing) {
        Double value = LunaSettings.getDouble(StellarVisualsPlugin.MOD_ID, setting);
        return value == null ? ifMissing : value.floatValue();
    }
}
