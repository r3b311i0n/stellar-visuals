package stellarvisuals;

import java.util.Random;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import org.apache.log4j.Logger;

/**
 * Adds sparks, smoke and glowing metal to hits. HitListener says when, WeaponFx how they look, and WeaponEffects draws them.
 */
public class CombatWeapons extends BaseEveryFrameCombatPlugin {

    private static final Logger LOG = Global.getLogger(CombatWeapons.class);

    @Override
    public void init(CombatEngineAPI engine) {
        if (engine == null) {
            return;
        }
        WeaponFx fx = new WeaponFx(new Random(), 1f);
        try {
            HitListener hits = new HitListener(engine, fx);
            engine.addLayeredRenderingPlugin(new WeaponEffects(engine, fx, hits));
            engine.getListenerManager().addListener(hits); // last, so nothing is collected that can't be drawn
        } catch (RuntimeException | LinkageError e) {
            LOG.error("Weapons have only the game's own effects in this battle", e);
        }
    }
}
