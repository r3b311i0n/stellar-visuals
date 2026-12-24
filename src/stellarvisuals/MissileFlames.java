package stellarvisuals;

import java.awt.Color;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.EngineSlotAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipEngineControllerAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.util.ColorShifterAPI;
import com.fs.starfarer.loading.specs.EngineSlot;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

/**
 * Draws the engine flames of missiles instead of the game.
 *
 * Unlike for ships, the game has no switch for them. So we make their colour transparent and their glow 0 right before the
 * game draws the missiles, and put both back right after. Every missile has engine slots of its own, so nothing else changes.
 */
final class MissileFlames extends BaseCombatLayeredRenderingPlugin {

    private static final Logger LOG = Global.getLogger(MissileFlames.class);

    /** The game draws missiles on the second layer, after us because we were there first. */
    private static final CombatEngineLayers HIDE = CombatEngineLayers.BELOW_INDICATORS_LAYER;
    private static final CombatEngineLayers DRAW = CombatEngineLayers.ABOVE_SHIPS_LAYER;
    private static final CombatEngineLayers RESTORE = CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER;

    /** Black, because in the abyss the game shifts all colours towards solid black, which has to stay invisible too. */
    private static final Color HIDDEN = new Color(0, 0, 0, 0);

    private static final Set<String> FLARES = Set.of("FLARE", "FLARE_SEEKER", "FLARE_JAMMER", "MOTE");

    private final CombatEngineAPI engine;
    private final float strength;
    private final Random random = new Random();
    private final Map<MissileAPI, Engines> missiles = new IdentityHashMap<>();
    private final List<Engines> hidden = new ArrayList<>();
    private final FlameBatch batch = new FlameBatch();
    private final FlameShape shape = new FlameShape();
    private final int noise = FlameShader.noise();
    private int program = 0;
    private int replaced = 0, left = 0, most = 0, late = 0;
    private boolean broken = false, logged = false;

    /** The engines of one missile. */
    private static final class Engines {
        final MissileAPI missile;
        final EngineSlotAPI[] slots;
        final float[] seeds;
        /** What the game's values are while they are hidden. */
        final Color[] colours;
        final float[] glows;
        /** null if the missile keeps the game's flames. */
        final FlameState state;

        Engines(MissileAPI missile, Random random) {
            this.missile = missile;
            slots = missile.getEngineLocationsCopy().toArray(new EngineSlotAPI[0]);
            seeds = new float[slots.length];
            colours = new Color[slots.length];
            glows = new float[slots.length];
            for (int i = 0; i < slots.length; i++) {
                seeds[i] = random.nextFloat();
            }
            state = slots.length > 0 && canDraw(missile) && !hasOwnPicture(slots) ? new FlameState(slots.length, random.nextFloat() * 100f) : null;
        }

        void hide() {
            for (int i = 0; i < slots.length; i++) {
                slots[i].setColor(HIDDEN);
                slots[i].setGlowSizeMult(0f);
            }
        }

        void restore() {
            for (int i = 0; i < slots.length; i++) {
                slots[i].setColor(colours[i]);
                slots[i].setGlowSizeMult(glows[i]);
            }
        }
    }

    MissileFlames(CombatEngineAPI engine, float strength) {
        this.engine = engine;
        this.strength = strength;
    }

