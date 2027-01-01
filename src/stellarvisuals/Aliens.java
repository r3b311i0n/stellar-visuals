package stellarvisuals;

import java.util.List;
import java.util.function.Predicate;

import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;

/** Recognises Omega, Threat and Dweller ships, weapons and shots. They keep their own look. */
final class Aliens {

    /** The tags of their weapons and hulls. */
    static final List<String> TAGS = List.of("omega", "threat", "dweller");

    private Aliens() {
    }

    /** @param hasTag of a weapon or a hull */
    static boolean isAlien(Predicate<String> hasTag) {
        for (String tag : TAGS) {
            if (hasTag.test(tag)) {
                return true;
            }
        }
        return false;
    }

    static boolean isAlien(DamagingProjectileAPI projectile) {
        WeaponAPI weapon = projectile.getWeapon();
        return isAlien(weapon != null ? weapon.getSpec() : projectile instanceof MissileAPI missile ? missile.getWeaponSpec() : null,
                projectile.getSource());
    }

    /** @param source counts if there is no weapon, as for mines of a ship system. Shots of scripts can have neither */
    static boolean isAlien(WeaponSpecAPI spec, ShipAPI source) {
        return spec != null ? isAlien(spec::hasTag) : source != null && isAlien(source.getHullSpec()::hasTag);
    }
}
