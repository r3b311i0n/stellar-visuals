package stellarvisuals;

import java.awt.Color;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.ModSpecAPI;
import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.EngineSlotAPI;
import com.fs.starfarer.api.combat.FighterWingAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipEngineControllerAPI;
import com.fs.starfarer.api.combat.ShipEngineControllerAPI.ShipEngineAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.ShipSystemSpecAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.combat.listeners.ShipRenderListener;
import com.fs.starfarer.api.impl.campaign.ids.HullMods;
import com.fs.starfarer.api.util.ColorShifterAPI;
import com.fs.starfarer.loading.specs.EngineSlot;
import org.apache.log4j.Logger;
import org.json.JSONException;
import org.lwjgl.util.vector.Vector2f;

/**
 * Draws the engine flames of ships and fighters instead of the game.
 *
 * While the game draws a ship, it calls us between the hull and the engines. We switch off the game's flames of that ship
 * there and draw ours in the same place. When all ships are drawn, the flames are switched on again. Menus draw ships too
 * and also call us, so outside of these two layers nothing happens.
 */
final class ShipFlames extends BaseCombatLayeredRenderingPlugin implements ShipRenderListener {

    private static final Logger LOG = Global.getLogger(ShipFlames.class);

    /** The layers before and after those of ships. */
    private static final CombatEngineLayers BEFORE = CombatEngineLayers.BELOW_SHIPS_LAYER;
    private static final CombatEngineLayers AFTER = CombatEngineLayers.BELOW_INDICATORS_LAYER;

    /** The normal engine styles of the game. All others come from mods, except these that look different on purpose. */
    private static final Set<String> STYLES = Set.of("LOW_TECH", "MIDLINE", "HIGH_TECH", "COBRA_BOMBER", "ONSLAUGHT_MKI");
    private static final Set<String> ALIEN_STYLES = Set.of("OMEGA", "THREAT", "DWELLER", "ATTACK_SWARM");

    /**
     * Hullmods that tint flames in every frame, but often with a strength of 0 (Dassault-Mikoyan, Arma Armatura). Nothing tells us the
     * strength, so ours would always show the full tint.
     */
    private static final Set<String> TINTING_HULLMODS = Set.of("istl_bbassault", "armaa_bellatorFormationDrive");

    /** How far all engines fan out unless a script changes it, in degrees. */
    private static final float SPREAD = 90f;

    /** Scripts make the glow this small to hide an engine. */
    private static final float NO_GLOW = 0.05f;
    /** Mods make it larger than this if it is the light that counts, not the flame. The game's largest is 3.5. */
    private static final float LAMP = 5f;

    private final CombatEngineAPI engine;
    private final float strength;
    private final boolean largeShips, fighters, modded;
    private final Random random = new Random();
    private final Map<ShipAPI, Engines> ships = new IdentityHashMap<>();
    private final List<ShipAPI> hidden = new ArrayList<>();
    /** By hull ID: whether a mod made it out of a ship of the game. */
    private final Map<String, Boolean> moddedSkins = new HashMap<>();
    private final FlameBatch batch = new FlameBatch();
    private final FlameShape shape = new FlameShape();
    private final int noise = FlameShader.noise();
    private int program = 0;
    /** The game is drawing its ships, and ours can be used. */
    private boolean open = false;
    private int replaced = 0, left = 0, late = 0;
    private boolean broken = false;

    /** The engines of one ship. */
    private static final class Engines {
        final ShipEngineAPI[] engines;
        final EngineSlotAPI[] slots;
        final float[] seeds, angles;
        final FlameShape.Kind kind;
        final FighterThrust thrust = new FighterThrust();
        final FlameTint tint;
        /** null if the ship keeps the game's flames. */
        FlameState state;

        Engines(ShipAPI ship, Random random) {
            kind = ship.isFighter() ? FlameShape.Kind.FIGHTER : FlameShape.Kind.SHIP;
            tint = new FlameTint(ship.getVariant().hasHullMod(HullMods.SAFETYOVERRIDES));
            engines = ship.getEngineController().getShipEngines().toArray(new ShipEngineAPI[0]);
            slots = new EngineSlotAPI[engines.length];
            seeds = new float[engines.length];
            angles = new float[engines.length];
            for (int i = 0; i < engines.length; i++) {
                slots[i] = engines[i].getEngineSlot();
                seeds[i] = random.nextFloat();
                angles[i] = slots[i].getAngle();
            }
        }

        /**
         * Whether a script swivels these engines. The game never does. Such scripts also set how long each flame is, and nothing
         * tells us that.
         */
        boolean areScripted() {
            for (int i = 0; i < slots.length; i++) {
                if (slots[i].getAngle() != angles[i] || hasOwnSpread(slots[i])) {
                    return true;
                }
            }
            return false;
        }