    private static boolean canDraw(MissileAPI missile) {
        if (missile.getSpec() == null || FLARES.contains(String.valueOf(missile.getSpec().getTypeString()))) {
            return false;
        }
        // Flown by a script, like the Dragonfire. DEMScript switches its flame off in a way that can't be read
        if (missile.getSpec().getBehaviorSpec() != null
                && "CUSTOM".equals(missile.getSpec().getBehaviorSpec().getBehavorString())) {
            return false;
        }
        if (missile.getWeaponSpec() != null) {
            for (String tag : BlastWatch.ALIEN) {
                if (missile.getWeaponSpec().hasTag(tag)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Flames with pictures of their own look different on purpose. The API doesn't show the style of a missile's engines. */
    private static boolean hasOwnPicture(EngineSlotAPI[] slots) {
        try {
            for (EngineSlotAPI each : slots) {
                if (each instanceof EngineSlot slot
                        && (isSet(slot.getGlowTexture()) || isSet(slot.getOutlineTexture()) || slot.isOmegaMode())) {
                    return true;
                }
            }
        } catch (LinkageError e) {
            // The game's own class has changed. Such missiles are rare, so all others keep our flames
        }
        return false;
    }

    private static boolean isSet(String picture) {
        return picture != null && !picture.isEmpty();
    }

    @Override
    public EnumSet<CombatEngineLayers> getActiveLayers() {
        return EnumSet.of(HIDE, DRAW, RESTORE);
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
                missiles.keySet().removeIf(MissileAPI::wasRemoved);
                for (MissileAPI missile : engine.getMissiles()) {
                    Engines engines = engines(missile);
                    if (engines.state != null) {
                        advance(engines, amount);
                    }
                }
            } catch (RuntimeException | LinkageError e) {
                giveUp(e);
            }
        }
        if (!logged && engine.isCombatOver()) {
            logged = true;
            LOG.info(this);
        }
    }

    private Engines engines(MissileAPI missile) {
        Engines engines = missiles.get(missile);
        if (engines == null) {
            engines = new Engines(missile, random);
            missiles.put(missile, engines);
            if (engines.state != null) {
                replaced++;
            } else {
                left++;
            }
        }
        return engines;
    }

    private static void advance(Engines engines, float seconds) {
        MissileAPI missile = engines.missile;
        ShipEngineControllerAPI controls = missile.getEngineController();
        boolean brakes = controls.isStrafingLeft() || controls.isStrafingRight() || controls.isAcceleratingBackwards()
                || controls.isDecelerating();
        engines.state.advance(seconds, controls.isAccelerating(),
                brakes && !missile.isDoNotFlareEnginesWhenStrafingOrDecelerating(), false, false);
        boolean flamedOut = missile.isFizzling() && !missile.isNoFlameoutOnFizzling();
        for (int i = 0; i < engines.slots.length; i++) {
            engines.state.advanceEngine(i, seconds, flamedOut);
        }
    }

    @Override
    public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        try {
            if (layer == HIDE) {
                late += hidden.size(); // should never happen
                restoreAll();
                program = broken ? 0 : FlameShader.ENGINE.program();
                if (program != 0) {
                    hideAll(viewport);
                }
            } else if (layer == DRAW) {
                drawAll();
            } else {
                restoreAll();
            }
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    private void hideAll(ViewportAPI viewport) {
        for (MissileAPI missile : engine.getMissiles()) {
            Engines engines = engines(missile);
            if (engines.state == null || !isShown(engines, viewport)) {
                continue;
            }
            // Fresh every time, because scripts may change them
            for (int i = 0; i < engines.slots.length; i++) {
                engines.colours[i] = engines.slots[i].getColor();
                engines.glows[i] = engines.slots[i].getGlowSizeMult();
            }
            hidden.add(engines);
            engines.hide();
        }
        most = Math.max(most, hidden.size());
    }

    /** Whether the game would draw flames now, and we can hide them. */
    private static boolean isShown(Engines engines, ViewportAPI viewport) {
        MissileAPI missile = engines.missile;
        float longest = 0f;
        for (EngineSlotAPI slot : engines.slots) {
            longest = Math.max(longest, slot.getLength());
        }
        if (!missile.getActiveLayers().contains(DRAW) || missile.getEngineController().isDisabled()
                || !viewport.isNearViewport(missile.getLocation(), 2f * missile.getCollisionRadius() + longest)
                || missile.getTimeSinceFizzling() > missile.getSpec().getFlameoutTime() - missile.getSpec().getNoEngineGlowTime()
                || ShipFlames.hasHiddenEngine(engines.slots)) {
            return false;
        }
        // A strong shift to a bright colour would make even our transparent one visible
        Color shifted = missile.getEngineController().getFlameColorShifter().getCurrForBase(HIDDEN);
        return shifted.getAlpha() == 0 || shifted.getRed() + shifted.getGreen() + shifted.getBlue() == 0;
    }

    private void drawAll() {
        if (hidden.isEmpty()) {
            return;
        }
        batch.begin(program, noise, strength, FlameShape.Kind.MISSILE);
        try {
            for (Engines engines : hidden) {
                draw(engines);
            }
        } finally {
            batch.end();
        }
    }

    private void draw(Engines engines) {
        MissileAPI missile = engines.missile;
        ShipEngineControllerAPI controls = missile.getEngineController();
        ColorShifterAPI colours = controls.getFlameColorShifter();
        FlameState state = engines.state;
        float facing = missile.getFacing();
        for (int i = 0; i < engines.slots.length; i++) {
            EngineSlotAPI slot = engines.slots[i];
            // The game makes flames shorter in the last second of flight
            shape.set(FlameShape.Kind.MISSILE, slot.getLength(), slot.getWidth(), engines.glows[i], state.level(i), state,
                    controls.getExtendLengthFraction().getCurr(), controls.getExtendWidthFraction().getCurr(),
                    controls.getExtendGlowFraction().getCurr());
            Vector2f at = slot.computePosition(missile.getLocation(), facing);
            Color glow = slot.getGlowAlternateColor() != null ? slot.getGlowAlternateColor() : engines.colours[i];
            batch.flame(shape, at.x, at.y, slot.computeMidArcAngle(facing), missile.getAngularVelocity(),
                    colours.getCurrForBase(engines.colours[i]), colours.getCurrForBase(glow), 1f, state.time(), engines.seeds[i]);
        }
    }

    private void restoreAll() {
        for (Engines engines : hidden) {
            engines.restore();
        }
        hidden.clear();
    }

    private void giveUp(Throwable e) {
        broken = true;
        restoreAll();
        LOG.error("The rest of this battle has the game's own missile flames", e);
    }

    /** For the log. */
    @Override
    public String toString() {
        return "Our flames on " + replaced + " missiles, at most " + most + " at once, the game's on " + left + ", " + late
                + " restored late";
    }
}
