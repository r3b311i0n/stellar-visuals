package stellarvisuals;

import java.awt.Color;
import java.util.List;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.loading.BeamWeaponSpecAPI;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

/**
 * Finds the beams of a battle and tells BeamGlow where they leave their weapons, also those of missiles whose warhead fires one.
 * Only reads. Modded beams with a script of their own keep their look, because many of those scripts draw such a light already.
 */
final class BeamWatch {

    private static final Logger LOG = Global.getLogger(BeamWatch.class);

    private static final int MOST = 120;
    /** Beams that are weaker or narrower only aim at something. The aiming laser of the Dragonfire is 6 wide, the thinnest real beam 8. */
    private static final float WEAK = 5f, NARROW = 7f;
    /** Colours darker than this are for scripts that draw something of their own. */
    private static final int DARK = 30;

    private final CombatEngineAPI engine;
    private final BeamGlow glow;
    /** For each place in BeamGlow: where the light points, from the direction of its weapon. In radians. */
    private final float[] swing = new float[MOST];
    private boolean broken = false;

    BeamWatch(CombatEngineAPI engine, float strength) {
        this.engine = engine;
        glow = new BeamGlow(MOST, strength);
    }

    void advance(float amount) {
        glow.advance(amount);
    }

    /** What to draw. Call it while drawing, also while the game is paused: only then beams are where the player sees them. */
    FxPool look() {
        if (!broken) {
            try {
                feed();
                follow();
            } catch (RuntimeException | LinkageError e) {
                broken = true;
                glow.clear();
                LOG.error("Beams have no light at the muzzle for the rest of this battle", e);
            }
        }
        return glow.paint();
    }

    private void feed() {
        WeaponAPI last = null;
        List<BeamAPI> barrels = null;
        for (BeamAPI beam : engine.getBeams()) {
            WeaponAPI weapon = beam.getWeapon();
            float brightness = beam.getBrightness();
            if (weapon == null || brightness <= 0f || !isWanted(beam, weapon)) {
                continue;
            }
            if (weapon != last) {
                last = weapon;
                barrels = weapon.getBeams(); // in the order of the barrels
            }
            int number = barrels.indexOf(beam);
            if (number < 0) {
                continue; // an older one, the next is on its way already
            }
            Color colour = beam.getFringeColor();
            int i = glow.feed(weapon, number, beam.getWidth(), brightness, barrels.size(),
                    colour.getRed() / 255f, colour.getGreen() / 255f, colour.getBlue() / 255f);
            if (i >= 0) {
                Vector2f from = beam.getFrom(), to = beam.getTo();
                // Warheads swing their beam from side to side without turning
                float direction = from.x == to.x && from.y == to.y ? (float) Math.toRadians(weapon.getCurrAngle()) : (float) Math.atan2(to.y - from.y, to.x - from.x);
                swing[i] = direction - (float) Math.toRadians(weapon.getCurrAngle());
                glow.place(i, from.x, from.y, direction, Hull.alpha(weapon.getShip()) * Math.min(1f, colour.getAlpha() / 200f));
            }
        }
    }

    /** Lights whose beam is over stay at their barrel while they fade. If the ship is gone, they fade where they were. */
    private void follow() {
        for (int i = 0; i < glow.capacity; i++) {
            if (glow.owner(i) instanceof WeaponAPI weapon && !glow.isFed(i)) {
                ShipAPI ship = weapon.getShip();
                if (ship != null && !ship.isPiece() && engine.isEntityInPlay(ship)) {
                    Vector2f at = weapon.getFirePoint(glow.barrel(i));
                    glow.place(i, at.x, at.y, (float) Math.toRadians(weapon.getCurrAngle()) + swing[i], Math.min(glow.visible(i), Hull.alpha(ship)));
                }
            }
        }
    }

    private static boolean isWanted(BeamAPI beam, WeaponAPI weapon) {
        ShipAPI ship = weapon.getShip();
        Color colour = beam.getFringeColor();
        return ship != null && !ship.isPiece() && !ship.isNoMuzzleFlash() && !weapon.isDecorative() // lamps and dishes are beams, too
                && weapon.getSpec() instanceof BeamWeaponSpecAPI spec && spec.getDamagePerSecond() >= WEAK && beam.getWidth() >= NARROW && !spec.isDarkCore()
                && !HitGlow.isInvisible(colour) && Math.max(colour.getRed(), Math.max(colour.getGreen(), colour.getBlue())) >= DARK
                && !BlastWatch.isAlien(spec, ship) && isGames(spec.getEffectClassName())
                && (weapon.getEffectPlugin() == null || isGames(weapon.getEffectPlugin().getClass().getName()));
    }

    /** @param script its class, null if there is none. Don't ask the weapon's data for the script itself, it makes a new one each time */
    private static boolean isGames(String script) {
        return script == null || script.startsWith("com.fs.starfarer.");
    }

    /** For the log. */
    @Override
    public String toString() {
        return glow.count() + " lights at beams";
    }
}
