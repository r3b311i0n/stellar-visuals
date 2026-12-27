package stellarvisuals;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import lunalib.lunaSettings.LunaSettings;
import org.apache.log4j.Logger;

/** Replaces the shields of ships in combat. ShieldRenderer decides whose, ShieldSkin what they do, and ShieldBatch draws them. */
public class CombatShields extends BaseEveryFrameCombatPlugin {

    private static final Logger LOG = Global.getLogger(CombatShields.class);

    @Override
    public void init(CombatEngineAPI engine) {
        if (engine == null || Boolean.FALSE.equals(LunaSettings.getBoolean(StellarVisualsPlugin.MOD_ID, "svfx_shields"))) {
            return;
        }
        Double setting = LunaSettings.getDouble(StellarVisualsPlugin.MOD_ID, "svfx_shieldStrength");
        try {
            ShieldRenderer shields = new ShieldRenderer(engine, setting == null ? 1f : setting.floatValue());
            engine.addLayeredRenderingPlugin(shields);
            engine.getListenerManager().addListener(new ShieldHits(shields));
            BattleLog.add(engine, shields::toString);
        } catch (RuntimeException | LinkageError e) {
            LOG.error("Ships keep the game's own shields in this battle", e);
        }
    }
}
