package stellarvisuals;

import java.awt.Color;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.loading.DamagingExplosionSpec;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

/**
 * Adds our fire to the blasts of torpedoes, mines and large shells, also modded ones. The game keeps blasts in its list of
 * projectiles for about a tenth of a second. They are only read: what describes a blast also holds its damage.
 */
final class BlastWatch {

    private static final Logger LOG = Global.getLogger(BlastWatch.class);

    /** The tags of Omega, Threat and Dweller weapons and hulls. They keep their own look. */
    static final List<String> ALIEN = List.of("omega", "threat", "dweller");

    /** Flak and the like. The game's own flash covers all of these, and there are too many of them already. */
    static final float SMALL = 60f;

    /** Below this brightness a blast isn't worth drawing. */
    private static final float FAINT = 0.05f;

    /** Seconds between two shots of a weapon, below which its blasts are kept small. */
    private static final float RAPID = 0.7f;

    private final CombatEngineAPI engine;
    private final ExplosionFx fx;
    private Set<DamagingProjectileAPI> known = Collections.newSetFromMap(new IdentityHashMap<>());
    private Set<DamagingProjectileAPI> current = Collections.newSetFromMap(new IdentityHashMap<>());
    private int count = 0;
    private boolean broken = false;

    BlastWatch(CombatEngineAPI engine, ExplosionFx fx) {
        this.engine = engine;
        this.fx = fx;
    }

    /** Call it while drawing. Hits come at the very end of a frame, so any earlier they would be noticed one frame late. */
    void lookForNew(ViewportAPI viewport) {
        if (broken) {
            return;
        }
        try {
            current.clear();
            for (DamagingProjectileAPI projectile : engine.getProjectiles()) {
                DamagingExplosionSpec blast = projectile.getExplosionSpecIfExplosion();
                if (blast != null) {
                    current.add(projectile);
                    if (!known.contains(projectile) && brightness(blast) >= FAINT && !isAlien(projectile)
                            && viewport.isNearViewport(projectile.getLocation(), blast.getRadius() * 1.5f)) {
                        start(projectile, blast);
                    }
                }
            }
            Set<DamagingProjectileAPI> previous = known;
            known = current;
            current = previous;
        } catch (RuntimeException | LinkageError e) {
            broken = true;
            LOG.error("The rest of this battle has no blasts of ours", e);
        }
    }

    /** From 0 to 1. Some large ones have no flash on purpose, for example because a script draws something else. */
    private static float brightness(DamagingExplosionSpec blast) {
        if (blast.getExplosionColor() == null) {
            return 0f; // only possible in other mods
        }
        float alpha = blast.getExplosionColor().getAlpha() / 255f;
        if (!blast.isShowGraphic() || blast.getRadius() <= SMALL || blast.getParticleCount() <= 0 && alpha <= 0f) {
            return 0f;
        }
        return blast.isUseDetailedExplosion() ? 1f : alpha; // the game ignores it for detailed ones
    }

    /** @param hasTag of a weapon or a hull */
    static boolean isAlien(Predicate<String> hasTag) {
        for (String tag : ALIEN) {
            if (hasTag.test(tag)) {
                return true;
            }
        }
        return false;
    }

    /** Omega, Threat and Dweller weapons keep their own look. */
    static boolean isAlien(DamagingProjectileAPI projectile) {
        WeaponAPI weapon = projectile.getWeapon();
        return isAlien(weapon != null ? weapon.getSpec() : projectile instanceof MissileAPI missile ? missile.getWeaponSpec() : null,
                projectile.getSource());
    }

    /** @param source counts if there is no weapon, as for mines of a ship system. Shots of scripts can have neither */
    static boolean isAlien(WeaponSpecAPI spec, ShipAPI source) {
        return spec != null ? isAlien(spec::hasTag) : source != null && isAlien(source.getHullSpec()::hasTag);
    }

    private void start(DamagingProjectileAPI projectile, DamagingExplosionSpec blast) {
        count++;
        WeaponAPI weapon = projectile.getWeapon();
        Vector2f at = projectile.getLocation();
        Color colour = blast.getExplosionColor();
        fx.blast(at.x, at.y, blast.getRadius(), colour.getRed() / 255f, colour.getGreen() / 255f, colour.getBlue() / 255f,
                brightness(blast), weapon != null && weapon.getRefireDelay() < RAPID);
    }

    /** For the log. */
    @Override
    public String toString() {
        return count + " blasts";
    }
}
