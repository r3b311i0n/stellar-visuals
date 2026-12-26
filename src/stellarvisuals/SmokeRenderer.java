package stellarvisuals;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ArmorGridAPI;
import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.BoundsAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import org.apache.log4j.Logger;
import org.dark.shaders.util.GraphicsLibSettings;

/** Finds the ships that should smoke, and moves and draws their smoke. It only ever reads from them. */
final class SmokeRenderer extends BaseCombatLayeredRenderingPlugin {

    private static final Logger LOG = Global.getLogger(SmokeRenderer.class);

    /** Above all ships and their shields, but below fighters, missiles, shots and the marks for friend and foe. */
    private static final CombatEngineLayers LAYER = CombatEngineLayers.CONTRAILS_LAYER;

    /** Ships with more hull than this are of no interest. Their smoke starts below it, see HurtPlaces. */
    private static final float INTERESTING = 0.5f;
    /** Ships that are less visible than this get no new smoke. */
    private static final float VISIBLE = 0.9f;

    private final CombatEngineAPI engine;
    private final HurtFx fx;
    private final FxBatch batch = new FxBatch();
    private final int smokeTexture = texture("smoke");
    private final int lightTexture = texture("light");
    /** Knocked out guns smoke much more, see GunSmokeRenderer, or GraphicsLib if ours is off. Smoke from the hull shows better beside them. */
    private final boolean weaponsSmoke = GraphicsLibSettings.enableWeaponSmoke();

    /** All ships that have been badly damaged. Those that can't smoke have null, so that nobody asks again. */
    private final Map<ShipAPI, HurtPlaces> ships = new IdentityHashMap<>();
    private int hurt = 0, mostPlaces = 0;
    private final Set<String> smoked = new HashSet<>();
    private boolean broken = false;

    SmokeRenderer(CombatEngineAPI engine, HurtFx fx) {
        this.engine = engine;
        this.fx = fx;
        BattleLog.add(engine, () -> "Damaged ships: " + hurt + " below half hull, " + smoked.size() + " smoked, in up to " + mostPlaces
                + " places at once, most particles at once: " + fx);
    }

    static int texture(String name) {
        return Global.getSettings().getSprite("svfx_fx", name).getTextureId();
    }

    @Override
    public EnumSet<CombatEngineLayers> getActiveLayers() {
        return EnumSet.of(LAYER);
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
            fx.advance(amount);
            ships.keySet().removeIf(ship -> !ship.isAlive() || ship.wasRemoved()); // smoke in the air drifts on by itself
            int places = 0;
            for (ShipAPI ship : engine.getShips()) {
                if (!ships.containsKey(ship)) {
                    if (ship.getHullLevel() >= INTERESTING || !ship.isAlive() || ship.isPiece()) {
                        continue;
                    }
                    HurtPlaces found = canSmoke(ship) ? places(ship) : null;
                    ships.put(ship, found);
                    hurt += found != null ? 1 : 0;
                }
                HurtPlaces all = ships.get(ship);
                if (all != null) {
                    ArmorGridAPI armour = ship.getArmorGrid();
                    all.advance(amount, isHidden(ship), ship.getLocation().x, ship.getLocation().y, (float) Math.toRadians(ship.getFacing()),
                            ship.getHullLevel(), armour.getGrid(), armour.getMaxArmorInCell(), weaponsSmoke ? (x, y) -> isAtSmokingWeapon(ship, x, y) : null, fx);
                    if (all.smoking() > 0) {
                        places += all.smoking();
                        smoked.add(ship.getId());
                    }
                }
            }
            mostPlaces = Math.max(mostPlaces, places);
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    private static boolean canSmoke(ShipAPI ship) {
        if (ship.isFighter() || ship.isShuttlePod() || ship.isStation() || !HitListener.isMetal(ship)) { // stations smoke at their modules
            return false;
        }
        for (String tag : BlastWatch.ALIEN) {
            if (ship.getHullSpec().hasTag(tag)) {
                return false;
            }
        }
        return true;
    }

    /** @return x and y of both ends of each side, forward and to the left of the ship's centre. Nothing if it has no outline */
    static float[] outline(ShipAPI ship) {
        BoundsAPI bounds = ship.getExactBounds();
        List<BoundsAPI.SegmentAPI> sides = bounds == null ? List.of() : bounds.getOrigSegments();
        float[] outline = new float[4 * sides.size()];
        int n = 0;
        for (BoundsAPI.SegmentAPI side : sides) {
            outline[n++] = side.getP1().x;
            outline[n++] = side.getP1().y;
            outline[n++] = side.getP2().x;
            outline[n++] = side.getP2().y;
        }
        return outline;
    }

    /** @return null if it has no proper outline */
    private static HurtPlaces places(ShipAPI ship) {
        HurtFx.Size size = switch (ship.getHullSize()) {
            case CAPITAL_SHIP -> HurtFx.Size.CAPITAL;
            case CRUISER -> HurtFx.Size.CRUISER;
            case DESTROYER -> HurtFx.Size.DESTROYER;
            default -> HurtFx.Size.FRIGATE;
        };
        ArmorGridAPI armour = ship.getArmorGrid();
        float[][] cells = armour.getGrid();
        HurtPlaces places = new HurtPlaces(ship, size, ship.isStationModule(), outline(ship), cells.length, cells[0].length, armour.getLeftOf(),
                armour.getBelow(), armour.getCellSize(), ship.getId().hashCode());
        return places.canSmoke() ? places : null;
    }

    /** Fog of war is no reason: the game draws ships in it too. */
    static boolean isHidden(ShipAPI ship) {
        return ship.isPhased() || ship.isDoNotRender() || ship.isDoNotRenderSprite() || HitListener.alpha(ship) < VISIBLE;
    }

    private static boolean isAtSmokingWeapon(ShipAPI ship, float x, float y) {
        for (WeaponAPI weapon : ship.getAllWeapons()) {
            if (GunSmokeRenderer.isOut(weapon)) {
                float reach = switch (weapon.getSize()) { case SMALL -> 25f; case MEDIUM -> 35f; case LARGE -> 55f; };
                if (Math.hypot(weapon.getLocation().x - x, weapon.getLocation().y - y) < reach) {
                    return true;
                }
            }
        }
        return false;
    }

    // Also called while the game is paused.
    @Override
    public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (broken) {
            return;
        }
        try {
            HitListener.follow(fx.glow);
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
            return;
        }
        batch.begin(viewport.getLLX(), viewport.getLLY(), viewport.getVisibleWidth(), viewport.getVisibleHeight(), viewport.getAlphaMult());
        try {
            batch.drawLight(fx.glow.pool, lightTexture);
            batch.drawSmoke(fx.smoke, smokeTexture);
        } finally {
            batch.end();
        }
    }

    private void giveUp(Throwable e) {
        broken = true;
        ships.clear();
        LOG.error("Damaged ships no longer smoke in this battle", e);
    }
}
