package stellarvisuals;

import java.awt.Color;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.CampaignTerrainAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.campaign.terrain.FlareManager.Flare;
import com.fs.starfarer.api.impl.campaign.terrain.MagneticFieldTerrainPlugin;
import com.fs.starfarer.api.impl.campaign.terrain.MagneticFieldTerrainPlugin.MagneticFieldParams;
import lunalib.lunaSettings.LunaSettings;
import lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin;
import org.apache.log4j.Logger;
import org.dark.shaders.util.ShaderLib;
import org.lwjgl.util.vector.Vector2f;

/**
 * Draws the magnetic fields of planets and stars. Where they are, their colours and their storms stay the game's and are only read.
 * <p>
 * The game's own strip has to go meanwhile. Every field has a sprite object of its own for it, which is never saved. A huge width makes
 * the strip show only the edge of its picture, where that is transparent. The width is only changed while the game draws the terrain.
 */
public class FieldRenderer implements LunaCampaignRenderingPlugin {

    private static final Logger LOG = Global.getLogger(FieldRenderer.class);

    /** Before any terrain is drawn, right after the game drew the fields, and after that. */
    private static final CampaignEngineLayers FIRST = CampaignEngineLayers.TERRAIN_1;
    private static final CampaignEngineLayers DRAW = CampaignEngineLayers.TERRAIN_7;
    private static final CampaignEngineLayers AFTER = CampaignEngineLayers.TERRAIN_7A;

    private static final float HIDDEN = 1e9f;
    /** Below this setting the game draws its own fields. A storm hides fleets, so it must never be too faint to see. */
    private static final float WEAKEST = 0.3f;
    /** The picture whose edge is transparent. If another mod uses its own, its fields stay as they are. */
    private static final String PICTURE = "graphics/planets/aurorae.png";

    private record Hidden(SpriteAPI strip, float width) {}

    // Static: the plugin makes a new renderer on every game load, but shaders only need compiling once
    private static FieldRing ring;
    private static boolean loadAttempted = false;

    private final EnumSet<CampaignEngineLayers> layers = EnumSet.of(FIRST, DRAW, AFTER);
    private final List<Hidden> hidden = new ArrayList<>();
    /** The fields that are ours in this frame. */
    private final List<MagneticFieldTerrainPlugin> fields = new ArrayList<>();
    private float strength = 1f;
    private double time = 0;
    private boolean broken = false;
    private LocationAPI logged;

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
                for (MagneticFieldTerrainPlugin field : fields) {
                    draw(field, viewport);
                }
                return;
            }
            // Always comes first, so that the game's strip is back whatever went wrong before
            restore();
            if (layer == FIRST && !broken) {
                choose(viewport);
            }
        } catch (RuntimeException | LinkageError e) {
            broken = true;
            restore();
            LOG.error("Magnetic fields keep the game's look until a game is loaded again", e);
        }
    }

    private void restore() {
        for (Hidden strip : hidden) {
            strip.strip.setWidth(strip.width);
        }
        hidden.clear();
        fields.clear();
    }

    /** Decides once per frame which fields are ours, for hiding and drawing alike. */
    private void choose(ViewportAPI viewport) {
        LocationAPI location = Global.getSector().getCurrentLocation();
        if (location == null || location.isHyperspace() || !ShaderLib.areShadersAllowed()) {
            return;
        }
        // The setting is read every frame so changes in the settings menu show immediately
        Double setting = LunaSettings.getDouble(StellarVisualsPlugin.MOD_ID, "svfx_fieldStrength");
        strength = setting == null ? 1f : setting.floatValue();
        if (strength < WEAKEST) {
            return;
        }
        int all = 0;
        for (MagneticFieldTerrainPlugin field : fields(location)) {
            SpriteAPI strip = field.getAuroraTexture();
            if (strip == null || !load()) {
                continue;
            }
            all++;
            if (viewport.isNearViewport(field.getAuroraCenterLoc(), Math.max(field.getAuroraOuterRadius(), field.getAuroraInnerRadius() + 10f))) {
                fields.add(field);
            }
            // Also those out of view: the game's strip reaches farther than ours
            hidden.add(new Hidden(strip, strip.getWidth()));
            strip.setWidth(HIDDEN);
        }
        if (all > 0 && logged != location) {
            logged = location;
            LOG.info("Magnetic fields in " + location.getName() + ": " + all);
        }
    }

    /** @return all fields there that are the game's own kind and have a body in the middle */
    static List<MagneticFieldTerrainPlugin> fields(LocationAPI location) {
        List<MagneticFieldTerrainPlugin> fields = new ArrayList<>();
        for (CampaignTerrainAPI terrain : location.getTerrainCopy()) {
            // Only exactly this class: others that build on it look different on purpose
            if (terrain.getPlugin() != null && terrain.getPlugin().getClass() == MagneticFieldTerrainPlugin.class) {
                MagneticFieldTerrainPlugin field = (MagneticFieldTerrainPlugin) terrain.getPlugin();
                MagneticFieldParams params = field.getParams();
                if (params != null && params.relatedEntity != null && params.baseColor != null) {
                    fields.add(field);
                }
            }
        }
        return fields;
    }

    private void draw(MagneticFieldTerrainPlugin field, ViewportAPI viewport) {
        SectorEntityToken body = field.getParams().relatedEntity;
        boolean poles = body instanceof PlanetAPI planet && !planet.isStar();
        Vector2f center = field.getAuroraCenterLoc();
        ring.draw(center.x, center.y, field.getAuroraInnerRadius(), field.getAuroraOuterRadius(), field.getParams().baseColor, storm(field),
                poles ? PlanetAxis.of((PlanetAPI) body) : null, StarLooks.seed(body.getId()), time, viewport.getViewMult(),
                viewport.getAlphaMult() * strength);
    }

    /** @return null if there is none at the moment */
    private static FieldRing.Storm storm(MagneticFieldTerrainPlugin field) {
        Flare flare = field.getFlareManager() == null ? null : field.getFlareManager().getActiveFlare();
        if (flare == null || flare.fader == null || flare.arc <= 0f) {
            return null;
        }
        List<Color> colors = flare.colors;
        return colors == null || colors.isEmpty() ? null : new FieldRing.Storm(flare.direction, flare.arc, flare.fader.getBrightness(), colors);
    }

    /** Loads the shader on first use. Must run while the game is drawing. */
    private static boolean load() {
        if (!loadAttempted) {
            loadAttempted = true;
            int program = PICTURE.equals(Global.getSettings().getSpriteName("terrain", "aurora"))
                    ? ShaderFiles.load("svfx_field.vert", "svfx_common.frag", "svfx_field.frag") : 0;
            if (program != 0) {
                ring = new FieldRing(program);
            } else {
                LOG.warn("Magnetic fields keep the game's look: no shader, or another mod has its own picture for them");
            }
        }
        return ring != null;
    }
}
