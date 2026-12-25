package stellarvisuals;

import java.awt.Color;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.loading.MuzzleFlashSpec;
import com.fs.starfarer.api.loading.ProjectileSpecAPI;
import com.fs.starfarer.api.loading.ProjectileWeaponSpecAPI;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

/**
 * Finds the shots that guns fired in this frame, and has WeaponFx show a flash at the muzzle. Only for guns with a flash of
 * their own, whose length and colour ours takes over. Missiles have the smoke of their launcher and an engine flame.
 */
final class MuzzleWatch {

    private static final Logger LOG = Global.getLogger(MuzzleWatch.class);

    /** Guns that fire weak shots faster than this many seconds apart get almost nothing. */
    private static final float RAPID = 0.15f;
    private static final float WEAK = 100f;
    /** Scripts sometimes create shots in the name of a weapon that is somewhere else. */
    private static final float NEAR = 200f;

    private final CombatEngineAPI engine;
    private final WeaponFx fx;
    /** Some guns fire several shots at once from one barrel. */
    private WeaponAPI lastWeapon;
    private final Vector2f lastMuzzle = new Vector2f();
    private int count = 0;
    private boolean broken = false;

    MuzzleWatch(CombatEngineAPI engine, WeaponFx fx) {
        this.engine = engine;
        this.fx = fx;
    }

    /** Call it once per frame from a plugin that isn't drawing: only there a new shot has an age of exactly 0. */
    void lookForNew(float amount) {
        if (broken || amount <= 0f || engine.isPaused()) {
            return; // while time stands still, new shots stay new and would flash in every frame
        }
        try {
            lastWeapon = null;
            for (DamagingProjectileAPI projectile : engine.getProjectiles()) {
                if (projectile.getElapsed() == 0f && !(projectile instanceof MissileAPI) && !projectile.isFromMissile()) {
                    flash(projectile);
                }
            }
            lastWeapon = null;
        } catch (RuntimeException | LinkageError e) {
            broken = true;
            LOG.error("The rest of this battle has only the game's own muzzle flashes", e);
        }
    }

    private void flash(DamagingProjectileAPI projectile) {
        WeaponAPI weapon = projectile.getWeapon();
        Vector2f muzzle = projectile.getSpawnLocation();
        if (weapon == null || muzzle == null || weapon.getType() == WeaponAPI.WeaponType.MISSILE
                || !(weapon.getSpec() instanceof ProjectileWeaponSpecAPI spec) || !isOwnShot(projectile, spec)
                || weapon == lastWeapon && isNear(muzzle, lastMuzzle, 2f) || !isNear(muzzle, weapon.getLocation(), NEAR)
                || !engine.getViewport().isNearViewport(muzzle, 100f)) {
            return;
        }
        ShipAPI ship = weapon.getShip();
        MuzzleFlashSpec flash = spec.getMuzzleFlashSpec();
        if (ship == null || ship.isNoMuzzleFlash() || flash == null || flash.getParticleColor() == null
                || flash.getParticleColor().getAlpha() == 0 || HitListener.isAlien(projectile)) {
            return;
        }
        lastWeapon = weapon;
        lastMuzzle.set(muzzle);
        count++;
        float pause = spec.getBurstSize() > 2 && spec.getBurstDelay() > 0f ? spec.getBurstDelay()
                : spec.getRefireDelay() + spec.getChargeTime();
        float damage = projectile.getDamage().getBaseDamage();
        Color colour = flash.getParticleColor();
        fx.muzzle(HitListener.spot(ship, muzzle, (float) Math.toRadians(projectile.getFacing())),
                Math.abs(flash.getLength()) + flash.getParticleSizeMin() + 0.5f * flash.getParticleSizeRange(), // plasma cannons: -34
                damage, weapon.getType() == WeaponAPI.WeaponType.BALLISTIC, pause < RAPID && damage <= WEAK,
                colour.getRed() / 255f, colour.getGreen() / 255f, colour.getBlue() / 255f);
    }

    /** Not the warheads of a missile or the extras of a script, which also name the weapon they came from. */
    private static boolean isOwnShot(DamagingProjectileAPI projectile, ProjectileWeaponSpecAPI weapon) {
        return weapon.getProjectileSpec() instanceof ProjectileSpecAPI own && own.getId().equals(projectile.getProjectileSpecId());
    }

    private static boolean isNear(Vector2f a, Vector2f b, float distance) {
        return Vector2f.sub(a, b, null).lengthSquared() < distance * distance;
    }

    /** For the log. */
    @Override
    public String toString() {
        return count + " muzzle flashes";
    }
}
