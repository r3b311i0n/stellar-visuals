package stellarvisuals;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.campaign.PlanetSpecAPI;
import org.apache.log4j.Logger;
import org.lwjgl.opengl.GL11;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Loads our large pictures with mipmaps: nebulas and giants. The game only makes those for pictures up to 1024 px, and without
 * them the clouds would shimmer in a battle seen from far away, and giants when they turn.
 */
public class CloudSheets {

    private static final Logger LOG = Global.getLogger(CloudSheets.class);
    private static final String[] KEYS = {"nebula", "nebula_blue", "nebula_amber"};

    /** Only while the game starts: whoever already holds one of the pictures would go on drawing the old, deleted one. */
    static void loadWithMipmaps() {
        SettingsAPI settings = Global.getSettings();
        for (String key : KEYS) {
            String path = settings.getSpriteName("terrain", key);
            if (!path.startsWith("graphics/svfx/")) {
                LOG.info("Clouds of " + key + " come from " + path);
                continue;
            }
            boolean smooth = reload(path);
            LOG.info("Clouds of " + key + ": " + path + ", " + (int) settings.getSprite(path).getWidth() + " px, mipmaps " + smooth);
        }
    }

    /** The pictures of giants. The game has already loaded those that planets.json names, the others are only known to GiantLooks. */
    static void loadGiants() {
        SettingsAPI settings = Global.getSettings();
        long start = System.nanoTime();
        Set<String> loaded = new HashSet<>();
        for (PlanetSpecAPI type : settings.getAllPlanetSpecs()) {
            loaded.add(type.getTexture());
            loaded.add(type.getCloudTexture());
        }
        List<String> pictures = new ArrayList<>(GiantLooks.CLOUDS);
        pictures.add(GiantLooks.HAZE);
        for (GiantLooks.Look look : GiantLooks.Look.values()) {
            pictures.add(look.picture);
        }
        int smooth = 0;
        for (String path : pictures) {
            smooth += (loaded.contains(path) ? reload(path) : load(path)) ? 1 : 0;
        }
        for (String path : pictures) {
            String wind = GiantLooks.windOf(path);
            if (wind != null) {
                try {
                    settings.loadTexture(wind);
                } catch (IOException e) {
                    throw new RuntimeException(wind + " is missing", e);
                }
            }
        }
        LOG.info(pictures.size() + " pictures of giants, " + smooth + " with mipmaps, loaded in " + (System.nanoTime() - start) / 1000000 + " ms");
    }

    /** @return whether it has mipmaps now */
    private static boolean reload(String path) {
        SettingsAPI settings = Global.getSettings();
        int old = settings.getSprite(path).getTextureId();
        settings.unloadTexture(path);
        boolean smooth = load(path);
        if (settings.getSprite(path).getTextureId() != old) {
            GL11.glDeleteTextures(old); // unloadTexture only forgets it
        }
        return smooth;
    }

    /** @return whether it has mipmaps */
    private static boolean load(String path) {
        SettingsAPI settings = Global.getSettings();
        try {
            try {
                settings.forceMipmapsFor(path, true); // only counts for pictures loaded afterwards
                settings.loadTexture(path);
                return true;
            } catch (IOException e) {
                LOG.error(path + " stays without mipmaps", e);
                settings.forceMipmapsFor(path, false);
                settings.loadTexture(path);
                return false;
            }
        } catch (IOException e) {
            throw new RuntimeException(path + " could not be loaded", e); // the game would crash later, or planets would be invisible
        }
    }
}
