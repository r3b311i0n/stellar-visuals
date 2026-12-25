package stellarvisuals;

import java.util.List;
import java.util.Random;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import org.apache.log4j.Logger;

/**
 * Adds sparks, smoke and glowing metal to hits, and flashes to the muzzles of guns. HitListener and MuzzleWatch say when,
 * WeaponFx how they look, and WeaponEffects draws them.
 */
public class CombatWeapons extends BaseEveryFrameCombatPlugin {

    private static final Logger LOG = Global.getLogger(CombatWeapons.class);

    private MuzzleWatch muzzles;

    @Override
    public void init(CombatEngineAPI engine) {
        if (engine == null) {
            return;
        }
        WeaponFx fx = new WeaponFx(new Random(), 1f);
        try {
            HitListener hits = new HitListener(engine, fx);
            MuzzleWatch watch = new MuzzleWatch(engine, fx);
            engine.addLayeredRenderingPlugin(new WeaponEffects(engine, fx, hits, watch));
            engine.getListenerManager().addListener(hits); // late, so nothing is collected that can't be drawn
            muzzles = watch;
        } catch (RuntimeException | LinkageError e) {
            LOG.error("Weapons have only the game's own effects in this battle", e);
        }
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (muzzles != null) {
            muzzles.lookForNew(amount);
        }
    }
}
