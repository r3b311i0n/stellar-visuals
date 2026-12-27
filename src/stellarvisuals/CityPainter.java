package stellarvisuals;

import java.awt.Color;
import java.nio.ByteBuffer;
import java.util.BitSet;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignClockAPI;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.campaign.CampaignPlanet;
import com.fs.starfarer.loading.specs.PlanetSpec;
import lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin;
import org.apache.log4j.Logger;
import org.lwjgl.BufferUtils;
import org.lwjgl.util.vector.Vector3f;

/**
 * Gives the colonies of one star system their city lights: the system the player is in, or the closest one while in hyperspace, so that
 * everything is ready on arrival.
 * <p>
 * The game's own layer for lights at night carries them. Each colony gets one of our empty pictures, which is painted while the game runs.
 * Nothing of it is saved, see PlanetCopy. CityWatch reads how the colonies are doing, CitySlots holds the pictures.
 */
public class CityPainter implements LunaCampaignRenderingPlugin {

    private static final Logger LOG = Global.getLogger(CityPainter.class);

    /** Right before the planets are drawn. */
    private static final CampaignEngineLayers BEFORE_PLANETS = CampaignEngineLayers.TERRAIN_2;
    /** Frames after which colonies are looked at again. */
    private static final int LOOK = 30;
    /** Size that Sindria had when the game's picture of its cities was made. */
    private static final float TRACED = 7f;
    /** At least this many nanoseconds between two paintings of the same world. */
    private static final long PAUSE = 500_000_000L;
    /** Seconds between two pictures of a moving aurora. */
    private static final float REDRAW = 1f / 30f;
    /** Auroras of planets smaller than this on screen, in pixels across, stand still. */
    private static final float SMALLEST = 60f;

    private static ExecutorService painter;

    /** A world whose lights we draw, or whose lights we keep out because nobody lives there any more. */
    private static final class City {
        final String id, surface, glow;
        final Color glowColor;
        final float radius;
        final CityLooks.Look look;
        final CityLooks.Glow kind;
        /** What becomes of the haze of its own. Cleared if it has none. */
        final CityLooks.Sky sky;
        /** Only set and read while a picture is painted. */
        CityPlan plan;
        CityLights.Surface old;
        /** What should be seen now, and what the picture shows. Null before the first picture is done. */
        CityLights.State state, painted;
        /** Whether it is what it will be in the end. */
        boolean settled;
        boolean dark = false, failed = false;
        int slot = -1;
        long paintedAt = 0L;
        PlanetSpec copy;
        /** Whether the planet needs another copy than the one it has. */
        boolean stale = false;
        Color star;

        City(PlanetAPI planet, PlanetSpec own, CityLooks.Glow kind, Color star) {
            id = planet.getId();
            surface = own.getTexture();
            glow = own.getGlowTexture();
            glowColor = own.getGlowColor() != null ? own.getGlowColor() : Color.WHITE;
            radius = planet.getRadius();
            look = CityLooks.of(id, own.getPlanetType(), planet::hasCondition);
            this.kind = kind;
            sky = kind == CityLooks.Glow.HAZE ? look.sky() : CityLooks.Sky.CLEARED;
            this.star = star;
        }

        /** @return false if the planet has changed so much that everything has to begin again */
        boolean fits(PlanetAPI planet, PlanetSpec own) {
            return surface.equals(own.getTexture()) && radius == planet.getRadius() && Objects.equals(glow, own.getGlowTexture());
        }

        boolean traced() {
            return look.traced() && kind == CityLooks.Glow.CITY;
        }

        /** @return whether the picture shows something even without any lights */
        boolean hazy() {
            return sky != CityLooks.Sky.CLEARED;
        }

        boolean hasAurora() {
            return sky == CityLooks.Sky.AURORA;
        }
    }

    private record Memory(CityLights.State state, long when) {}

    /** One that is being painted. @param moving whether its aurora is left out, because AuroraFlow draws it */
    private record Picture(City city, CityLights.State state, int width, boolean moving, FutureTask<ByteBuffer> pixels) {}

