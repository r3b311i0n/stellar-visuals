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
        boolean impacts = ModSettings.isOn("svfx_weaponImpacts"), flashes = ModSettings.isOn("svfx_weaponMuzzle");
        if (engine == null) {
            return;
        }
        if (!impacts && !flashes) {
            HitGlow.resize(1f);
            return;
        }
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
            HitGlow.resize(impacts ? ModSettings.strength("svfx_hitGlowSize") : 1f);
        } catch (RuntimeException | LinkageError e) {
            LOG.error("Weapons have only the game's own effects in this battle", e);
            HitGlow.resize(1f);
        }
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (muzzles != null) {
            muzzles.lookForNew(amount);
        }
    }
}