        private static boolean hasOwnSpread(EngineSlotAPI each) {
            try {
                return !spreadUnknown && each instanceof EngineSlot slot && slot.getMaxSpread() != SPREAD;
            } catch (LinkageError e) {
                spreadUnknown = true; // the game's own class has changed. Hardly any script does this
                return false;
            }
        }
    }

    private static boolean spreadUnknown;

    /** @param modded for ships and fighters of other mods. The two before are only for the game's own */
    ShipFlames(CombatEngineAPI engine, boolean largeShips, boolean fighters, boolean modded, float strength) {
        this.engine = engine;
        this.largeShips = largeShips;
        this.fighters = fighters;
        this.modded = modded;
        this.strength = strength;
    }

    /** The game can only hide all flames of a ship together, so we have to know every one of its engines. */
    private boolean canDraw(ShipAPI ship, Engines all) {
        ShipHullSpecAPI hull = ship.getHullSpec();
        // Flames below the hull are drawn before the game calls us
        if (all.engines.length == 0 || hull.getHints().contains(ShipHullSpecAPI.ShipTypeHints.RENDER_ENGINES_BELOW_HULL)) {
            return false;
        }
        for (String tag : BlastWatch.ALIEN) {
            if (hull.hasTag(tag)) {
                return false;
            }
        }
        boolean ownStyles = false;
        for (ShipEngineAPI engine : all.engines) {
            String style = engine.getStyleId();
            if (style == null || ALIEN_STYLES.contains(style)) {
                return false;
            }
            ownStyles |= !STYLES.contains(style);
        }
        for (String hullmod : TINTING_HULLMODS) {
            if (ship.getVariant().hasHullMod(hullmod)) {
                return false;
            }
        }
        boolean wantedOwn = ship.isFighter() ? fighters : largeShips;
        boolean steers = hasEngineToSteer(all.slots);
        // Finding out who made a ship can take a while, so only ask if it matters
        if (ownStyles || (steers || modded != wantedOwn) && isFromMod(hull)) {
            if (!modded || steers) {
                return false;
            }
        } else if (!wantedOwn) {
            return false;
        }
        try {
            return !ownStyles || !hasOwnLook(all.slots) && !isLamp(all.slots);
        } catch (LinkageError e) {
            return false; // the game's own class has changed, so we can't tell
        }
    }

    /**
     * Whether an engine points forward or sideways. Many scripts of mods light such engines one by one, whichever pushes the right
     * way. Nothing tells us which, and ours would all burn at once.
     */
    private static boolean hasEngineToSteer(EngineSlotAPI[] slots) {
        for (EngineSlotAPI slot : slots) {
            if (Math.cos(Math.toRadians(slot.getAngle())) > -0.01) {
                return true;
            }
        }
        return false;
    }

    /** Skins have the source of the ship they were made from. So for a mod's skin of a ship of the game, look who has its file. */
    private boolean isFromMod(ShipHullSpecAPI hull) {
        if (hull.getSourceMod() != null) {
            return true;
        }
        String file = hull.getShipFilePath();
        return file != null && file.endsWith(".skin")
                && moddedSkins.computeIfAbsent(hull.getHullId(), id -> isInMod(file.replace('\\', '/')));
    }

    /** @param file with slashes. On Windows the game's own paths have backslashes, but it refuses to load those */
    private static boolean isInMod(String file) {
        for (ModSpecAPI mod : Global.getSettings().getModManager().getEnabledModsCopy()) {
            try {
                Global.getSettings().loadText(file, mod.getId());
                return true;
            } catch (IOException | JSONException | RuntimeException e) {
                // not in this one
            }
        }
        return false;
    }

