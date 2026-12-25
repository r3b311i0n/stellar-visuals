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
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.campaign.CampaignPlanet;
import com.fs.starfarer.loading.specs.PlanetSpec;
import lunalib.lunaSettings.LunaSettings;
import lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin;
import org.apache.log4j.Logger;
import org.dark.shaders.util.ShaderLib;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GLContext;
import org.lwjgl.util.vector.Vector2f;
import org.lwjgl.util.vector.Vector3f;

/**
 * Gives the colonies of one star system their city lights: the system the player is in, or the closest one while in hyperspace, so that
 * everything is ready on arrival.
 * <p>
 * The game's own layer for lights at night carries them. Each colony gets one of our empty pictures, which is painted while the game runs.
 * As with the giants (see GiantPainter), only the drawing object of a planet gets a changed copy of its values, which is never saved.
 */
public class CityPainter implements LunaCampaignRenderingPlugin {

    private static final Logger LOG = Global.getLogger(CityPainter.class);

    /** Right before the planets are drawn. */
    private static final CampaignEngineLayers BEFORE_PLANETS = CampaignEngineLayers.TERRAIN_2;
    /** Number of empty pictures, one per colony. No system of the game has more than 5. */
    static final int SLOTS = 16;
    /** Frames after which colonies are looked at again. */
    private static final int LOOK = 30;
    /** Units in hyperspace. A fast fleet needs about seven seconds for them. */
    private static final float CLOSE = 3000f;
    /** Days a world needs to go dark or light up, and for one size of growth. */
    private static final float FADE = 4f;
    /** Days for the same while a planet blows up, which takes 25 seconds. */
    private static final float BLOWN_UP = 0.8f;
    /** Share of the districts without light after a bombardment. They come back during the last days of the 30 that the game remembers it. */
    private static final float HIT = 0.55f, REPAIRS = 14f;
    /** Size that Sindria had when the game's picture of its cities was made. */
    private static final float TRACED = 7f;
    /** At least this many nanoseconds between two paintings of the same world. */
    private static final long PAUSE = 500_000_000L;
    /** Seconds between two pictures of a moving aurora. */
    private static final float REDRAW = 1f / 30f;
    /** Auroras of planets smaller than this on screen, in pixels across, stand still. */
    private static final float SMALLEST = 60f;

    // Static, because the pictures outlive the game that is loaded
    private static final boolean[] FILLED = new boolean[SLOTS];
    private static final AuroraFlow[] AURORAS = new AuroraFlow[SLOTS];
    private static int program = -1;
    private static boolean cantMove = false;
    private static ExecutorService painter;

    /** A world whose lights we draw, or whose lights we keep out because nobody lives there any more. */
    private static final class City {
        final String id, surface, glow;
        final Color glowColor;
        final float radius;
        final CityLooks.Look look;
        final CityLooks.Glow kind;
        /** Only set and read while a picture is painted. */
        CityPlan plan;
        CityLights.Surface old;
        /** What should be seen now, and what the picture shows. Null before the first picture is done. */
        CityLights.State state, painted;
        /** What it will be in the end. */
        CityLights.State settled;
        boolean dark = false, failed = false;
        int slot = -1;
        long paintedAt = 0L;
        PlanetSpec copy;
        /** Whether the planet needs another copy than the one it has. */
        boolean stale = false;
        Color star;

        City(PlanetAPI planet, PlanetSpec own, CityLooks.Glow kind, CityLights.State state, Color star) {
            id = planet.getId();
            surface = own.getTexture();
            glow = own.getGlowTexture();
            glowColor = own.getGlowColor() != null ? own.getGlowColor() : Color.WHITE;
            radius = planet.getRadius();
            look = CityLooks.of(id, own.getPlanetType(), planet::hasCondition);
            this.kind = kind;
            this.state = state;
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
            return kind == CityLooks.Glow.HAZE && look.sky() != CityLooks.Sky.CLEARED;
        }

        boolean hasAurora() {
            return kind == CityLooks.Glow.HAZE && look.sky() == CityLooks.Sky.AURORA;
        }
    }

    private record Memory(CityLights.State state, long when) {}

    /** One that is being painted. @param moving whether its aurora is left out, because AuroraFlow draws it */
    private record Picture(City city, CityLights.State state, int width, boolean moving, FutureTask<ByteBuffer> pixels) {}

