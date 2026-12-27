package stellarvisuals;

import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.campaign.BaseLocation;
import com.fs.starfarer.campaign.CampaignPlanet;
import com.fs.starfarer.combat.entities.terrain.Planet;
import org.lwjgl.util.vector.Vector2f;

/** How a planet stands on the screen and where its light comes from. Only reads. The drawing object counts, because GiantPainter and StarPainter turn some upside down. */
final class PlanetAxis {

    private static boolean changed = false; // the game's classes, which are outside the API

    private PlanetAxis() {
    }

    /** @return see FieldRing.axes */
    static float[] of(PlanetAPI planet) {
        float[] lean = lean(planet);
        return FieldRing.axes(lean[0], lean[1], planet.getAngle(), StarLooks.seed(planet.getId() + "pole"), GiantLooks.isIce(planet));
    }

    /** @return tilt and pitch in degrees, the way it is drawn */
    static float[] lean(PlanetAPI planet) {
        if (!changed) {
            try {
                if (planet instanceof CampaignPlanet drawn) {
                    Planet graphics = drawn.getGraphics();
                    return new float[] {graphics.getTilt(), graphics.getPitch()};
                }
            } catch (LinkageError e) {
                changed = true;
            }
        }
        return new float[] {planet.getSpec().getTilt(), planet.getSpec().getPitch()};
    }

    /** @return the picture of its night side that it is drawn with, or null */
    static String glow(PlanetAPI planet) {
        if (!changed) {
            try {
                if (planet instanceof CampaignPlanet drawn) {
                    return drawn.getGraphics().getSpec().getGlowTexture();
                }
            } catch (LinkageError e) {
                changed = true;
            }
        }
        return planet.getSpec().getGlowTexture();
    }

    /** @return direction to its star as CampaignPlanet.render places the light, length 1, or null if light comes from everywhere */
    static float[] sun(PlanetAPI planet) {
        SectorEntityToken source = planet.getLightSource();
        if (source == null || source.hasTag(Tags.AMBIENT_LS)) {
            return null;
        }
        Vector2f from = planet.getLocation(), to = source.getLocation();
        float x = to.x - from.x, y = to.y - from.y, far = (float) Math.sqrt(x * x + y * y);
        if (far < 1f) {
            return null;
        }
        float height = 0.5f; // swings between 0 and 1 in 20 days
        if (!changed) {
            try {
                if (planet.getContainingLocation() instanceof BaseLocation location && location.getLightHeight() != null) {
                    height = location.getLightHeight().getBrightness();
                }
            } catch (LinkageError e) {
                changed = true;
            }
        }
        float up = 0.75f * (1.5f * height - 0.5f), length = (float) Math.sqrt(1f + up * up);
        return new float[] {x / far / length, y / far / length, up / length};
    }
}
