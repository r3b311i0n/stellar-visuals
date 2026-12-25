package stellarvisuals;

import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.campaign.CampaignPlanet;
import com.fs.starfarer.combat.entities.terrain.Planet;

/** How a planet stands on the screen. Only reads. The drawing object counts, because GiantPainter turns some giants upside down. */
final class PlanetAxis {

    private static boolean changed = false; // the game's classes, which are outside the API

    private PlanetAxis() {
    }

    /** @return direction of its magnetic north pole, see FieldRing.pole */
    static float[] pole(PlanetAPI planet) {
        if (!changed) {
            try {
                if (planet instanceof CampaignPlanet drawn) {
                    Planet graphics = drawn.getGraphics();
                    return pole(planet, graphics.getTilt(), graphics.getPitch());
                }
            } catch (LinkageError e) {
                changed = true;
            }
        }
        return pole(planet, planet.getSpec().getTilt(), planet.getSpec().getPitch());
    }

    private static float[] pole(PlanetAPI planet, float tilt, float pitch) {
        return FieldRing.pole(tilt, pitch, planet.getAngle(), StarLooks.seed(planet.getId() + "pole"), "ice_giant".equals(planet.getTypeId()));
    }
}
