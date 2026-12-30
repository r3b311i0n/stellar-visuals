package stellarvisuals;

import java.awt.Color;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CampaignTerrainAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.terrain.StarCoronaTerrainPlugin;
import lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin;
import org.apache.log4j.Logger;
import org.dark.shaders.util.ShaderLib;
import org.lwjgl.util.vector.Vector2f;

/**
 * Lets comets pass through some star systems, as a part of the background. Whether a system has one, and where it is on which day, only follows
 * from the star and the date, so nothing is saved. The console command svfx_comet makes one appear, until a game is loaded again.
 */
public class CometRenderer implements LunaCampaignRenderingPlugin {

    private static final Logger LOG = Global.getLogger(CometRenderer.class);

    /** Only the sky is on the screen. The clouds of nebulas come on the next layer. They show where fleets are hidden, so nothing may cover them. */
    private static final CampaignEngineLayers LAYER = CampaignEngineLayers.TERRAIN_1;
    /** The game's clock counts milliseconds. */
    private static final double DAY = 24 * 60 * 60 * 1000;
    /** How many of 100 systems show a comet at any moment, if the setting is missing. Off: the user found that they still look odd in the game. */
    private static final float USUAL = 0f;
    /** The share of systems that can have one at all, in the sector that the game makes, see check_comets.py. */
    static final float SUITABLE = 0.78f;
    /** Too faint to light up a comet. */
    private static final String BROWN_DWARF = "star_browndwarf";
    /** How far the command keeps a comet from the fleet, and from the star at most. */
    private static final float BESIDE = 250f, SUMMONED = 7000f;

    private static final LazyShader<Comet> COMET = new LazyShader<>(() -> ShaderFiles.load("svfx_flare.vert", "svfx_common.frag", "svfx_comet.frag"), Comet::new);

    /** @param middle what it goes around: a star, or the point that several stars go around */
    record Found(LocationAPI location, SectorEntityToken middle, Comet.Orbit orbit) {}

    /** @param done whether it could do what it was told. @param text for the player */
    record Answer(boolean done, String text) {}

    private final EnumSet<CampaignEngineLayers> layers = EnumSet.of(LAYER);
    private double time = 0;
    private boolean broken = false, drawn = true;
    private LocationAPI known;
    private float chance = 0f;
    /** Of the known location with this chance, or null. */
    private Found natural;
    /** From the console command, or null. */
    private Found summoned;

    @Override
    public boolean isExpired() {
        return false;
    }

