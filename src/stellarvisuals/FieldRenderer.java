package stellarvisuals;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import com.fs.starfarer.api.campaign.CampaignTerrainAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.campaign.terrain.FlareManager.Flare;
import com.fs.starfarer.api.impl.campaign.terrain.MagneticFieldTerrainPlugin;
import com.fs.starfarer.api.impl.campaign.terrain.MagneticFieldTerrainPlugin.MagneticFieldParams;
import org.lwjgl.util.vector.Vector2f;

/** Draws the magnetic fields of planets and stars. Where they are, their colours and their storms stay the game's and are only read. */
public class FieldRenderer extends StripRenderer {

    private static final String NAME = "Magnetic fields";

    // Static: the plugin makes a new renderer on every game load, but shaders only need compiling once
    private static FieldRing ring;
    private static boolean loadAttempted = false;

    /** The fields that are ours in this frame. */
    private final List<MagneticFieldTerrainPlugin> fields = new ArrayList<>();

    FieldRenderer() {
        super(NAME, "svfx_fieldStrength");
    }

    @Override
    void clear() {
        fields.clear();
    }

    @Override
    void choose(LocationAPI location, ViewportAPI viewport) {
        for (MagneticFieldTerrainPlugin field : fields(location)) {
            SpriteAPI strip = field.getAuroraTexture();
            if (strip == null || !load()) {
                continue;
            }
            if (viewport.isNearViewport(field.getAuroraCenterLoc(), Math.max(field.getAuroraOuterRadius(), field.getAuroraInnerRadius() + 10f))) {
                fields.add(field);
            }
            hide(strip);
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

    @Override
    void draw(ViewportAPI viewport) {
        for (MagneticFieldTerrainPlugin field : fields) {
            SectorEntityToken body = field.getParams().relatedEntity;
            boolean poles = body instanceof PlanetAPI planet && !planet.isStar();
            Vector2f center = field.getAuroraCenterLoc();
            ring.draw(center.x, center.y, field.getAuroraInnerRadius(), field.getAuroraOuterRadius(), field.getParams().baseColor, storm(field),
                    poles ? PlanetAxis.of((PlanetAPI) body) : null, StarLooks.seed(body.getId()), time, viewport.getViewMult(),
                    viewport.getAlphaMult() * strength);
        }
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

    /** Loads the shader on first use. */
    private static boolean load() {
        if (!loadAttempted) {
            loadAttempted = true;
            int program = load(NAME, "svfx_field.vert", "svfx_field.frag");
            ring = program == 0 ? null : new FieldRing(program);
        }
        return ring != null;
    }
}
