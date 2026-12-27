package stellarvisuals;

import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.listeners.DamageTakenModifier;
import org.lwjgl.util.vector.Vector2f;

/** Tells ShieldRenderer about hits on shields. It only looks: the damage is never changed. */
final class ShieldHits implements DamageTakenModifier {

    private final ShieldRenderer shields;

    ShieldHits(ShieldRenderer shields) {
        this.shields = shields;
    }

    @Override
    public String modifyDamageTaken(Object param, CombatEntityAPI target, DamageAPI damage, Vector2f point, boolean shieldHit) {
        if (shieldHit && point != null && target instanceof ShipAPI ship) {
            shields.hit(ship, point, damage, param instanceof BeamAPI);
        }
        return null; // anything else would mean that we changed the damage
    }
}
