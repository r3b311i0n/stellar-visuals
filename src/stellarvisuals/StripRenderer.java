package stellarvisuals;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.campaign.terrain.FlareManager;
import com.fs.starfarer.api.impl.campaign.terrain.FlareManager.Flare;
import lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin;
import org.apache.log4j.Logger;
import org.dark.shaders.util.ShaderLib;

/**
 * Draws something in place of the strips of light that the game lays around planets and stars: magnetic fields and coronas.
 * <p>
 * The game's own strip has to go meanwhile. Each has a sprite object of its own, which is never saved. A huge width makes the strip show
 * only the edge of its picture, where that is transparent. The width is only changed while the game draws the terrain.
 *
 * @param <T> the game's class for this kind of terrain
 */
abstract class StripRenderer<T> implements LunaCampaignRenderingPlugin {

    private static final Logger LOG = Global.getLogger(StripRenderer.class);

    /** Before any terrain is drawn, right after the game drew the strips, and after that. */
    private static final CampaignEngineLayers FIRST = CampaignEngineLayers.TERRAIN_1;
    private static final CampaignEngineLayers DRAW = CampaignEngineLayers.TERRAIN_7;
    private static final CampaignEngineLayers AFTER = CampaignEngineLayers.TERRAIN_7A;

    private static final float HIDDEN = 1e9f;
    /** Below this setting the game draws its own. They mark places where fleets are hidden or damaged, so they must never be too faint to see. */
    private static final float WEAKEST = 0.3f;
    /** The picture whose edge is transparent. If another mod uses its own, everything stays as it is. */
    private static final String PICTURE = "graphics/planets/aurorae.png";

    private record Hidden(SpriteAPI strip, float width) {}

    private final EnumSet<CampaignEngineLayers> layers = EnumSet.of(FIRST, DRAW, AFTER);
    private final List<Hidden> hidden = new ArrayList<>();
    /** Those of which we draw something in this frame. */
    private final List<T> shown = new ArrayList<>();
    private final String name, setting;
    private boolean broken = false, drawn = true;
    private LocationAPI logged;
    /** From the setting. */
    float strength = 1f;
    double time = 0;

    /** @param name for the log. @param setting how strong they are */
    StripRenderer(String name, String setting) {
        this.name = name;
        this.setting = setting;
    }

    /** Decides once per frame which ones are ours, and calls replace for each. */
    abstract void choose(LocationAPI location, ViewportAPI viewport);

    abstract void draw(T terrain, ViewportAPI viewport);

    @Override
    public boolean isExpired() {
        return false;
    }

    /**
     * Never comes while the game is paused, but several times per frame while the player speeds up the campaign. Everything moves at its usual speed
     * then, or it would flicker close up. How old a flare or storm is comes from the game and does speed up.
     */
    @Override
    public void advance(float amount) {
        if (drawn) {
            time += amount;
            drawn = false;
        }
    }

    @Override
    public EnumSet<CampaignEngineLayers> getActiveLayers() {
        return layers;
    }

    @Override
    public void render(CampaignEngineLayers layer, ViewportAPI viewport) {
        drawn = true;
        try {
            if (layer == DRAW) {
                for (T terrain : shown) {
                    draw(terrain, viewport);
                }
                return;
            }
            // Always comes first, so that the game's strips are back whatever went wrong before
            restore();
            if (layer == FIRST && !broken) {
                begin(viewport);
            }
        } catch (RuntimeException | LinkageError e) {
            broken = true;
            restore();
            LOG.error(name + " keep the game's look until a game is loaded again", e);
        }
    }

    private void restore() {
        for (Hidden strip : hidden) {
            strip.strip.setWidth(strip.width);
        }
        hidden.clear();
        shown.clear();
    }

    private void begin(ViewportAPI viewport) {
        LocationAPI location = Global.getSector().getCurrentLocation();
        if (location == null || location.isHyperspace() || !ShaderLib.areShadersAllowed()) {
            return;
        }
        // The setting is read every frame so changes in the settings menu show immediately
        strength = ModSettings.strength(setting);
        if (strength < WEAKEST) {
            return;
        }
        choose(location, viewport);
        if (!hidden.isEmpty() && logged != location) {
            logged = location;
            LOG.info(name + " in " + location.getName() + ": " + hidden.size());
        }
    }

    /** Hides the game's strip. @param inView whether to draw ours. The game's strip may reach farther, so it goes in any case */
    void replace(T terrain, SpriteAPI strip, boolean inView) {
        if (inView) {
            shown.add(terrain);
        }
        hidden.add(new Hidden(strip, strip.getWidth()));
        strip.setWidth(HIDDEN);
    }

    /** @return the flare or storm that is there at the moment, or null */
    static Flare active(FlareManager flares) {
        Flare flare = flares == null ? null : flares.getActiveFlare();
        return flare == null || flare.fader == null || flare.arc <= 0f ? null : flare;
    }

    /** Must run while the game is drawing. @return 0 if the game has to draw its strips itself */
    static int load(String name, String vertexFile, String fragmentFile) {
        int program = PICTURE.equals(Global.getSettings().getSpriteName("terrain", "aurora"))
                ? ShaderFiles.load(vertexFile, "svfx_common.frag", fragmentFile) : 0;
        if (program == 0) {
            LOG.warn(name + " keep the game's look: no shader, or another mod has its own picture for them");
        }
        return program;
    }
}
