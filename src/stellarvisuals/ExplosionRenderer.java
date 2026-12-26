package stellarvisuals;

import java.util.EnumSet;

import com.fs.starfarer.api.Global;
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

    private final ExplosionFx ships, blasts;
    private final DeathWatch deathWatch;
    private final BlastWatch blastWatch;
    private final FxBatch batch = new FxBatch();
    private final int smokeTexture = texture("smoke");
    private final int fireTexture = texture("fire");
    private final int lightTexture = texture("light");
    private final int blazeTexture = texture("blaze");
    private final int piecesTexture = texture("pieces");
    private final int boilTexture = texture("boil");

    ExplosionRenderer(CombatEngineAPI engine, ExplosionFx ships, DeathWatch deathWatch, ExplosionFx blasts) {
        this.ships = ships;
        this.blasts = blasts;
        this.deathWatch = deathWatch;
        this.blastWatch = new BlastWatch(engine, blasts);
        BattleLog.add(engine, () -> deathWatch + ", most particles at once: " + ships);
        BattleLog.add(engine, () -> blastWatch + ", most particles at once: " + blasts);
    }

    private static int texture(String name) {
        return Global.getSettings().getSprite("svfx_fx", name).getTextureId();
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
        ships.advance(amount);
        blasts.advance(amount);
        deathWatch.advance(amount);
    }

    @Override
    public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (layer == DENSE) {
            blastWatch.lookForNew(viewport);
        }
        int program = FireShader.FIRE.program(); // also while nothing burns: loading takes a moment, better now than at the first hit
        int blaze = FireShader.BLAZE.program();
        batch.begin(viewport.getLLX(), viewport.getLLY(), viewport.getVisibleWidth(), viewport.getVisibleHeight(),
                viewport.getAlphaMult());
        try {
            if (layer == DENSE) {
                batch.drawSmoke(ships.smoke, smokeTexture);
                batch.drawSmoke(blasts.smoke, smokeTexture);
                batch.drawBlaze(ships.blaze, blazeTexture, boilTexture, lightTexture, piecesTexture, blaze);
            } else {
                batch.drawFire(ships.fire, fireTexture, true, program);
                batch.drawFire(blasts.fire, fireTexture, false, program); // the game draws a flash of its own
                batch.drawLight(ships.light, lightTexture);
                batch.drawFlash(ships.blaze, lightTexture);
                batch.drawLight(blasts.light, lightTexture);
            }
        } finally {
            batch.end();
        }
    }
}
