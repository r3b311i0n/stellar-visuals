package stellarvisuals;

import java.util.EnumSet;

import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.ViewportAPI;

/** Moves and draws the hits, muzzle flashes and the light at beams of a battle. */
final class WeaponEffects extends BaseCombatLayeredRenderingPlugin {

    private static final CombatEngineLayers SMOKE = CombatEngineLayers.ABOVE_SHIPS_LAYER;
    /** Beside the game's own hit glow, which it draws just before. */
    private static final CombatEngineLayers LIGHT = CombatEngineLayers.ABOVE_PARTICLES_LOWER;

    private final CombatEngineAPI engine;
    private final WeaponFx fx;
    private final HitListener hits;
    private final MuzzleWatch muzzles;
    /** Null if the player has turned off flashes. */
    private final BeamWatch beams;
    private final FxBatch batch = new FxBatch();
    private boolean broken = false;
    private final int smokeTexture = FlameShader.texture("smoke");
    private final int lightTexture = FlameShader.texture("light");

    WeaponEffects(CombatEngineAPI engine, WeaponFx fx, HitListener hits, MuzzleWatch muzzles, BeamWatch beams) {
        this.engine = engine;
        this.fx = fx;
        this.hits = hits;
        this.muzzles = muzzles;
        this.beams = beams;
        BattleLog.add(engine, () -> hits + ", " + muzzles + (beams == null ? "" : ", " + beams) + ", most particles at once: " + fx);
    }

    @Override
    public EnumSet<CombatEngineLayers> getActiveLayers() {
        return EnumSet.of(SMOKE, LIGHT);
    }

    @Override
    public float getRenderRadius() {
        return 1e7f; // always on screen
    }

    // Not called while the game is paused.
    @Override
    public void advance(float amount) {
        if (broken) {
            return;
        }
        try {
            fx.zoom(engine.getViewport().getViewMult());
            fx.advance(amount);
            hits.advance(amount);
            if (beams != null) {
                beams.advance(amount);
            }
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    @Override
    public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (broken) {
            return;
        }
        try {
            draw(layer, viewport);
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    private void giveUp(Throwable e) {
        broken = true;
        hits.giveUp(e); // also gives the game's glow its size back
        muzzles.giveUp(e);
    }

    private void draw(CombatEngineLayers layer, ViewportAPI viewport) {
        if (layer == SMOKE) {
            hits.followShips();
        } else {
            hits.followShields();
        }
        batch.begin(viewport.getLLX(), viewport.getLLY(), viewport.getVisibleWidth(), viewport.getVisibleHeight(),
                viewport.getAlphaMult());
        try {
            if (layer == SMOKE) {
                fx.drawSmoke(batch, smokeTexture);
            } else {
                fx.drawLight(batch, lightTexture);
                if (beams != null) {
                    batch.drawLight(beams.look(), lightTexture);
                }
            }
        } finally {
            batch.end();
        }
    }
}
