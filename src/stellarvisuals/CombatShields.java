package stellarvisuals;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import org.apache.log4j.Logger;

/** Replaces the shields of ships in combat. ShieldRenderer decides whose, ShieldSkin what they do, and ShieldBatch draws them. */
public class CombatShields extends BaseEveryFrameCombatPlugin {

    private static final Logger LOG = Global.getLogger(CombatShields.class);

    @Override
    public void init(CombatEngineAPI engine) {
        if (engine == null || !ModSettings.isOn("svfx_shields")) {
            return;
        }
        try {
            ShieldRenderer shields = new ShieldRenderer(engine, ModSettings.strength("svfx_shieldStrength"));
            engine.addLayeredRenderingPlugin(shields);
            engine.getListenerManager().addListener(new ShieldHits(shields));
            BattleLog.add(engine, shields::toString);
        } catch (RuntimeException | LinkageError e) {
            LOG.error("Ships keep the game's own shields in this battle", e);
        }
    }
}
