package stellarvisuals;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import org.apache.log4j.Logger;
import org.lwjgl.opengl.GL11;

import java.io.IOException;

/**
 * Loads our large nebula pictures once more, this time with mipmaps. The game only makes those for pictures up to 1024 px, and
 * without them the clouds would shimmer in a battle seen from far away.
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
            int old = settings.getSprite(path).getTextureId();
            boolean smooth = true;
            settings.unloadTexture(path);
            try {
                try {
                    settings.forceMipmapsFor(path, true); // only counts for pictures loaded afterwards
                    settings.loadTexture(path);
                } catch (IOException e) {
                    LOG.error("Clouds of " + key + " stay without mipmaps", e);
                    smooth = false;
                    settings.forceMipmapsFor(path, false);
                    settings.loadTexture(path);
                }
            } catch (IOException e) {
                throw new RuntimeException(path + " could not be loaded again", e); // any battle would crash without it
            }
            int now = settings.getSprite(path).getTextureId();
            if (now != old) {
                GL11.glDeleteTextures(old); // unloadTexture only forgets it
            }
            LOG.info("Clouds of " + key + ": " + path + ", " + (int) settings.getSprite(path).getWidth() + " px, mipmaps " + smooth);
        }
    }
}
