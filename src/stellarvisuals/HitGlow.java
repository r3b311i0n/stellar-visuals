package stellarvisuals;

import java.awt.Color;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.loading.ProjectileSpecAPI;
import com.fs.starfarer.api.loading.ProjectileWeaponSpecAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import org.apache.log4j.Logger;

/**
 * Makes the game's own bright glow at hits smaller, because it hides the ship and most of what we draw there.
 * Only for shots. Beams have one steady glow instead of many that pile up, and without it their hits looked weak.
 *
 * The size belongs to the kind of shot. Only the game's drawing code reads it, and it isn't saved. It stays changed until the
 * game is closed, so the game's values are kept here to give them back.
 */
final class HitGlow {

    private static final Logger LOG = Global.getLogger(HitGlow.class);

    private record Size(float game, float ours) {
    }

    /** For each kind of shot that has a size of ours now. */
    private static final Map<ProjectileSpecAPI, Size> CHANGED = new IdentityHashMap<>();

    private HitGlow() {
    }

    /** @param share of the game's size, 1 gives everything its own size back */
    static void resize(float share) {
        try {
            Set<String> alien = new HashSet<>();
            // Each gun fires a copy of its own, made when the game started
            for (WeaponSpecAPI weapon : Global.getSettings().getActuallyAllWeaponSpecs()) {
                if (weapon instanceof ProjectileWeaponSpecAPI gun && gun.getProjectileSpec() instanceof ProjectileSpecAPI shot) {
                    boolean isAlien = BlastWatch.isAlien(weapon::hasTag);
                    if (isAlien) {
                        alien.add(shot.getId());
                    }
                    resize(shot, isAlien ? 1f : share);
                }
            }
            // The originals are for shots that scripts create
            for (ProjectileSpecAPI shot : Global.getSettings().getAllProjectileSpecs()) {
                resize(shot, alien.contains(shot.getId()) ? 1f : share);
            }
            LOG.info("The game's glow at hits is smaller for " + CHANGED.size() + " kinds of shots");
        } catch (RuntimeException | LinkageError e) {
            LOG.error("The game's glow at hits keeps the size it has now", e);
        }
    }

    private static void resize(ProjectileSpecAPI shot, float share) {
        float now = shot.getHitGlowRadius();
        Size last = CHANGED.get(shot);
        float game = last != null && last.ours == now ? last.game : now; // or what a script has set since we were here last
        float radius = game != 0f ? game : usual(shot); // 0 can mean that it depends on the shape. Negative if there is no glow
        float ours = radius > 0f && share < 1f && !isInvisible(shot.getFringeColor()) ? WeaponFx.gameGlow(radius, share) : radius;
        float wanted = game;
        if (ours < radius) {
            CHANGED.put(shot, new Size(game, ours));
            wanted = ours;
        } else {
            CHANGED.remove(shot);
        }
        if (wanted != now) {
            shot.setHitGlowRadius(wanted);
        }
    }

    /** What the game uses for shots without a size of their own. */
    private static float usual(ProjectileSpecAPI shot) {
        if (shot.getSpawnType() == null) {
            return 0f;
        }
        return switch (shot.getSpawnType()) {
            case BALLISTIC -> 2f * shot.getLength();
            case BALLISTIC_AS_BEAM -> 0.5f * shot.getLength();
            case PLASMA -> 2f * shot.getWidth();
            default -> 0f;
        };
    }

    /** We draw nothing for shots, beams and flashes like that, a script does. */
    static boolean isInvisible(Color colour) {
        return colour == null || colour.getAlpha() == 0;
    }
}
