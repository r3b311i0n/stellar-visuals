package stellarvisuals;

import java.util.EnumSet;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import lunalib.lunaSettings.LunaSettings;
import lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin;
import org.apache.log4j.Logger;

/** Bends space where fleets jump, and draws their ships into it. JumpWatch reads the jumps, which stay the game's. */
public class JumpRenderer implements LunaCampaignRenderingPlugin {

    private static final Logger LOG = Global.getLogger(JumpRenderer.class);

    /** Below the fleets, in their layer but before them, and above them. */
    private static final CampaignEngineLayers BELOW = CampaignEngineLayers.TERRAIN_SLIPSTREAM;
    private static final CampaignEngineLayers FLEETS = CampaignEngineLayers.FLEETS;
    private static final CampaignEngineLayers ABOVE = CampaignEngineLayers.TERRAIN_8;

    private static JumpBatch batch;
    private static boolean loaded = false;

    private final EnumSet<CampaignEngineLayers> layers = EnumSet.of(BELOW, FLEETS, ABOVE);
    private final JumpWatch watch = new JumpWatch();
    /** Seconds since the last frame. */
    private float seconds = 0f;
    /** 0 if there is nothing to draw in this frame. */
    private float strength = 0f;
    private boolean broken = false, logged = false;

    @Override
    public boolean isExpired() {
        return false;
    }

    @Override
    public void advance(float amount) {
        seconds += amount; // more than once per frame in fast-forward, never while paused
    }

    @Override
    public EnumSet<CampaignEngineLayers> getActiveLayers() {
        return layers;
    }

    @Override
    public void render(CampaignEngineLayers layer, ViewportAPI viewport) {
        try {
            if (layer == BELOW) {
                strength = 0f;
                strength = read(viewport);
                seconds = 0f;
            }
            if (strength > 0f) {
                draw(layer, viewport);
            }
        } catch (RuntimeException | LinkageError e) {
            broken = true;
            strength = 0f;
            watch.clear();
            LOG.error("Jumps have only the game's own look until a game is loaded again", e);
        }
    }

    /** @return the setting, 0 if no fleet jumps */
    private float read(ViewportAPI viewport) {
        if (broken) {
            return 0f;
        }
        LocationAPI location = Global.getSector().getCurrentLocation();
        // The setting is read every frame so changes in the settings menu show immediately.
        Double setting = LunaSettings.getDouble(StellarVisualsPlugin.MOD_ID, "svfx_jumpEffects");
        float wanted = setting == null ? 1f : setting.floatValue();
        if (location == null || wanted <= 0f) {
            watch.clear();
            return 0f;
        }
        watch.read(location, viewport, seconds);
        if (watch.fx.isEmpty() || batch() == null) {
            return 0f;
        }
        if (!logged) {
            logged = true;
            LOG.info("First jump of a fleet drawn");
        }
        return wanted;
    }

    private void draw(CampaignEngineLayers layer, ViewportAPI viewport) {
        batch.begin(Math.min(1f, strength) * viewport.getAlphaMult(), Math.max(1f, strength));
        try {
            if (layer == BELOW) {
                batch.drawOpenings(watch.fx, sky(!Global.getSector().getCurrentLocation().isHyperspace()));
            } else if (layer == FLEETS) {
                batch.copyBelowShips(watch.fx);
            } else if (layer == ABOVE) {
                batch.drawShips(watch.fx);
            }
        } finally {
            batch.end();
        }
    }

    /** @return null if there are no shaders, which is logged once */
    static JumpBatch batch() {
        if (!loaded) {
            loaded = true;
            int program = ShaderFiles.load("svfx_jump.vert", null, "svfx_jump.frag");
            batch = program == 0 ? null : new JumpBatch(program);
        }
        return batch;
    }

    /**
     * The game always has both pictures. It loads the sky of each system into the texture of the default one when it draws the system for the
     * first time, so before that it shows the system the player was in last.
     */
    static JumpBatch.Sky sky(boolean hyperspace) {
        SpriteAPI sprite = Global.getSettings().getSprite("backgrounds", hyperspace ? "defaultHyperBackground" : "defaultSpaceBackground");
        return new JumpBatch.Sky(sprite.getTextureId(), sprite.getTextureWidth(), sprite.getTextureHeight());
    }
}
