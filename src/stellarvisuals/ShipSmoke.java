package stellarvisuals;

import java.util.Random;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import lunalib.lunaSettings.LunaSettings;
import org.apache.log4j.Logger;
import org.dark.shaders.util.GraphicsLibSettings;

/**
 * Lets badly damaged ships smoke where their armour is gone. HurtPlaces says where, HurtFx how it looks, and SmokeRenderer
 * looks at the ships and draws it. Guns that are knocked out smoke too, see GunSmokeRenderer and GunSmoke.
 */
public class ShipSmoke extends BaseEveryFrameCombatPlugin {

    private static final Logger LOG = Global.getLogger(ShipSmoke.class);

    @Override
    public void init(CombatEngineAPI engine) {
        if (engine == null) {
            return;
        }
        float hull = strength("svfx_hurtSmoke"), guns = strength("svfx_gunSmoke");
        if (hull > 0f) {
            try {
                engine.addLayeredRenderingPlugin(new SmokeRenderer(engine, new HurtFx(new Random(), hull)));
            } catch (RuntimeException | LinkageError e) {
                LOG.error("Damaged ships don't smoke in this battle", e);
            }
        }
        try {
            if (guns > 0f && GraphicsLibSettings.enableWeaponSmoke()) { // whoever turned that off wants no smoke at guns
                GunSmokeRenderer renderer = new GunSmokeRenderer(engine, new GunSmoke(new Random(), guns));
                engine.addLayeredRenderingPlugin(renderer);
                renderer.replaceOld();
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.error("Knocked out guns keep GraphicsLib's smoke in this battle", e);
        }
    }

    private static float strength(String setting) {
        Double value = LunaSettings.getDouble(StellarVisualsPlugin.MOD_ID, setting);
        return value == null ? 1f : value.floatValue();
    }
}