    private final EnumSet<CampaignEngineLayers> layers = EnumSet.of(BEFORE_PLANETS);
    private final Map<String, City> cities = new HashMap<>();
    /** How the worlds looked when the player left them, so that fading goes on. */
    private final Map<String, Memory> left = new HashMap<>();
    private final BitSet used = new BitSet(CitySlots.COUNT);
    private LocationAPI here, place;
    private Picture inWork;
    private ByteBuffer paint;
    private long now;
    private float seconds = 0f;
    private int frames = 0;
    private boolean begun = false, broken = false;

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
        LocationAPI location = Global.getSector().getCurrentLocation();
        if (broken || location == null) {
            return;
        }
        try {
            // The setting is read every frame so changes in the settings menu show immediately
            if (!ModSettings.isOn("svfx_cityLights")) {
                leave();
                left.clear();
                here = null;
                CitySlots.emptyAll();
                return;
            }
            boolean first = !begun;
            if (first) {
                begun = true;
                CitySlots.emptyAll();
            }
            if (location != here || frames++ % LOOK == 0) {
                here = location;
                LocationAPI next = location.isHyperspace() ? CityWatch.closest() : location;
                boolean arrival = next != place;
                if (arrival) {
                    leave();
                    place = next;
                    now = clock().getTimestamp();
                }
                if (place != null) { // otherwise far from every colony
                    look(arrival);
                }
            }
            if (place != null) {
                if (first) {
                    long start = System.nanoTime();
                    while (paintNext(true)) { // nobody sees a short wait right after loading
                        finish();
                    }
                    LOG.info("City lights: " + cities.size() + " worlds in " + place.getNameWithTypeIfNebula() + ", painted in " + (System.nanoTime() - start) / 1_000_000 + " ms");
                }
                finish();
                dress();
                paintNext(false);
                if (place == location) {
                    moveAuroras(viewport);
                }
            }
        } catch (RuntimeException | LinkageError e) {
            fail(e);
        }
    }

    private void fail(Throwable e) {
        broken = true;
        LOG.error("Colonies keep the game's own lights until a game is loaded again", e);
        try {
            leave();
        } catch (RuntimeException | LinkageError again) {
            LOG.error("Some colonies may keep the lights they have", again);
        }
    }

    private static CampaignClockAPI clock() {
        return Global.getSector().getClock();
    }

    // ---------------------------------------------------------------- colonies

    /** Looks at every world of the system. @param arrival whether this is the first time */
    private void look(boolean arrival) {
        float days = Math.max(0f, clock().getElapsedDaysSince(now));
        now = clock().getTimestamp();
        Map<String, City> before = new HashMap<>(cities);
        for (PlanetAPI planet : place.getPlanets()) {
            City city = before.remove(planet.getId());
            Memory memory = arrival ? left.remove(planet.getId()) : null;
            CityLights.State goal = CityWatch.state(planet, city != null || memory != null);
            if (goal != null) {
                PlanetSpec own = ((CampaignPlanet) planet).getSpec();
                CityLooks.Glow kind = CityLooks.glowOf(own.getGlowTexture(), own.isUseReverseLightForGlow());
                if (kind != CityLooks.Glow.OTHER) {
                    CityLights.State state = city != null && !city.dark ? CityWatch.step(city.state, goal, days, planet)
                            : memory != null ? CityWatch.step(memory.state, goal, clock().getElapsedDaysSince(memory.when), planet)
                            : arrival || goal.alive() == 0f ? goal : new CityLights.State(goal.size(), 0f, goal.damage()); // a new colony lights up
                    keep(planet, own, kind, city, state, goal);
                    continue;
                }
            }
            if (city != null) {
                drop(planet, city);
            }
        }
        before.values().forEach(gone -> drop(null, gone)); // the planet is no longer there
    }

    private void keep(PlanetAPI planet, PlanetSpec own, CityLooks.Glow kind, City city, CityLights.State state, CityLights.State goal) {
        if (city != null && !city.fits(planet, own)) {
            drop(planet, city);
            city = null;
        }
        if (city == null) {
            city = new City(planet, own, kind, starlight(planet));
        }
        city.state = state;
        city.settled = goal.alive() == 0f ? state.alive() == 0f : state.equals(goal);
        boolean out = state.alive() == 0f && goal.alive() == 0f && !city.hazy();
        if (out && kind != CityLooks.Glow.CITY) {
            drop(planet, city); // the game draws no lights here either
            return;
        }
        if (out != city.dark) {
            city.dark = out;
            city.stale = true; // the planet still has the old copy, so it isn't forgotten yet
            city.painted = null;
            free(city);
        }
        cities.put(city.id, city);
    }

    // ---------------------------------------------------------------- giving and taking back

    /** Every frame, because the game puts its own values back when something about a planet changes, for example its shield. */
    private void dress() {
        for (PlanetAPI planet : place.getPlanets()) {
            City city = cities.get(planet.getId());
            if (city == null || !(planet instanceof CampaignPlanet world) || !city.dark && city.painted == null) {
                continue;
            }
            Color star = starlight(planet);
            if (city.copy == null || city.stale || world.getGraphics().getSpec() != city.copy || !star.equals(city.star)) {
                city.copy = city.dark ? dress(world, null, null) : dress(world, CitySlots.picture(city.slot), CityLooks.light(city.look, star));
                city.star = star;
                city.stale = false;
            }
        }
    }

    /**
     * What the game draws the planet with. Its light source has another colour if it is the point between two stars or a distant companion.
     * Outside the current system, planets only know their light some frames after loading.
     */
    private Color starlight(PlanetAPI planet) {
        Color light = planet.getLightColor();
        if (light == null && place instanceof StarSystemAPI system) {
            light = system.getLightColor();
        }
        return light == null ? Color.WHITE : light;
    }

    /**
     * @param picture null for no lights at all
     * @return the changed copy that the planet is drawn with from now on
     */
    static PlanetSpec dress(CampaignPlanet planet, String picture, Color light) {
        return PlanetCopy.give(planet, copy -> {
            copy.setGlowTexture(picture);
            if (picture != null) {
                copy.setGlowColor(light);
                copy.setUseReverseLightForGlow(true);
                // Only counts in battle. There, the game puts the light for the night side at the wrong place. With the star very far away,
                // the error is too small to see
                Vector3f star = copy.lightPosition;
                copy.lightPosition = new Vector3f(star.x * 1000f, star.y * 1000f, star.z * 1000f);
            }
        });
    }

    /** @param planet null if it is gone */
    private void drop(PlanetAPI planet, City city) {
        cities.remove(city.id);
        PlanetCopy.takeBack(planet, city.copy);
        city.copy = null;
        free(city);
    }

    /** Only after the planet has got another copy, or it would show the lights of the next one. */
    private void free(City city) {
        if (city.slot >= 0) {
            CitySlots.empty(city.slot);
            used.clear(city.slot);
            city.slot = -1;
        }
    }

    private void leave() {
        if (place != null) {
            Map<String, PlanetAPI> planets = new HashMap<>();
            place.getPlanets().forEach(planet -> planets.put(planet.getId(), planet));
            for (City city : cities.values().toArray(new City[0])) {
                if (!city.dark) {
                    left.put(city.id, new Memory(city.state, now));
                }
                drop(planets.get(city.id), city);
            }
            place = null;
        }
    }

    // ---------------------------------------------------------------- moving auroras

    private void moveAuroras(ViewportAPI viewport) {
        if (seconds < REDRAW) {
            return;
        }
        float passed = Math.min(seconds, 0.2f);
        seconds = 0f;
        for (PlanetAPI planet : place.getPlanets()) {
            City city = cities.get(planet.getId());
            if (city != null && city.slot >= 0 && CitySlots.hasAurora(city.slot) && viewport.isNearViewport(planet.getLocation(), planet.getRadius())
                    && viewport.convertWorldWidthToScreenWidth(2f * planet.getRadius()) >= SMALLEST) {
                CitySlots.moveAurora(city.slot, passed);
            }
        }
    }

    // ---------------------------------------------------------------- painting

    /** @return whether the picture shows too little of what should be seen by now */
    private boolean isDue(City city) {
        if (city.dark || city.failed || city.slot < 0 && used.cardinality() >= CitySlots.COUNT) {
            return false;
        }
        if (city.painted == null) {
            return true;
        }
        float change = Math.max(Math.abs(city.state.size() - city.painted.size()) * 2f,
                Math.max(Math.abs(city.state.alive() - city.painted.alive()), Math.abs(city.state.damage() - city.painted.damage())));
        boolean seen = change > 0.04f || change > 0f && city.settled; // nothing moves any more, so the last small step may be made too
        return seen && System.nanoTime() - city.paintedAt > PAUSE;
    }

    /**
     * Starts on the picture that is needed most. The surface is read here, everything else happens beside the game.
     * @param wait whether to paint right away instead
     * @return false if there is nothing to do
     */
    private boolean paintNext(boolean wait) {
        if (inWork != null) {
            return false;
        }
        City next = null;
        for (City city : cities.values()) {
            if (isDue(city) && (next == null || next.painted != null && city.painted == null)) {
                next = city;
            }
        }
        if (next == null) {
            return false;
        }
        City city = next;
        CityLights.Surface ground = city.plan == null && !city.traced() ? CityLights.Surface.read(CitySlots.texture(city.surface)) : null;
        if (city.old == null && (city.traced() || city.sky == CityLooks.Sky.KEPT)) {
            city.old = CityLights.Surface.read(CitySlots.texture(city.glow));
        }
        if (city.plan == null && (city.traced() ? city.old : ground) == null) {
            city.failed = true;
            LOG.warn(city.id + " keeps the game's look, its surface is too small to find places for cities: " + city.surface);
            return true;
        }
        if (city.slot < 0) {
            city.slot = used.nextClearBit(0);
            used.set(city.slot);
        }
        if (paint == null) {
            paint = BufferUtils.createByteBuffer(CityLights.bytes(2048));
        }
        CityLights.State state = city.state;
        Color star = city.star;
        int width = city.radius < 90f || cities.size() > 6 ? 1024 : 2048;
        boolean moving = city.hasAurora() && CitySlots.canMove();
        FutureTask<ByteBuffer> work = new FutureTask<>(() -> paint(city, ground, state, star, width, moving, paint));
        inWork = new Picture(city, state, width, moving, work);
        if (wait) {
            work.run();
            return true;
        }
        if (painter == null) {
            painter = Executors.newSingleThreadExecutor(task -> {
                Thread thread = new Thread(task, "svfx city lights");
                thread.setDaemon(true);
                return thread;
            });
        }
        painter.execute(work);
        return true;
    }

    /** Runs beside the game, so nothing of the game or the graphics card may be used here. */
    private static ByteBuffer paint(City city, CityLights.Surface ground, CityLights.State state, Color star, int width, boolean moving, ByteBuffer paint) {
        if (ground != null) {
            city.plan = new CityPlan(CityLooks.seed(city.id), city.look, ground);
        }
        CityLights lights = new CityLights(city.plan, city.look, state, city.radius, width);
        if (city.traced()) {
            lights.trace(city.old, TRACED, city.glowColor, star);
        } else if (moving) {
            Aurora.table(); // worked out here, so that the game doesn't have to wait for it
        } else if (city.hasAurora()) {
            lights.aurora(city.glowColor, CityLights.AURORA);
        } else if (city.old != null) {
            lights.under(city.old, city.glowColor, star);
        }
        return lights.pixels(paint);
    }

    /** Hands a finished picture to the graphics card. */
    private void finish() {
        if (inWork == null || !inWork.pixels.isDone()) {
            return;
        }
        Picture done = inWork;
        inWork = null;
        ByteBuffer pixels;
        try {
            pixels = done.pixels.get();
        } catch (InterruptedException | ExecutionException e) {
            throw new IllegalStateException("Painting " + done.city.id + " failed", e);
        }
        City city = done.city;
        if (cities.get(city.id) == city && city.slot >= 0) { // otherwise the player has left meanwhile
            if (!done.moving) {
                CitySlots.show(city.slot, done.width, pixels);
            } else if (!CitySlots.showMoving(city.slot, done.width, pixels, city.glowColor, city.look)) {
                city.painted = null;
                return;
            }
            city.painted = done.state;
            city.paintedAt = System.nanoTime();
        }
    }
}
