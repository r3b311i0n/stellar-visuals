package stellarvisuals;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.ShieldAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

/**
 * Draws the shields of ships instead of the game.
 *
 * Before the game draws its ships, we switch off the drawing of their shields. It draws a shield right after its ship, so ours
 * come at the start of the next layer. When all ships are drawn, the shields are switched on again.
 */
final class ShieldRenderer extends BaseCombatLayeredRenderingPlugin {

    private static final Logger LOG = Global.getLogger(ShieldRenderer.class);

    /** Where the hits of WeaponFx look for us. */
    private static final String KEY = "svfx_shields";

    /** The layers before and after those of ships. */
    private static final CombatEngineLayers BEFORE = CombatEngineLayers.BELOW_SHIPS_LAYER;
    private static final CombatEngineLayers AFTER = CombatEngineLayers.BELOW_INDICATORS_LAYER;
    private static final CombatEngineLayers[] LAYERS = CombatEngineLayers.values();

    /** Units around a shield in which something of it can be seen, with a little to spare. */
    private static final float AROUND = ShieldBatch.OUTSIDE + 4f;

    private final CombatEngineAPI engine;
    private final float strength;
    private final Random random = new Random();
    private final ModHulls hulls = new ModHulls();
    /** All ships that have had a shield. Those that keep the game's have null, so that nobody asks again. */
    private final Map<ShipAPI, ShieldSkin> skins = new IdentityHashMap<>();
    private final List<ShipAPI> hidden = new ArrayList<>();
    /** The ships whose shields we draw in this frame, by the layer where we do. */
    private final Map<CombatEngineLayers, List<ShipAPI>> toDraw = new EnumMap<>(CombatEngineLayers.class);
    private final ShieldBatch batch = new ShieldBatch();
    private final int noise = FlameShader.texture("shield");

    private ShieldPicture pictures;
    /** This version of the game keeps the pictures of shields in a way we don't know. */
    private boolean picturesUnknown = false;

    private final Set<String> drawn = new HashSet<>(), ownPicture = new HashSet<>();
    private int left = 0, hits = 0, overloads = 0, late = 0;
    private boolean broken = false;

    ShieldRenderer(CombatEngineAPI engine, float strength) {
        this.engine = engine;
        this.strength = strength;
        engine.getCustomData().put(KEY, this);
    }

    /** How bright the glow of WeaponFx at hits on the shield of a ship should be. */
    static float otherGlow(ShipAPI ship) {
        CombatEngineAPI engine = Global.getCombatEngine();
        return engine != null && engine.getCustomData().get(KEY) instanceof ShieldRenderer ours && ours.draws(ship) ? ShieldSkin.OTHER_GLOW : 1f;
    }

    /** Whether its shield is one of ours. */
    private boolean draws(ShipAPI ship) {
        return !broken && drawn.contains(ship.getId()) && !ownPicture.contains(ship.getId());
    }

    @Override
    public EnumSet<CombatEngineLayers> getActiveLayers() {
        return EnumSet.range(BEFORE, AFTER);
    }

    @Override
    public float getRenderRadius() {
        return 1e7f; // always on screen
    }

