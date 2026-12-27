package stellarvisuals;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.listeners.ApplyDamageResultAPI;
import com.fs.starfarer.api.combat.listeners.DamageListener;
import com.fs.starfarer.api.combat.listeners.DamageTakenModifier;
import com.fs.starfarer.api.loading.MissileSpecAPI;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

/**
 * Notices when missiles and decoy flares are shot down, keeps the game from drawing its puff, and starts ours instead.
 *
 * The game can show a glow instead of the puff, and draws nothing if that glow has no size. Both values belong to the kind of
 * missile, and nobody knows yet whether a hit will be deadly. So they are changed at the start of every hit on a missile and put
 * back at its end, before anything else can read them. In between there can be other hits, also on the same kind of missile.
 */
final class MissileWatch implements DamageTakenModifier, DamageListener {

    private static final Logger LOG = Global.getLogger(MissileWatch.class);

    private static final Set<String> FLARES = Set.of("FLARE", "FLARE_SEEKER", "FLARE_JAMMER");
    /** Sparks of a ship system. They look different on purpose. */
    private static final String MOTE = "MOTE";

    /** Width of the game's puff compared to the radius for collisions, see ExplosionParticleSystem.getExplosionSizeForCollidable. */
    private static final float PUFF = 4f;

    private final CombatEngineAPI engine;
    private final ExplosionFx fx;
    /** Hits that aren't over yet, the latest one last. */
    private final List<Hit> open = new ArrayList<>();
    private int missiles = 0, flares = 0, late = 0;
    private boolean broken = false;

    /** A hit, and what the two values were when it began. */
    private static final class Hit {
        final MissileAPI missile;
        final MissileSpecAPI spec;
        final boolean glows;
        final float radius;
        /** The game removes missiles only when all hits of a frame are done, so a destroyed one can be hit again. */
        final boolean alive;

        Hit(MissileAPI missile) {
            this.missile = missile;
            spec = missile.getSpec();
            glows = spec.isUseHitGlowWhenDestroyed();
            radius = spec.getExplosionRadius();
            alive = missile.getHitpoints() > 0f;
        }

        void hide() {
            spec.setUseHitGlowWhenDestroyed(true);
            spec.setExplosionRadius(0f);
        }

        void restore() {
            spec.setUseHitGlowWhenDestroyed(glows);
            spec.setExplosionRadius(radius);
        }
    }

    MissileWatch(CombatEngineAPI engine, ExplosionFx fx) {
        this.engine = engine;
        this.fx = fx;
    }

    @Override
    public String modifyDamageTaken(Object param, CombatEntityAPI target, DamageAPI damage, Vector2f point, boolean shieldHit) {
        if (!broken && target instanceof MissileAPI missile) {
            try {
                if (canReplace(missile)) {
                    Hit hit = new Hit(missile);
                    open.add(hit);
                    hit.hide();
                }
            } catch (RuntimeException | LinkageError e) {
                giveUp(e);
            }
        }
        return null; // anything else would mean that we changed the damage
    }

    /** Not if the missile has a look of its own, or a script made the puff invisible to draw something else. */
    private boolean canReplace(MissileAPI missile) {
        MissileSpecAPI spec = missile.getSpec();
        if (spec == null || MOTE.equals(spec.getTypeString()) || HitListener.isAlien(missile)) {
            return false;
        }
        Color colour = colour(missile);
        return colour != null && colour.getRed() + colour.getGreen() + colour.getBlue() > 0 && (!spec.isUseHitGlowWhenDestroyed() || isHidden(spec));
    }

    /** Whether we have changed the values ourselves, for a hit that is still going on. */
    private boolean isHidden(MissileSpecAPI spec) {
        for (Hit hit : open) {
            if (hit.spec == spec) {
                return true;
            }
        }
        return false;
    }

    private static Color colour(MissileAPI missile) {
        Color own = missile.getDestroyedExplosionColorOverride();
        return own != null ? own : missile.getSpec().getDestroyedExplosionColor();
    }

    @Override
    public void reportDamageApplied(Object source, CombatEntityAPI target, ApplyDamageResultAPI result) {
        if (open.isEmpty() || !(target instanceof MissileAPI missile)) {
            return;
        }
        try {
            Hit hit = close(missile);
            if (hit != null && hit.alive && missile.getHitpoints() <= 0f) {
                explode(missile);
            }
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    /** Ends the latest hit on this missile, and all that began after it and never got a report. */
    private Hit close(MissileAPI missile) {
        int i = open.size() - 1;
        while (i >= 0 && open.get(i).missile != missile) {
            i--;
        }
        if (i < 0) {
            return null; // we left it to the game, or the hit did no damage. Then the first call never comes
        }
        Hit hit = open.get(i);
        restoreFrom(i);
        return hit;
    }

    private void explode(MissileAPI missile) {
        boolean flare = FLARES.contains(String.valueOf(missile.getSpec().getTypeString()));
        if (flare) {
            flares++;
        } else {
            missiles++;
        }
        Vector2f at = missile.getLocation(), speed = missile.getVelocity();
        float size = PUFF * missile.getCollisionRadius();
        if (!engine.getViewport().isNearViewport(at, 1.5f * size)) {
            return;
        }
        Color colour = colour(missile);
        float red = colour.getRed() / 255f, green = colour.getGreen() / 255f, blue = colour.getBlue() / 255f;
        if (flare) {
            fx.flare(at.x, at.y, speed.x, speed.y, size, red, green, blue);
        } else {
            fx.missile(at.x, at.y, speed.x, speed.y, size, red, green, blue);
        }
    }

    /** Once per frame. No hit lasts longer than that. */
    void advance() {
        late += open.size(); // should never happen
        restoreFrom(0);
    }

    /** The latest first. If two hits changed the same kind of missile, only the earlier one knows the game's values. */
    private void restoreFrom(int first) {
        while (open.size() > first) {
            open.remove(open.size() - 1).restore();
        }
    }

    private void giveUp(Throwable e) {
        broken = true;
        restoreFrom(0);
        LOG.error("Missiles that are shot down have the game's own puff for the rest of this battle", e);
    }

    /** For the log. */
    @Override
    public String toString() {
        return missiles + " missiles and " + flares + " decoy flares shot down, " + late + " restored late";
    }
}
