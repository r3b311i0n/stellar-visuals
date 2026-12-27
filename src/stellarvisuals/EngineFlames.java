package stellarvisuals;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import org.apache.log4j.Logger;

/**
 * Replaces the flames of engines in combat. ShipFlames and MissileFlames decide whose, FlameShape how large they are, and
 * FlameBatch draws them.
 */
public class EngineFlames extends BaseEveryFrameCombatPlugin {

    private static final Logger LOG = Global.getLogger(EngineFlames.class);

    @Override
    public void init(CombatEngineAPI engine) {
        if (engine == null) {
            return;
        }
        float strength = ModSettings.strength("svfx_engineStrength");
        try {
            boolean largeShips = ModSettings.isOn("svfx_enginesShips"), fighters = ModSettings.isOn("svfx_enginesFighters"),
                    modded = ModSettings.isOn("svfx_enginesModded");
            if (largeShips || fighters || modded) {
                ShipFlames ships = new ShipFlames(engine, largeShips, fighters, modded, strength);
                engine.addLayeredRenderingPlugin(ships);
                engine.getListenerManager().addListener(ships);
                BattleLog.add(engine, ships::toString);
            }
            if (ModSettings.isOn("svfx_enginesMissiles")) {
                MissileFlames missiles = new MissileFlames(engine, strength);
                engine.addLayeredRenderingPlugin(missiles);
                BattleLog.add(engine, missiles::toString);
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.error("Engines keep the game's own flames in this battle", e);
        }
    }
}
