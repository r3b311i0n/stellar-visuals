package stellarvisuals;

import java.util.List;
import java.util.Random;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import org.apache.log4j.Logger;

/**
 * Adds sparks, smoke and glowing metal to hits, flashes to the muzzles of guns, and light where beams leave their weapons.
 * HitListener, MuzzleWatch and BeamWatch say when, WeaponFx and BeamGlow how they look, and WeaponEffects draws them. HitGlow
 * makes room for them.
 */
public class CombatWeapons extends BaseEveryFrameCombatPlugin {

    private static final Logger LOG = Global.getLogger(CombatWeapons.class);

    private MuzzleWatch muzzles;

    @Override
    public void init(CombatEngineAPI engine) {
        if (engine == null) {
            return;
        }
        boolean impacts = ModSettings.isOn("svfx_weaponImpacts"), flashes = ModSettings.isOn("svfx_weaponMuzzle");
        boolean ours = (impacts || flashes) && start(engine, impacts, flashes);
        // Always, because it stays as it was in the last battle
        HitGlow.resize(ours && impacts ? ModSettings.strength("svfx_hitGlowSize", HitGlow.USUAL) : 1f);
    }

    /** @return whether it worked */
    private boolean start(CombatEngineAPI engine, boolean impacts, boolean flashes) {
        float strength = ModSettings.strength("svfx_weaponStrength");
        WeaponFx fx = new WeaponFx(new Random(), strength);
        try {
            HitListener hits = new HitListener(engine, fx);
            MuzzleWatch watch = new MuzzleWatch(engine, fx);
            engine.addLayeredRenderingPlugin(new WeaponEffects(engine, fx, hits, watch, flashes ? new BeamWatch(engine, strength) : null));
            // Only now, so nothing is collected that can't be drawn
            if (impacts) {
                engine.getListenerManager().addListener(hits);
            }
            if (flashes) {
                muzzles = watch;
            }
            return true;
        } catch (RuntimeException | LinkageError e) {
            LOG.error("Weapons have only the game's own effects in this battle", e);
            return false;
        }
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (muzzles != null) {
            muzzles.lookForNew(amount);
        }
    }
}
