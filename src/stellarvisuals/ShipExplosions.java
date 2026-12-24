package stellarvisuals;

import java.util.Random;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import lunalib.lunaSettings.LunaSettings;
import org.apache.log4j.Logger;

/** Replaces the explosions of dying ships. DeathWatch says when, ExplosionFx how they look, ExplosionRenderer draws them. */
public class ShipExplosions extends BaseEveryFrameCombatPlugin {

    private static final Logger LOG = Global.getLogger(ShipExplosions.class);

    @Override
    public void init(CombatEngineAPI engine) {
        if (engine == null
                || Boolean.FALSE.equals(LunaSettings.getBoolean(StellarVisualsPlugin.MOD_ID, "svfx_explosionsEnabled"))) {
            return;
        }
        Double strength = LunaSettings.getDouble(StellarVisualsPlugin.MOD_ID, "svfx_explosionStrength");
        ExplosionFx fx = new ExplosionFx(new Random(), strength == null ? 1f : strength.floatValue());
        try {
            DeathWatch deaths = new DeathWatch(engine, fx);
            engine.addLayeredRenderingPlugin(new ExplosionRenderer(engine, fx, deaths));
            engine.getListenerManager().addListener(deaths); // last, so the game's explosions only go if ours can be drawn
        } catch (RuntimeException | LinkageError e) {
            LOG.error("Ships keep the game's own explosions in this battle", e);
        }
    }
}
