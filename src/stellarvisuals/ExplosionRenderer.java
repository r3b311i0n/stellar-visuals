package stellarvisuals;

import java.util.EnumSet;

import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.ViewportAPI;

/** Moves and draws all explosions of a battle. */
final class ExplosionRenderer extends BaseCombatLayeredRenderingPlugin {

    /** Above ships, but below missiles and shots, so the fight can still be read. For smoke and the dense fire of ships. */
    private static final CombatEngineLayers DENSE = CombatEngineLayers.BELOW_INDICATORS_LAYER;
    /** Where the game draws the flares of its own ship explosions. For flashes, sparks and the quick fire of blasts. */
    private static final CombatEngineLayers LIGHT = CombatEngineLayers.ABOVE_PARTICLES_LOWER;

    private final ExplosionFx ships, blasts, missiles;
    private final DeathWatch deathWatch;
    private final MissileWatch missileWatch;
    private final BlastWatch blastWatch;
    private final FxBatch batch = new FxBatch();
    private boolean broken = false;
    private final int smokeTexture = FlameShader.texture("smoke");
    private final int fireTexture = FlameShader.texture("fire");
    private final int lightTexture = FlameShader.texture("light");
    private final int blazeTexture = FlameShader.texture("blaze");
    private final int piecesTexture = FlameShader.texture("pieces");
    private final int boilTexture = FlameShader.texture("boil");

    ExplosionRenderer(CombatEngineAPI engine, ExplosionFx ships, DeathWatch deathWatch, ExplosionFx blasts, ExplosionFx missiles,
                      MissileWatch missileWatch) {
        this.ships = ships;
        this.blasts = blasts;
        this.missiles = missiles;
        this.deathWatch = deathWatch;
        this.missileWatch = missileWatch;
        this.blastWatch = new BlastWatch(engine, blasts);
        BattleLog.add(engine, () -> deathWatch + ", most particles at once: " + ships);
        BattleLog.add(engine, () -> blastWatch + ", most particles at once: " + blasts);
        BattleLog.add(engine, () -> missileWatch + ", most particles at once: " + missiles);
    }

    @Override
    public EnumSet<CombatEngineLayers> getActiveLayers() {
        return EnumSet.of(DENSE, LIGHT);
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
            ships.advance(amount);
            blasts.advance(amount);
            missiles.advance(amount);
            deathWatch.advance(amount);
            missileWatch.advance();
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

    /** From now on nobody may hide the game's explosions. */
    private void giveUp(Throwable e) {
        broken = true;
        deathWatch.giveUp(e);
        missileWatch.giveUp(e);
    }

    private void draw(CombatEngineLayers layer, ViewportAPI viewport) {
        if (layer == DENSE) {
            blastWatch.lookForNew(viewport);
        }
        int program = FlameShader.FIRE.program(); // also while nothing burns: loading takes a moment, better now than at the first hit
        int blaze = FlameShader.BLAZE.program();
        batch.begin(viewport.getLLX(), viewport.getLLY(), viewport.getVisibleWidth(), viewport.getVisibleHeight(),
                viewport.getAlphaMult());
        try {
            if (layer == DENSE) {
                batch.drawSmoke(ships.smoke, smokeTexture);
                batch.drawSmoke(blasts.smoke, smokeTexture);
                batch.drawSmoke(missiles.smoke, smokeTexture);
                batch.drawBlaze(ships.blaze, blazeTexture, boilTexture, lightTexture, piecesTexture, blaze);
            } else {
                batch.drawFire(ships.fire, fireTexture, true, program);
                batch.drawFire(blasts.fire, fireTexture, false, program); // the game draws a flash of its own
                batch.drawFire(missiles.fire, fireTexture, true, program); // many at one place must not add up to white
                batch.drawLight(ships.light, lightTexture);
                batch.drawFlash(ships.blaze, lightTexture);
                batch.drawLight(blasts.light, lightTexture);
                batch.drawLight(missiles.light, lightTexture);
            }
        } finally {
            batch.end();
        }
    }
}
