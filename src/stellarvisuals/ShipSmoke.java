package stellarvisuals;

import java.util.Random;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import lunalib.lunaSettings.LunaSettings;
import org.apache.log4j.Logger;

/**
 * Lets badly damaged ships smoke where their armour is gone. HurtPlaces says where, HurtFx how it looks, and SmokeRenderer
 * looks at the ships and draws it.
 */
public class ShipSmoke extends BaseEveryFrameCombatPlugin {

    private static final Logger LOG = Global.getLogger(ShipSmoke.class);

    @Override
    public void init(CombatEngineAPI engine) {
        Double setting = LunaSettings.getDouble(StellarVisualsPlugin.MOD_ID, "svfx_hurtSmoke");
        float strength = setting == null ? 1f : setting.floatValue();
        if (engine == null || strength <= 0f) {
            return;
        }
        try {
            engine.addLayeredRenderingPlugin(new SmokeRenderer(engine, new HurtFx(new Random(), strength)));
        } catch (RuntimeException | LinkageError e) {
            LOG.error("Damaged ships don't smoke in this battle", e);
        }
    }
}
