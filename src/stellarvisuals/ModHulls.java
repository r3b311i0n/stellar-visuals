package stellarvisuals;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.ModSpecAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import org.json.JSONException;

/** Tells ships of mods from the game's own. */
final class ModHulls {

    /** By hull ID: whether a mod made it out of a ship of the game. Kept for all battles, because hulls and mods only change when the game starts. */
    private static final Map<String, Boolean> MODDED_SKINS = new HashMap<>();

    private ModHulls() {
    }

    /** Skins have the source of the ship they were made from. So for a mod's skin of a ship of the game, look who has its file. */
    static boolean isFromMod(ShipHullSpecAPI hull) {
        if (hull.getSourceMod() != null) {
            return true;
        }
        String file = hull.getShipFilePath();
        return file != null && file.endsWith(".skin")
                && MODDED_SKINS.computeIfAbsent(hull.getHullId(), id -> isInMod(file.replace('\\', '/')));
    }

    /** @param file with slashes. On Windows the game's own paths have backslashes, but it refuses to load those */
    private static boolean isInMod(String file) {
        for (ModSpecAPI mod : Global.getSettings().getModManager().getEnabledModsCopy()) {
            try {
                Global.getSettings().loadText(file, mod.getId());
                return true;
            } catch (IOException | JSONException | RuntimeException e) {
                // not in this one
            }
        }
        return false;
    }
}