    /**
     * Whether an engine style changes more than the colour of the flame, such as its picture. The API doesn't show that.
     *
     * @throws LinkageError if the game's own class has changed
     */
    static boolean hasOwnLook(EngineSlotAPI[] slots) {
        for (EngineSlotAPI each : slots) {
            if (each instanceof EngineSlot slot && (isSet(slot.getGlowTexture()) || isSet(slot.getOutlineTexture())
                    || slot.isOmegaMode() || !slot.isWithSpread())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isLamp(EngineSlotAPI[] slots) {
        for (EngineSlotAPI slot : slots) {
            if (slot.getGlowSizeMult() > LAMP) {
                return true;
            }
        }
        return false;
    }

    private static boolean isSet(String picture) {
        return picture != null && !picture.isEmpty();
    }

    @Override
    public EnumSet<CombatEngineLayers> getActiveLayers() {
        return EnumSet.of(BEFORE, AFTER);
    }

    @Override
    public float getRenderRadius() {
        return 1e7f; // always on screen
    }

    // Not called while the game is paused.
    @Override
    public void advance(float amount) {
        if (!broken) {
            try {
                // Also those the game doesn't draw now. A ship that flies into view may have been at full thrust for long
                for (ShipAPI ship : engine.getShips()) {
                    if (!ship.isHulk()) {
                        engines(ship);
                    }
                }
                for (Iterator<Map.Entry<ShipAPI, Engines>> it = ships.entrySet().iterator(); it.hasNext(); ) {
                    Map.Entry<ShipAPI, Engines> entry = it.next();
                    ShipAPI ship = entry.getKey();
                    if (ship.isHulk() || ship.wasRemoved()) {
                        it.remove();
                    } else if (entry.getValue().state != null && entry.getValue().areScripted()) {
                        entry.getValue().state = null;
                        replaced--;
                        left++;
                    } else if (entry.getValue().state != null) {
                        advance(ship, entry.getValue(), amount * ship.getMutableStats().getTimeMult().getModifiedValue());
                    }
                }
            } catch (RuntimeException | LinkageError e) {
                giveUp(e);
            }
        }
    }

    private Engines engines(ShipAPI ship) {
        Engines engines = ships.get(ship);
        if (engines == null) {
            engines = new Engines(ship, random);
            ships.put(ship, engines);
            if (canDraw(ship, engines)) {
                engines.state = new FlameState(engines.engines.length, random.nextFloat() * 100f);
                replaced++;
            } else {
                left++;
            }
        }
        return engines;
    }

    private static void advance(ShipAPI ship, Engines engines, float seconds) {
        ShipEngineControllerAPI controls = ship.getEngineController();
        boolean forward = controls.isAccelerating();
        // Stations only turn. The game shows that as braking
        boolean brakes = controls.isStrafingLeft() || controls.isStrafingRight() || controls.isAcceleratingBackwards()
                || controls.isDecelerating() || forward && ship.isStation();
        if (engines.kind == FlameShape.Kind.FIGHTER) {
            engines.thrust.advance(seconds, ship.getFacing(), ship.getVelocity().x, ship.getVelocity().y,
                    controls.getMaxSpeedWithoutBoost());
            if (ship.getWing() != null && ship.getWing().isReturning(ship)) {
                forward = isPushedHome(ship);
                brakes = false;
            } else if (!forward && !brakes) {
                forward = engines.thrust.thrusts();
                brakes = engines.thrust.brakes();
            }
        }
        Color colour = engines.slots[0].getColor();
        engines.tint.advance(seconds, tintLevel(ship), controls.getFlameColorShifter().getCurrForBase(colour) != colour);
        engines.state.advance(seconds, forward && !ship.isStation(),
                brakes && !ship.isDoNotFlareEnginesWhenStrafingOrDecelerating(), ship.getFluxTracker().isEngineBoostActive(),
                lightsHiddenEngines(ship.getSystem()));
        boolean flamedOut = controls.isFlamedOut();
        for (int i = 0; i < engines.engines.length; i++) {
            if (engines.engines[i].isActive()) {
                engines.state.advanceEngine(i, seconds, flamedOut || engines.engines[i].isDisabled());
            } else {
                engines.state.cut(i);
            }
        }
    }

    /** Same rule as in the game: hidden engines need a system that also makes flames longer, wider or brighter. */
    private static boolean lightsHiddenEngines(ShipSystemAPI system) {
        if (system == null || !system.isActive()) {
            return false;
        }
        ShipSystemSpecAPI spec = system.getSpecAPI();
        return spec.isEngineActivateHiddenNozzles()
                && (spec.getEngineGlowLengthMult() != 1f || spec.getEngineGlowWidthMult() != 1f || spec.getEngineGlowGlowMult() != 1f);
    }

    /** How far the system that tints the flames is switched on, see {@link FlameTint}. Below 0 if none does, or none we know. */
    private static float tintLevel(ShipAPI ship) {
        for (ShipSystemAPI system : new ShipSystemAPI[]{ship.getPhaseCloak(), ship.getTravelDrive(), ship.getSystem()}) {
            if (system == null || !system.isActive()) {
                continue;
            }
            float level = system.getEffectLevel();
            if (system.getSpecAPI().getEngineGlowColor() != null) {
                return level;
            }
            // These two do it in their script
            String script = system.getSpecAPI().getStatsScriptClassName();
            if (script != null && script.endsWith(".PlasmaJetsStats")) {
                return level;
            }
            if (script != null && script.endsWith(".TemporalShellStats")) {
                return level * level;
            }
        }
        return -1f;
    }

    /** Same rule as in the game: a returning fighter thrusts until it is close to its bay, or as long as its carrier does. */
    private static boolean isPushedHome(ShipAPI fighter) {
        FighterWingAPI.ReturningFighter landing = fighter.getWing().getReturnData(fighter);
        if (landing == null || landing.bay == null || landing.bay.getShip() == null) {
            return false;
        }
        Vector2f bay = landing.bay.getLandingLocation(fighter);
        if (bay == null) {
            return false;
        }
        float distance = Vector2f.sub(bay, fighter.getLocation(), null).length();
        return distance > 0.165f * fighter.getMaxSpeed() * (0.1f + 0.9f * Math.min(1f, distance / 50f))
                || landing.bay.getShip().getEngineController().isAccelerating();
    }

    @Override
    public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (layer == BEFORE) {
            late += hidden.size(); // should never happen
            restoreAll();
            program = broken ? 0 : FlameShader.ENGINE.program();
            open = program != 0;
        } else {
            open = false;
            restoreAll();
        }
    }

    @Override
    public void reportRenderedShipSprite(ShipAPI ship, CombatEngineLayers layer, ViewportAPI viewport, boolean withModules) {
        if (!open || ship.isHulk() || ship.isPiece()) {
            return;
        }
        try {
            Engines engines = engines(ship);
            // While a phase ship jumps, the game draws it twice, and only the first time its flames are still on
            boolean again = hidden.contains(ship);
            if (engines.state == null || !again && !ship.isRenderEngines() || hasHiddenEngine(engines.slots)) {
                return;
            }
            if (!again) {
                hidden.add(ship);
                ship.setRenderEngines(false);
            }
            if (!ship.getEngineController().isDisabled()) {
                draw(ship, engines);
            }
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    /** Scripts can do that at any time. */
    static boolean hasHiddenEngine(EngineSlotAPI[] slots) {
        for (EngineSlotAPI slot : slots) {
            if (slot.getColor().getAlpha() == 0 || slot.getGlowSizeMult() <= NO_GLOW) {
                return true;
            }
        }
        return false;
    }

    /** The game has already moved the origin to the ship. Read everything here: a jumping phase ship changes its place in between. */
    private void draw(ShipAPI ship, Engines engines) {
        ShipEngineControllerAPI controls = ship.getEngineController();
        ColorShifterAPI colours = controls.getFlameColorShifter();
        float longer = controls.getExtendLengthFraction().getCurr();
        float wider = controls.getExtendWidthFraction().getCurr();
        float moreGlow = controls.getExtendGlowFraction().getCurr();
        // The game leaves its flames brighter while some scripts fade a ship. The API doesn't tell when, so ours always fade along,
        // or they could give away a ship that is almost invisible
        float facing = ship.getFacing(), alpha = Math.min(1f, ship.getCombinedAlphaMult());
        FlameState state = engines.state;

        batch.begin(program, noise, strength, engines.kind);
        try {
            for (int i = 0; i < engines.slots.length; i++) {
                EngineSlotAPI slot = engines.slots[i];
                float level = engines.engines[i].isSystemActivated() ? state.hiddenLevel(i) : state.level(i);
                shape.set(engines.kind, slot.getLength(), slot.getWidth(), slot.getGlowSizeMult(), level, state,
                        longer, wider, moreGlow);
                Vector2f at = slot.computePosition(new Vector2f(), facing);
                Color glow = slot.getGlowAlternateColor() != null ? slot.getGlowAlternateColor() : slot.getColor();
                batch.flame(shape, at.x, at.y, slot.computeMidArcAngle(facing), ship.getAngularVelocity(),
                        tinted(slot.getColor(), colours, engines.tint.share()), tinted(glow, colours, engines.tint.share()), alpha,
                        state.time(), engines.seeds[i]);
            }
        } finally {
            batch.end();
        }
    }

    private static Color tinted(Color own, ColorShifterAPI colours, float share) {
        Color full = colours.getCurrForBase(own);
        if (full == own || share >= 1f) {
            return full;
        }
        return new Color(mix(own.getRed(), full.getRed(), share), mix(own.getGreen(), full.getGreen(), share),
                mix(own.getBlue(), full.getBlue(), share), mix(own.getAlpha(), full.getAlpha(), share));
    }

    private static int mix(int from, int to, float share) {
        return Math.round(from + (to - from) * share);
    }

    @Override
    public void reportRenderedDHullOverlay(ShipAPI ship, CombatEngineLayers layer, ViewportAPI viewport, boolean withModules) {
    }

    @Override
    public void reportRenderedExtraOverlay(ShipAPI ship, CombatEngineLayers layer, ViewportAPI viewport, boolean withModules) {
    }

    private void restoreAll() {
        for (ShipAPI ship : hidden) {
            ship.setRenderEngines(true);
        }
        hidden.clear();
    }

    private void giveUp(Throwable e) {
        broken = true;
        open = false;
        restoreAll();
        LOG.error("The rest of this battle has the game's own engine flames", e);
    }

    /** For the log. */
    @Override
    public String toString() {
        return "Our flames on " + replaced + " ships, the game's on " + left + ", " + late + " restored late";
    }
}
