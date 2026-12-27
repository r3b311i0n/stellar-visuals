package stellarvisuals;

import java.util.function.Consumer;

import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.campaign.CampaignPlanet;
import com.fs.starfarer.loading.specs.PlanetSpec;

/**
 * Gives a planet or star another look without anything of it getting into the save. The only place that calls setSpec.
 * <p>
 * A planet has two sets of values: its own (PlanetAPI.getSpec), which the save compares with the type, and the one its drawing
 * object uses (CampaignPlanet.getGraphics), which is never saved. Only the second one gets a changed copy.
 */
final class PlanetCopy {

    private PlanetCopy() {
    }

    /**
     * The game replaces the copy when something about the planet changes, so compare it with getGraphics().getSpec() in every frame.
     *
     * @param changes what is different about the copy. It begins with the planet's own values
     * @return the copy that the planet is drawn with from now on
     */
    static PlanetSpec give(CampaignPlanet planet, Consumer<PlanetSpec> changes) {
        // getSpec has to come first: without values of its own, the planet would copy ours the next time somebody asks, and save them
        PlanetSpec copy = planet.getSpec().clone();
        changes.accept(copy);
        planet.getGraphics().setSpec(copy);
        return copy;
    }

    /** Only does something if the planet still has the copy. @param planet and copy may be null */
    static void takeBack(PlanetAPI planet, PlanetSpec copy) {
        if (copy != null && planet instanceof CampaignPlanet world && world.getGraphics().getSpec() == copy) {
            world.getGraphics().setSpec(world.getSpec());
        }
    }
}
