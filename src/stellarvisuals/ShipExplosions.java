package stellarvisuals;

import java.util.Random;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import lunalib.lunaSettings.LunaSettings;
import org.apache.log4j.Logger;

/**
 * Replaces the explosions of dying ships and of missiles that are shot down, and adds fire to the blasts of torpedoes and mines.
 * DeathWatch, MissileWatch and BlastWatch say when, ExplosionFx how they look, and ExplosionRenderer draws them.
 */
public class ShipExplosions extends BaseEveryFrameCombatPlugin {

    private static final Logger LOG = Global.getLogger(ShipExplosions.class);

    @Override
    public void init(CombatEngineAPI engine) {
        if (engine == null
                || Boolean.FALSE.equals(LunaSettings.getBoolean(StellarVisualsPlugin.MOD_ID, "svfx_explosionsEnabled"))) {
            return;
        }
        Double setting = LunaSettings.getDouble(StellarVisualsPlugin.MOD_ID, "svfx_explosionStrength");
        float strength = setting == null ? 1f : setting.floatValue();
        Random random = new Random();
        ExplosionFx ships = ExplosionFx.forShips(random, strength), missiles = ExplosionFx.forMissiles(random, strength);
        try {
            DeathWatch deathWatch = new DeathWatch(engine, ships);
            MissileWatch missileWatch = new MissileWatch(engine, missiles);
            engine.addLayeredRenderingPlugin(
                    new ExplosionRenderer(engine, ships, deathWatch, ExplosionFx.forBlasts(random, strength), missiles, missileWatch));
            // Last, so the game's explosions only go if ours can be drawn
            engine.getListenerManager().addListener(deathWatch);
            engine.getListenerManager().addListener(missileWatch);
        } catch (RuntimeException | LinkageError e) {
            LOG.error("Ships keep the game's own explosions in this battle", e);
        }
    }
}
