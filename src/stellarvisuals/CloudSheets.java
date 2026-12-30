package stellarvisuals;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.campaign.PlanetSpecAPI;
import org.apache.log4j.Logger;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.ContextCapabilities;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Loads pictures that have to be ready while the game starts: nebulas, giants and stars, and fills our copy of the game's aurora. The large
 * ones get mipmaps, which the game only makes for pictures up to 1024 px. Without them the clouds would shimmer in a battle seen from far
 * away, and giants when they turn.
 */
public class CloudSheets {

    private static final Logger LOG = Global.getLogger(CloudSheets.class);
    /** Whether our copy of the game's aurora shows the same as the original. */
    static boolean auroraReady = false;
    /** Whether the heat of Aka Mainyu can be hidden wherever the planet spins. Otherwise it has to do without. */
    static boolean heatReady = false;
    private static final String[] KEYS = {"nebula", "nebula_blue", "nebula_amber"};

    static void loadWithMipmaps() {
        SettingsAPI settings = Global.getSettings();
        for (String key : KEYS) {
            String path = settings.getSpriteName("terrain", key);
            if (!path.startsWith("graphics/svfx/")) {
                LOG.info("Clouds of " + key + " come from " + path);
                continue;
            }
            boolean smooth = smooth(path);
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
        pictures.add(TidalLock.HEAT);
        for (GiantLooks.Look look : GiantLooks.Look.values()) {
            pictures.add(look.picture);
        }
        int smooth = 0;
        for (String path : pictures) {
            smooth += (loaded.contains(path) ? smooth(path) : load(path)) ? 1 : 0;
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
        ContextCapabilities can = GLContext.getCapabilities();
        if (can.OpenGL33 || can.GL_ARB_texture_swizzle) {
            showHeat(false);
            heatReady = true;
        }
        LOG.info(pictures.size() + " pictures of giants, " + smooth + " with mipmaps, loaded in " + (System.nanoTime() - start) / 1000000 + " ms");
    }

    static void showHeat(boolean visible) {
        TidalLock.glow(Global.getSettings().getSprite(TidalLock.HEAT).getTextureId(), visible);
    }

    /** The surfaces of stars. The game has already loaded those that planets.json names. */
    static void loadStars() {
        SettingsAPI settings = Global.getSettings();
        Set<String> pictures = StarPainter.pictures();
        for (PlanetSpecAPI type : settings.getAllPlanetSpecs()) {
            pictures.remove(type.getTexture());
        }
        pictures.forEach(CloudSheets::load); // up to 1024 px the game makes mipmaps by itself
        LOG.info(pictures.size() + " more pictures of stars loaded");
    }

    /** Fills our copy of the game's aurora, which is an empty picture of 2x2 px until then. */
    static void copyAurora() {
        SettingsAPI settings = Global.getSettings();
        try {
            ContextCapabilities can = GLContext.getCapabilities();
            if (!can.OpenGL33 && !can.GL_ARB_texture_swizzle) {
                LOG.info("This graphics card can't hide the game's auroras, so three giants keep them");
                return;
            }
            settings.loadTexture(GiantLooks.AURORA);
            CityLights.Surface old = CityLights.Surface.read(settings.getSprite(GiantLooks.OLD_AURORA).getTextureId());
            if (old != null && old.height() == old.width() / 2) {
                ByteBuffer pixels = BufferUtils.createByteBuffer(old.rgba().length);
                pixels.put(old.rgba()).flip();
                CityLights.upload(settings.getSprite(GiantLooks.AURORA).getTextureId(), old.width(), pixels);
                auroraReady = true;
            }
        } catch (IOException | RuntimeException | LinkageError e) {
            LOG.error("Could not copy the game's aurora, so three giants keep it", e);
        }
    }

    /**
     * For a picture that the game has loaded without mipmaps. Reading and unpacking it a second time would take up to 0.3 s.
     *
     * @return whether it has mipmaps now
     */
    private static boolean smooth(String path) {
        if (!GLContext.getCapabilities().OpenGL30) {
            return reload(path);
        }
        SettingsAPI settings = Global.getSettings();
        try {
            settings.forceMipmapsFor(path, true); // only a note for the game, in case it loads the picture again
        } catch (IOException e) {
            return reload(path);
        }
        addMipmaps(settings.getSprite(path).getTextureId());
        return true;
    }

    /** The same as the game does while it loads smaller pictures, see TextureLoader. */
    static void addMipmaps(int texture) {
        int before = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
        GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, before);
    }

    /** Only while the game starts: whoever already holds the picture would go on drawing the old, deleted one. @return whether it has mipmaps now */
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