    private final EnumSet<CampaignEngineLayers> layers = EnumSet.of(BEFORE_PLANETS);
    private final Map<String, City> cities = new HashMap<>();
    /** How the worlds looked when the player left them, so that fading goes on. */
    private final Map<String, Memory> left = new HashMap<>();
    private final BitSet used = new BitSet(SLOTS);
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
            if (Boolean.FALSE.equals(LunaSettings.getBoolean(StellarVisualsPlugin.MOD_ID, "svfx_cityLights"))) {
                leave();
                left.clear();
                here = null;
                emptyAll();
                return;
            }
            boolean first = !begun;
            if (first) {
                begun = true;
                emptyAll();
            }
            if (location != here || frames++ % LOOK == 0) {
                here = location;
                LocationAPI next = location.isHyperspace() ? closest() : location;
                if (next != place) {
                    leave();
                    place = next;
                    now = clock().getTimestamp();
                    if (place != null) { // far from every colony
                        look(true);
                    }
                } else if (place != null) {
                    look(false);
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

    /** @return the closest system with something to draw, or null */
    private static LocationAPI closest() {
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
    private static CityLights.State state(PlanetAPI planet, boolean known) {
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

    /** Looks at every world of the system. @param arrival whether this is the first time */
    private void look(boolean arrival) {
        float days = Math.max(0f, clock().getElapsedDaysSince(now));
        now = clock().getTimestamp();
        Map<String, City> before = new HashMap<>(cities);
        for (PlanetAPI planet : place.getPlanets()) {
            City city = before.remove(planet.getId());
            Memory memory = arrival ? left.remove(planet.getId()) : null;
            CityLights.State goal = state(planet, city != null || memory != null);
            if (goal != null) {
                PlanetSpec own = ((CampaignPlanet) planet).getSpec();
                CityLooks.Glow kind = CityLooks.glowOf(own.getGlowTexture(), own.isUseReverseLightForGlow());
                if (kind != CityLooks.Glow.OTHER) {
                    CityLights.State state = city != null && !city.dark ? step(city.state, goal, days, planet)
                            : memory != null ? step(memory.state, goal, clock().getElapsedDaysSince(memory.when), planet)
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
            city = new City(planet, own, kind, state, starlight(planet));
        }
        city.state = state;
        city.settled = goal.alive() == 0f ? new CityLights.State(state.size(), 0f, state.damage()) : goal;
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

    /** Everything moves slowly towards what it should be, city by city. */
    private static CityLights.State step(CityLights.State is, CityLights.State goal, float days, PlanetAPI planet) {
        boolean falls = goal.alive() == 0f;
        float fade = falls && planet.hasTag(Tags.NON_CLICKABLE) ? BLOWN_UP : FADE;
        return new CityLights.State(falls ? is.size() : toward(is.size(), goal.size(), days / FADE), toward(is.alive(), goal.alive(), days / fade),
                falls ? is.damage() : toward(is.damage(), goal.damage(), days * 2f));
    }

    private static float toward(float is, float goal, float step) {
        return is < goal ? Math.min(goal, is + step) : Math.max(goal, is - step);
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
                city.copy = city.dark ? dress(world, null, null) : dress(world, picture(city.slot), CityLooks.light(city.look, star));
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
        // Has to come first: without values of its own, the planet would copy ours the next time somebody asks, and save them
        PlanetSpec own = planet.getSpec();
        PlanetSpec copy = own.clone();
        copy.setGlowTexture(picture);
        if (picture != null) {
            copy.setGlowColor(light);
            copy.setUseReverseLightForGlow(true);
            // Only counts in battle. There, the game puts the light for the night side at the wrong place. With the star very far away, the
            // error is too small to see
            copy.lightPosition = new Vector3f(own.lightPosition.x * 1000f, own.lightPosition.y * 1000f, own.lightPosition.z * 1000f);
        }
        planet.getGraphics().setSpec(copy);
        return copy;
    }

    /** @param planet null if it is gone */
    private void drop(PlanetAPI planet, City city) {
        cities.remove(city.id);
        if (city.copy != null && planet instanceof CampaignPlanet world && world.getGraphics().getSpec() == city.copy) {
            world.getGraphics().setSpec(world.getSpec());
        }
        city.copy = null;
        free(city);
    }

    /** Only after the planet has got another copy, or it would show the lights of the next one. */
    private void free(City city) {
        if (city.slot >= 0) {
            empty(city.slot);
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
            if (city != null && city.slot >= 0 && AURORAS[city.slot] != null && viewport.isNearViewport(planet.getLocation(), planet.getRadius())
                    && viewport.convertWorldWidthToScreenWidth(2f * planet.getRadius()) >= SMALLEST) {
                AURORAS[city.slot].draw(passed);
            }
        }
    }

    private static boolean canMove() {
        if (cantMove || !ShaderLib.areShadersAllowed()) {
            return false;
        }
        if (program < 0) {
            program = GLContext.getCapabilities().OpenGL30 ? ShaderFiles.load("svfx_giant.vert", null, "svfx_aurora.frag") : 0;
        }
        return program != 0;
    }

    /** @return false if this computer can't do it, then a still aurora has to be painted instead */
    private static boolean move(City city, int width, ByteBuffer pixels) {
        try {
            if (AURORAS[city.slot] != null) {
                AURORAS[city.slot].setLights(width, pixels);
            } else {
                AURORAS[city.slot] = new AuroraFlow(program, texture(picture(city.slot)), width, pixels, city.glowColor, city.look, (float) Math.random() * Aurora.LOOP);
            }
            return true;
        } catch (IllegalStateException e) {
            LOG.warn("Auroras stand still", e);
            cantMove = true;
            stop(city.slot);
            return false;
        }
    }

    private static void stop(int slot) {
        if (AURORAS[slot] != null) {
            AURORAS[slot].end();
            AURORAS[slot] = null;
        }
    }

    // ---------------------------------------------------------------- painting

    private static String picture(int slot) {
        return "graphics/svfx/cities/svfx_city_" + (slot < 9 ? "0" : "") + (slot + 1) + ".png";
    }

    private static int texture(String picture) {
        SpriteAPI sprite = Global.getSettings().getSprite(picture);
        return sprite == null ? 0 : sprite.getTextureId();
    }

    /** Also those of a game that was loaded before. Costs nothing if they are empty already. */
    private static void emptyAll() {
        for (int slot = 0; slot < SLOTS; slot++) {
            empty(slot);
        }
    }

    private static void empty(int slot) {
        stop(slot);
        if (FILLED[slot]) {
            ByteBuffer black = BufferUtils.createByteBuffer(16);
            for (int i = 0; i < 4; i++) {
                black.putInt(0xff000000); // little-endian: opaque black
            }
            CityLights.upload(texture(picture(slot)), 2, black.flip());
            FILLED[slot] = false;
        }
    }

    /** @return whether the picture shows too little of what should be seen by now */
    private boolean isDue(City city) {
        if (city.dark || city.failed || city.slot < 0 && used.cardinality() >= SLOTS) {
            return false;
        }
        if (city.painted == null) {
            return true;
        }
        float change = Math.max(Math.abs(city.state.size() - city.painted.size()) * 2f,
                Math.max(Math.abs(city.state.alive() - city.painted.alive()), Math.abs(city.state.damage() - city.painted.damage())));
        boolean settled = city.state.equals(city.settled); // nothing moves any more, so the last small step may be made too
        return (change > 0.04f || change > 0f && settled) && System.nanoTime() - city.paintedAt > PAUSE;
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
        CityLights.Surface ground = city.plan == null && !city.traced() ? CityLights.Surface.read(texture(city.surface)) : null;
        if (city.old == null && (city.traced() || city.kind == CityLooks.Glow.HAZE && city.look.sky() == CityLooks.Sky.KEPT)) {
            city.old = CityLights.Surface.read(texture(city.glow));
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
        boolean moving = city.hasAurora() && canMove();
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
            FILLED[city.slot] = true;
            if (!done.moving) {
                stop(city.slot);
                CityLights.upload(texture(picture(city.slot)), done.width, pixels);
            } else if (!move(city, done.width, pixels)) {
                city.painted = null;
                return;
            }
            city.painted = done.state;
            city.paintedAt = System.nanoTime();
        }
    }
}
