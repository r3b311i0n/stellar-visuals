package stellarvisuals;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import org.apache.log4j.Logger;

/**
 * Writes what our effects counted into the log, once per fight.
 *
 * Only a battle that ends by itself tells us so. After a simulation, or if the player claims victory in the menu, nothing of
 * ours is called again. So the text is kept up to date during the fight, and what is left of it gets written as soon as the
 * campaign, the title screen or the next fight appears. Only text is kept: a ship or an engine in a static field would keep the
 * whole battle in memory.
 */
public class BattleLog extends BaseEveryFrameCombatPlugin {

    private static final Logger LOG = Global.getLogger(BattleLog.class);

    private static final String KEY = "svfx_log";
    /** Frames between two updates of the text. */
    private static final int PAUSE = 60;

    /** Of a fight that is running, or ended without telling us. */
    private static List<String> unwritten = List.of();

    /** Null once the fight is over and written down. */
    private CombatEngineAPI engine;
    private int frames = 0;

    /** @param line describes what an effect has done so far in this battle */
    static void add(CombatEngineAPI engine, Supplier<String> line) {
        lines(engine).add(line);
    }

    @SuppressWarnings("unchecked")
    private static List<Supplier<String>> lines(CombatEngineAPI engine) {
        return (List<Supplier<String>>) engine.getCustomData().computeIfAbsent(KEY, key -> new ArrayList<Supplier<String>>());
    }

    /** Call it when no fight is running. */
    static void writeRest() {
        for (String line : unwritten) {
            LOG.info(line);
        }
        unwritten = List.of();
    }

    @Override
    public void init(CombatEngineAPI engine) {
        this.engine = engine;
        writeRest();
    }

    // Also called while the game is paused. The last seconds of a battle can pass that way.
    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (engine == null || Global.getCurrentState() == GameState.TITLE) { // ships also fight behind the title screen
            return;
        }
        boolean over = engine.isCombatOver();
        if (!over && frames++ % PAUSE != 0) {
            return;
        }
        List<String> text = new ArrayList<>();
        String fight = engine.isSimulation() ? "Simulation" : engine.isMission() ? "Mission" : "Battle";
        text.add(fight + " of " + Math.round(engine.getTotalElapsedTime(false)) + " s:");
        for (Supplier<String> line : lines(engine)) {
            text.add(line.get());
        }
        unwritten = text;
        if (over) {
            engine = null;
            writeRest();
        }
    }
}