    // Not called while the game is paused.
    @Override
    public void advance(float amount) {
        if (broken) {
            return;
        }
        try {
            skins.keySet().removeIf(ShipAPI::wasRemoved);
            for (ShipAPI ship : engine.getShips()) {
                ShieldAPI shield = ship.getShield();
                ShieldSkin skin = shield == null ? null : skin(ship);
                if (skin == null) {
                    continue;
                }
                float arc = shield.getArc();
                boolean whole = skin.broken == 0f, overloaded = ship.isAlive() && ship.getFluxTracker().isOverloaded();
                skin.advance(amount * ship.getMutableStats().getTimeMult().getModifiedValue(), shield.isOn(),
                        arc > 0f ? Math.min(1f, shield.getActiveArc() / arc) : 0f, shield.getUnfoldTime(), ship.getFluxLevel(), overloaded);
                if (whole && skin.broken > 0f) {
                    overloads++;
                }
            }
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    private ShieldSkin skin(ShipAPI ship) {
        ShieldSkin skin = skins.get(ship);
        if (skin == null && !skins.containsKey(ship)) {
            if (canDraw(ship)) {
                skin = new ShieldSkin(random.nextFloat(), switch (ship.getHullSize()) { case FIGHTER -> 3f; case FRIGATE -> 4f; default -> 5f; });
            } else {
                left++;
            }
            skins.put(ship, skin);
        }
        return skin;
    }

    private boolean canDraw(ShipAPI ship) {
        if (BlastWatch.isAlien(ship.getHullSpec()::hasTag)) {
            return false;
        }
        if (pictures == null && !picturesUnknown) {
            try {
                pictures = new ShieldPicture(ship.getShield());
            } catch (Throwable e) {
                picturesUnknown = true;
                LOG.warn("Can't tell which shields have a picture of a mod, so only the game's own ships get new ones", e);
            }
        }
        return !picturesUnknown || !hulls.isFromMod(ship.getHullSpec());
    }

    /** @param point where it hit */
    void hit(ShipAPI ship, Vector2f point, DamageAPI damage, boolean beam) {
        ShieldSkin skin = broken ? null : skins.get(ship);
        if (skin == null) {
            return;
        }
        try {
            ShieldAPI shield = ship.getShield();
            Vector2f centre = shield.getLocation();
            skin.hit((float) (Math.atan2(point.y - centre.y, point.x - centre.x) - Math.toRadians(shield.getFacing())),
                    shield.getRadius(), flux(ship, damage), beam);
            hits += beam ? 0 : 1;
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    /** About as much as the hit costs the ship. Other listeners can still change it. */
    private static float flux(ShipAPI ship, DamageAPI damage) {
        float dealt = damage.getDamage() * (damage.isDps() ? damage.getDpsDuration() : 1f);
        return dealt * damage.getType().getShieldMult() * ship.getShield().getFluxPerPointOfDamage()
                * ship.getMutableStats().getShieldDamageTakenMult().getModifiedValue();
    }

    // Also called while the game is paused.
    @Override
    public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        try {
            if (layer == BEFORE) {
                late += hidden.size(); // should never happen
                restoreAll();
                if (!broken && FlameShader.SHIELD.program() != 0) {
                    hideAll();
                }
            } else {
                if (layer == AFTER) {
                    restoreAll();
                }
                draw(toDraw.get(layer), viewport);
            }
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    private void hideAll() {
        toDraw.values().forEach(List::clear);
        for (ShipAPI ship : engine.getShips()) {
            ShieldAPI shield = ship.getShield();
            ShieldSkin skin = shield == null ? null : skins.get(ship);
            // If the drawing is switched off already, a script wants no shield there
            if (skin == null || !skin.isVisible() && !shield.isOn() && shield.getActiveArc() <= 0f
                    || ship.isDoNotRender() || ship.isDoNotRenderShield() || shield.isSkipRendering()) {
                continue;
            }
            CombatEngineLayers from = layer(ship);
            if (from.compareTo(BEFORE) <= 0 || from.compareTo(AFTER) >= 0) {
                continue; // a script has moved it to where we can't hide its shield
            }
            if (!picturesUnknown && !pictures.isFromGame(shield)) {
                ownPicture.add(ship.getId());
                continue;
            }
            ownPicture.remove(ship.getId());
            hidden.add(ship);
            ship.setDoNotRenderShield(true);
            toDraw.computeIfAbsent(LAYERS[from.ordinal() + 1], next -> new ArrayList<>()).add(ship);
            drawn.add(ship.getId());
        }
    }

    /** Where the game draws the shield of a ship. Those that have modules draw theirs above them. */
    private static CombatEngineLayers layer(ShipAPI ship) {
        EnumSet<CombatEngineLayers> all = ship.getActiveLayers();
        if (all.contains(CombatEngineLayers.STATION_WEAPONS_LAYER)) {
            return CombatEngineLayers.STATION_WEAPONS_LAYER;
        }
        boolean phased = !all.contains(ship.getLayer()) && all.contains(CombatEngineLayers.PHASED_SHIPS_LAYER);
        return phased ? CombatEngineLayers.PHASED_SHIPS_LAYER : ship.getLayer();
    }

    private void draw(List<ShipAPI> ships, ViewportAPI viewport) {
        if (ships == null || ships.isEmpty()) {
            return;
        }
        batch.begin(FlameShader.SHIELD.program(), noise, viewport.getViewMult(), strength);
        try {
            for (ShipAPI ship : ships) {
                Vector2f at = ship.getShield().getLocation(), copy = ship.getCopyLocation();
                draw(ship, at.x, at.y, HitListener.alpha(ship), viewport);
                if (copy != null) { // while a ship skims through phase space, the game draws it at both ends. That comes last
                    draw(ship, at.x - ship.getLocation().x + copy.x, at.y - ship.getLocation().y + copy.y, ship.getCombinedAlphaMult(), viewport);
                }
            }
        } finally {
            batch.end();
        }
    }

    private void draw(ShipAPI ship, float x, float y, float alpha, ViewportAPI viewport) {
        ShieldAPI shield = ship.getShield();
        if (viewport.isNearViewport(new Vector2f(x, y), shield.getRadius() + AROUND)) {
            batch.draw(skins.get(ship), x, y, shield.getRadius(), (float) Math.toRadians(shield.getFacing()), shield.getArc(),
                    shield.getInnerColor(), shield.getRingColor(), Math.min(1f, alpha) * viewport.getAlphaMult());
        }
    }

    private void restoreAll() {
        for (ShipAPI ship : hidden) {
            ship.setDoNotRenderShield(false);
        }
        hidden.clear();
    }

    private void giveUp(Throwable e) {
        broken = true;
        restoreAll();
        toDraw.clear();
        LOG.error("The rest of this battle has the game's own shields", e);
    }

    /** For the log. */
    @Override
    public String toString() {
        return "Our shields on " + drawn.size() + " ships, " + hits + " hits and " + overloads + " overloads, the game's on " + left + " aliens"
                + (picturesUnknown ? " and ships of mods" : "") + ", " + ownPicture.size() + " have a picture of their own, " + late + " restored late";
    }
}
