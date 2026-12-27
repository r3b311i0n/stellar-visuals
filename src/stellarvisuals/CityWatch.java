package stellarvisuals;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.campaign.CampaignPlanet;
import com.fs.starfarer.loading.specs.PlanetSpec;
import org.lwjgl.util.vector.Vector2f;

/**
 * Reads how the colonies are doing, for CityPainter. Only what the game's own lists of planets show as well, so that nothing hidden is given
 * away, and never with a getter that changes saved data.
 */
final class CityWatch {

    /** Units in hyperspace. A fast fleet needs about seven seconds for them. */
    private static final float CLOSE = 3000f;
    /** Days a world needs to go dark or light up, and for one size of growth. */
    private static final float FADE = 4f;
    /** Days for the same while a planet blows up, which takes 25 seconds. */
    private static final float BLOWN_UP = 0.8f;
    /** Share of the districts without light after a bombardment. They come back during the last days of the 30 that the game remembers it. */
    private static final float HIT = 0.55f, REPAIRS = 14f;

    private CityWatch() {
    }

    /** @return the closest system with something to draw, or null */
    static LocationAPI closest() {
        Vector2f fleet = Global.getSector().getPlayerFleet() == null ? null : Global.getSector().getPlayerFleet().getLocation();
        LocationAPI closest = null;
        float least = CLOSE;
        if (fleet != null) {
            for (StarSystemAPI system : Global.getSector().getStarSystems()) {
                float far = Misc.getDistance(fleet, system.getLocation());
                if (far < least && system.getPlanets().stream().anyMatch(planet -> state(planet, false) != null)) {
                    least = far;
                    closest = system;
                }
            }
        }
        return closest;
    }

    /**
     * Reads only what the game's own lists of planets show as well.
     * @param known whether we have seen lights there
     * @return how the world should look once all fading is over, or null if it is none of our business
     */
    static CityLights.State state(PlanetAPI planet, boolean known) {
        if (planet.isStar() || planet.isGasGiant() || !(planet instanceof CampaignPlanet)) {
            return null;
        }
        MarketAPI market = planet.getMarket();
        if (market == null || market.isPlanetConditionMarketOnly()) {
            // Ruins say nothing: living colonies have them too, and elsewhere they are for the player to find
            boolean fallen = known || market != null && isLit(planet) && market.getMemoryWithoutUpdate().getBoolean("$wasCivilized");
            return fallen ? new CityLights.State(3f, 0f, 0f) : null;
        }
        if (market.isHidden() || market.getSize() < 1 || market.getSurveyLevel() == MarketAPI.SurveyLevel.NONE) {
            return null;
        }
        float size = market.getSize();
        // Other colonies never grow, but the number behind this rises anyway
        if (market.isPlayerOwned() && size < Misc.MAX_COLONY_SIZE) {
            size += Math.max(0f, Math.min(1f, Misc.getMarketSizeProgress(market)));
        }
        return new CityLights.State(size, 1f, HIT * Math.min(1f, daysOfRepair(market.getMemoryWithoutUpdate()) / REPAIRS));
    }

    /** @return whether the game would draw lights there without a colony, or a haze that we had replaced */
    private static boolean isLit(PlanetAPI planet) {
        PlanetSpec own = ((CampaignPlanet) planet).getSpec();
        CityLooks.Glow kind = CityLooks.glowOf(own.getGlowTexture(), own.isUseReverseLightForGlow());
        return kind == CityLooks.Glow.CITY || kind == CityLooks.Glow.HAZE && CityLooks.skyOf(planet.getId()) == CityLooks.Sky.AURORA;
    }

    /** The mark itself has no end. It goes away with the last of the entries it needs, one for each attacker.
     *  @return whole days, or the picture would be painted again all the time */
    private static float daysOfRepair(MemoryAPI memory) {
        float days = 0f;
        if (memory.getBoolean(MemFlags.RECENTLY_BOMBARDED)) {
            for (String attacker : memory.getRequired(MemFlags.RECENTLY_BOMBARDED)) {
                days = Math.max(days, memory.getExpire(attacker));
            }
        }
        return (float) Math.ceil(days);
    }

    /** Everything moves slowly towards what it should be, city by city. */
    static CityLights.State step(CityLights.State is, CityLights.State goal, float days, PlanetAPI planet) {
        boolean falls = goal.alive() == 0f;
        float fade = falls && planet.hasTag(Tags.NON_CLICKABLE) ? BLOWN_UP : FADE;
        return new CityLights.State(falls ? is.size() : toward(is.size(), goal.size(), days / FADE), toward(is.alive(), goal.alive(), days / fade),
                falls ? is.damage() : toward(is.damage(), goal.damage(), days * 2f));
    }

    private static float toward(float is, float goal, float step) {
        return is < goal ? Math.min(goal, is + step) : Math.max(goal, is - step);
    }
}