    /** Several times per frame while the player speeds up the campaign. The gas keeps its usual speed then, as in StripRenderer. */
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
        if (broken || layer != LAYER) {
            return;
        }
        try {
            draw(viewport);
        } catch (RuntimeException | LinkageError e) {
            broken = true;
            LOG.error("No comets until a game is loaded again", e);
        }
    }

    private void draw(ViewportAPI viewport) {
        LocationAPI location = Global.getSector().getCurrentLocation();
        if (location == null || location.isHyperspace() || !ShaderLib.areShadersAllowed()) {
            return;
        }
        // The setting is read every frame so changes in the settings menu show immediately
        float wanted = ModSettings.strength("svfx_cometChance", USUAL);
        if (known != location || chance != wanted) {
            known = location;
            chance = wanted;
            natural = find(location, wanted);
            if (natural != null) {
                LOG.info(String.format("Comet in %s: strength %.2f, goes around in %.0f days", location.getName(), Comet.place(natural.orbit, today())[2], natural.orbit.days()));
            }
        }
        Found comet = summoned != null && summoned.location == location ? summoned : natural;
        if (comet == null) {
            return;
        }
        double day = today();
        float[] at = Comet.place(comet.orbit, day);
        Vector2f middle = comet.middle.getLocation();
        if (at[2] > 0f && viewport.getAlphaMult() > 0f && viewport.isNearViewport(new Vector2f(middle.x + at[0], middle.y + at[1]), comet.orbit.size()) && COMET.get() != null) {
            COMET.get().draw(comet.orbit, middle.x, middle.y, day, time, viewport.getAlphaMult());
        }
    }

    private static double today() {
        return Global.getSector().getClock().getTimestamp() / DAY;
    }

    /** @param chance how many of 100 systems show one at any moment. @return the comet that belongs to a system, or null. Always the same one */
    static Found find(LocationAPI location, float chance) {
        if (chance <= 0f || location.hasTag(Tags.SYSTEM_ABYSSAL) || location.hasTag(Tags.THEME_HIDDEN)) {
            return null;
        }
        List<PlanetAPI> stars = stars(location);
        for (PlanetAPI star : stars) {
            if (!StarLooks.isNormal(star) || BROWN_DWARF.equals(star.getSpec().getPlanetType())) {
                return null;
            }
        }
        SectorEntityToken middle = middle(location, stars);
        if (middle == null) {
            return null;
        }
        float zone = zone(location, stars, middle), edge = 0f;
        if (stars.size() > 1 && zone * Comet.ROOM > Comet.LARGEST) { // it has to stay outside of all of them
            return null;
        }
        for (PlanetAPI planet : location.getPlanets()) {
            if (!planet.isStar()) {
                edge = Math.max(edge, far(planet, middle) + planet.getRadius());
            }
        }
        PlanetAPI star = largest(stars);
        Comet.Orbit orbit = Comet.find(star.getId(), zone, edge, star.getSpec().getCoronaColor(), Math.min(1f, chance / 100f / SUITABLE));
        return orbit == null ? null : new Found(location, middle, orbit);
    }

    private static List<PlanetAPI> stars(LocationAPI location) {
        List<PlanetAPI> stars = new ArrayList<>();
        for (PlanetAPI planet : location.getPlanets()) {
            if (planet.isStar()) {
                stars.add(planet);
            }
        }
        return stars;
    }

    /** @return the star, the point that several go around, or null if there is none */
    private static SectorEntityToken middle(LocationAPI location, List<PlanetAPI> stars) {
        return stars.size() == 1 ? stars.get(0) : !stars.isEmpty() && location instanceof StarSystemAPI system ? system.getCenter() : null;
    }

    private static PlanetAPI largest(List<PlanetAPI> stars) {
        PlanetAPI largest = stars.get(0);
        for (PlanetAPI star : stars) {
            if (star.getRadius() > largest.getRadius() || star.getRadius() == largest.getRadius() && star.getId().compareTo(largest.getId()) < 0) {
                largest = star;
            }
        }
        return largest;
    }

    /** How far from the middle these stars harm fleets, wherever they are on their way around it. */
    private static float zone(LocationAPI location, List<PlanetAPI> stars, SectorEntityToken middle) {
        float zone = 0f;
        for (PlanetAPI star : stars) {
            zone = Math.max(zone, far(star, middle) + corona(location, star));
        }
        return zone;
    }

    /** How far from its middle a star harms fleets, without flares and the beams of pulsars. */
    private static float corona(LocationAPI location, PlanetAPI star) {
        float end = star.getRadius();
        for (CampaignTerrainAPI terrain : location.getTerrainCopy()) {
            if (terrain.getPlugin() instanceof StarCoronaTerrainPlugin corona && corona.getParams() != null && corona.getParams().relatedEntity == star) {
                end = Math.max(end, corona.getAuroraOuterRadius());
            }
        }
        return end;
    }

    /** The largest distance that a planet, moon or star can have from the middle. It must not depend on where it is today, or comets would change. */
    private static float far(SectorEntityToken entity, SectorEntityToken middle) {
        float far = 0f;
        for (int i = 0; i < 6 && entity != null && entity != middle; i++) {
            if (entity.getOrbit() == null || entity.getOrbitFocus() == null) {
                return far + Vector2f.sub(entity.getLocation(), middle.getLocation(), null).length();
            }
            far += entity.getCircularOrbitRadius();
            entity = entity.getOrbitFocus();
        }
        return far;
    }

    /** For the console command: lets a comet pass close to the player's fleet, around any kind of star. */
    Answer summon() {
        CampaignFleetAPI fleet = Global.getSector().getPlayerFleet();
        LocationAPI location = fleet == null ? null : fleet.getContainingLocation();
        if (location == null || location.isHyperspace()) {
            return new Answer(false, "Comets need a star. Enter a star system first.");
        }
        List<PlanetAPI> stars = stars(location);
        stars.removeIf(star -> star.getSpec().isNebulaCenter());
        if (stars.isEmpty()) {
            return new Answer(false, "Comets need a star, and there is none here.");
        }
        if (!ShaderLib.areShadersAllowed()) {
            return new Answer(false, "Comets need shaders, which are switched off in GraphicsLib.");
        }
        if (broken) {
            return new Answer(false, "Comets are off because of an error, see starsector.log. Loading a game switches them on again.");
        }
        SectorEntityToken middle = middle(location, stars);
        float zone = middle == null ? 0f : zone(location, stars, middle);
        if (middle == null || zone * Comet.ROOM > SUMMONED) { // far apart: only around the closest one
            stars.sort((a, b) -> Float.compare(distance(a, fleet) - a.getRadius(), distance(b, fleet) - b.getRadius()));
            middle = stars.get(0);
            zone = zone(location, List.of(stars.get(0)), middle);
        }
        float x = fleet.getLocation().x - middle.getLocation().x, y = fleet.getLocation().y - middle.getLocation().y, far = (float) Math.hypot(x, y);
        // It goes clockwise, so it comes from this side and passes between the fleet and the star
        float closest = Math.max(Comet.ROOM * zone, Math.min(SUMMONED, far - BESIDE)), direction = (float) Math.atan2(y, x) + BESIDE / closest;
        PlanetAPI star = largest(stars);
        Color light = middle instanceof PlanetAPI one ? one.getSpec().getCoronaColor() : star.getSpec().getCoronaColor();
        double day = today();
        summoned = new Found(location, middle, Comet.passing(closest, direction, day, light, StarLooks.seed(star.getId())));
        float[] at = Comet.place(summoned.orbit, day);
        double away = Math.hypot(at[0] - x, at[1] - y);
        return new Answer(true, String.format("A comet passes %.0f units from your fleet%s. It stays until you load a game or enter: svfx_comet off", away,
                away < 3 * BESIDE ? "" : closest > far ? ", farther out, because it keeps away from the corona" : ", closer to the star"));
    }

    private static float distance(SectorEntityToken a, SectorEntityToken b) {
        return Vector2f.sub(a.getLocation(), b.getLocation(), null).length();
    }

    /** For the console command: takes the comet of the command away again. */
    Answer dismiss() {
        boolean there = summoned != null;
        summoned = null;
        return new Answer(there, there ? "The comet is gone." : "There is no comet from this command.");
    }
}
