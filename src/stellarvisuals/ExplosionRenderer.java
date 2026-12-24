package stellarvisuals;

import java.util.EnumSet;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.ViewportAPI;
import org.apache.log4j.Logger;

/** Moves and draws all explosions of a battle. */
final class ExplosionRenderer extends BaseCombatLayeredRenderingPlugin {

    private static final Logger LOG = Global.getLogger(ExplosionRenderer.class);

    /** Above ships, but below missiles and shots, so the fight can still be read. */
    private static final CombatEngineLayers SMOKE = CombatEngineLayers.BELOW_INDICATORS_LAYER;
    /** Where the game draws the flares of its own ship explosions. */
    private static final CombatEngineLayers FIRE = CombatEngineLayers.ABOVE_PARTICLES_LOWER;

    private final CombatEngineAPI engine;
    private final ExplosionFx fx;
    private final DeathWatch deaths;
    private final FxBatch batch = new FxBatch();
    private final int smokeTexture = texture("smoke");
    private final int fireTexture = texture("fire");
    private final int lightTexture = texture("light");
    private boolean logged = false;

    ExplosionRenderer(CombatEngineAPI engine, ExplosionFx fx, DeathWatch deaths) {
        this.engine = engine;
        this.fx = fx;
        this.deaths = deaths;
    }

    private static int texture(String name) {
        return Global.getSettings().getSprite("svfx_fx", name).getTextureId();
    }

    @Override
    public EnumSet<CombatEngineLayers> getActiveLayers() {
        return EnumSet.of(SMOKE, FIRE);
    }

    @Override
    public float getRenderRadius() {
        return 1e7f; // always on screen
    }

    // Not called while the game is paused.
    @Override
    public void advance(float amount) {
        fx.advance(amount);
        deaths.advance(amount);
        if (!logged && engine.isCombatOver()) {
            logged = true;
            LOG.info(deaths + ", most particles at once: " + fx.smoke.peak() + " smoke, " + fx.fire.peak() + " fire, "
                    + fx.light.peak() + " light");
        }
    }

    @Override
    public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        int fire = layer == FIRE && !fx.fire.isEmpty() ? FireShader.program() : 0;
        batch.begin(viewport.getLLX(), viewport.getLLY(), viewport.getVisibleWidth(), viewport.getVisibleHeight(),
                viewport.getAlphaMult());
        try {
            if (layer == SMOKE) {
                batch.drawSmoke(fx.smoke, smokeTexture);
            } else {
                batch.drawFire(fx.fire, fireTexture, fire);
                batch.drawLight(fx.light, lightTexture);
            }
        } finally {
            batch.end();
        }
    }
}
