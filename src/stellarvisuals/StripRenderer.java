package stellarvisuals;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import lunalib.lunaSettings.LunaSettings;
import lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin;
import org.apache.log4j.Logger;
import org.dark.shaders.util.ShaderLib;

/**
 * Draws something in place of the strips of light that the game lays around planets and stars: magnetic fields and coronas.
 * <p>
 * The game's own strip has to go meanwhile. Each has a sprite object of its own, which is never saved. A huge width makes the strip show
 * only the edge of its picture, where that is transparent. The width is only changed while the game draws the terrain.
 */
abstract class StripRenderer implements LunaCampaignRenderingPlugin {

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
    private final String name, setting;
    private boolean broken = false;
    private LocationAPI logged;
    /** From the setting. */
    float strength = 1f;
    double time = 0;

    /** @param name for the log. @param setting how strong they are */
    StripRenderer(String name, String setting) {
        this.name = name;
        this.setting = setting;
    }

    /** Decides once per frame what to draw, and calls hide for the game's strip of each. Also for those out of view, whose strip may reach farther. */
    abstract void choose(LocationAPI location, ViewportAPI viewport);

    abstract void draw(ViewportAPI viewport);

    /** Forget what was chosen. */
    abstract void clear();

    @Override
    public boolean isExpired() {
        return false;
    }

    @Override
    public void advance(float amount) {
        time += amount; // more than once per frame in fast-forward, never while paused
    }

    @Override
    public EnumSet<CampaignEngineLayers> getActiveLayers() {
        return layers;
    }

    @Override
    public void render(CampaignEngineLayers layer, ViewportAPI viewport) {
        try {
            if (layer == DRAW) {
                draw(viewport);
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
        clear();
    }

    private void begin(ViewportAPI viewport) {
        LocationAPI location = Global.getSector().getCurrentLocation();
        if (location == null || location.isHyperspace() || !ShaderLib.areShadersAllowed()) {
            return;
        }
        // The setting is read every frame so changes in the settings menu show immediately
        Double value = LunaSettings.getDouble(StellarVisualsPlugin.MOD_ID, setting);
        strength = value == null ? 1f : value.floatValue();
        if (strength < WEAKEST) {
            return;
        }
        choose(location, viewport);
        if (!hidden.isEmpty() && logged != location) {
            logged = location;
            LOG.info(name + " in " + location.getName() + ": " + hidden.size());
        }
    }

    void hide(SpriteAPI strip) {
        hidden.add(new Hidden(strip, strip.getWidth()));
        strip.setWidth(HIDDEN);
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
