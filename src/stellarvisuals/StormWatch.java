package stellarvisuals;

import java.util.List;
import java.util.Random;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.impl.campaign.terrain.HyperStormBoost;
import com.fs.starfarer.api.impl.campaign.terrain.HyperspaceTerrainPlugin;
import com.fs.starfarer.api.impl.campaign.terrain.HyperspaceTerrainPlugin.CellStateTracker;

/**
 * Tells StormBolts what the storms in hyperspace do. It only reads: storms, strikes, damage and thunder are the game's, and cells, fleets
 * and their memory are part of the save. So never call newBurst, setWait, setNumBursts, stop or advance on a flicker, or addScript here.
 */
final class StormWatch implements StormBolts.Ground {

    /** Units outside the view. The longest bolts reach 250 units from the middle of their cell, a cloud is drawn up to 63 units off it. */
    private static final float CELLS = 330f, FLEETS = 450f;
    /** After a longer gap, in seconds, everything may have changed. */
    private static final float GAP = 0.5f;

    final StormBolts bolts = new StormBolts();
    private final FleetShips ships = new FleetShips();
    private HyperspaceTerrainPlugin storms;
    private int[][] tiles;
    private CellStateTracker[][] cells;
    /** Middle of the first tile, and the size of all. */
    private float left, low, size;

    /** @param seconds since the last call, 0 while paused */
    void read(HyperspaceTerrainPlugin plugin, LocationAPI hyperspace, ViewportAPI view, float seconds) {
        if (plugin != storms || seconds > GAP) {
            clear();
            storms = plugin;
        }
        tiles = plugin.getTiles();
        cells = plugin.getActiveCells();
        float[] first = plugin.getTileCenter(0, 0);
        left = first[0];
        low = first[1];
        size = plugin.getTileSize();

        bolts.begin(seconds);
        float passed = Global.getSector().getClock().convertToDays(seconds) * 7f; // as in CellStateTracker.advance
        int fromI = Math.max(0, column(view.getLLX() - CELLS)), toI = Math.min(cells.length - 1, column(view.getLLX() + view.getVisibleWidth() + CELLS));
        int fromJ = Math.max(0, row(view.getLLY() - CELLS)), toJ = Math.min(cells[0].length - 1, row(view.getLLY() + view.getVisibleHeight() + CELLS));
        for (int i = fromI; i <= toI; i++) {
            for (int j = fromJ; j <= toJ; j++) {
                CellStateTracker cell = cells[i][j];
                if (cell != null && cell.flicker != null && cell.isStorming()) {
                    float[] cloud = middle(i, j);
                    bolts.cell(i, j, cloud[0], cloud[1], cell.flicker.getAngle(), cell.flicker.getWait(), cell.flicker.getNumBursts(),
                            cell.flicker.getBrightness(), passed, this);
                }
            }
        }
        for (CampaignFleetAPI fleet : hyperspace.getFleets()) {
            float alpha = fleet.isHidden() ? 0f : fleet.getSensorFaderBrightness() * fleet.getSensorContactFaderBrightness();
            if (alpha > 0f && view.isNearViewport(fleet.getLocation(), FLEETS)) { // never show where an unseen fleet is
                fleet(fleet, alpha);
            }
        }
        bolts.finish();
        ships.forgetWithoutLine(bolts);
    }

    private void fleet(CampaignFleetAPI fleet, float alpha) {
        // For each stroke that hits a fleet the game adds a script that pushes it. The last one is the newest
        Object newest = null;
        List<EveryFrameScript> scripts = fleet.getScripts();
        for (int i = scripts.size() - 1; i >= 0 && newest == null; i--) {
            newest = scripts.get(i) instanceof HyperStormBoost ? scripts.get(i) : null;
        }
        MemoryAPI memory = fleet.getMemoryWithoutUpdate();
        if (bolts.struck(fleet, newest, memory.getExpire(HyperspaceTerrainPlugin.STORM_STRIKE_TIMEOUT_KEY))) {
            CellStateTracker cell = strikingCell(fleet);
            if (cell != null) {
                strike(fleet, cell);
            }
        }
        float[] start = bolts.startOf(fleet);
        float[] end = start == null ? null : ships.end(fleet, start[0], start[1]);
        if (end != null) {
            bolts.follow(fleet, end[0], end[1], alpha);
        }
    }

    private void strike(CampaignFleetAPI fleet, CellStateTracker cell) {
        // Two fleets in the same cloud get different lines
        long flash = StormBolts.flash(cell.flicker.getAngle(), cell.i, cell.j) * 31L + fleet.getId().hashCode();
        if (!bolts.takesNew(fleet, flash)) {
            bolts.strike(fleet, flash, 0f, 0f, 0f, 0f); // only another stroke of the same line
            return;
        }
        float[] cloud = middle(cell.i, cell.j);
        ships.choose(fleet, cloud[0], cloud[1], flash);
        float[] end = ships.end(fleet, cloud[0], cloud[1]);
        if (end != null) {
            float[] start = StormBolts.startNear(cloud[0], cloud[1], end[0], end[1]);
            bolts.strike(fleet, flash, start[0], start[1], end[0], end[1]);
        }
    }

    /** The cell the fleet is in, as in HyperspaceTerrainPlugin.applyEffect. If it has just left that one, the brightest next to it. */
    private CellStateTracker strikingCell(CampaignFleetAPI fleet) {
        CellStateTracker cell = storms.getCellAt(fleet, 0f);
        if (light(cell) > 0f) {
            return cell;
        }
        CellStateTracker best = null;
        int column = column(fleet.getLocation().x), row = row(fleet.getLocation().y);
        for (int i = Math.max(0, column - 1); i <= Math.min(cells.length - 1, column + 1); i++) {
            for (int j = Math.max(0, row - 1); j <= Math.min(cells[0].length - 1, row + 1); j++) {
                if (light(cells[i][j]) > light(best)) {
                    best = cells[i][j];
                }
            }
        }
        return best;
    }

    private static float light(CellStateTracker cell) {
        return cell == null || cell.flicker == null || !cell.isStorming() || cell.flicker.getWait() > 0f ? 0f : cell.flicker.getBrightness();
    }

    /** Middle of a cloud as it is drawn. The game moves each one by its own amount, see HyperspaceTerrainPlugin.renderSubArea. */
    private float[] middle(int i, int j) {
        Random random = new Random((long) (i + (float) j * tiles.length) * 1000000);
        random.nextFloat();
        return new float[] {left + size * i + SHIFT * (random.nextFloat() - 0.5f), low + size * j + SHIFT * (random.nextFloat() - 0.5f)};
    }

    private static final float SHIFT = 125f;

    private int column(float x) {
        return Math.round((x - left) / size);
    }

    private int row(float y) {
        return Math.round((y - low) / size);
    }

    private boolean inside(int i, int j) {
        return i >= 0 && j >= 0 && i < tiles.length && j < tiles[0].length;
    }

    @Override
    public boolean cloud(float x, float y) {
        int i = column(x), j = row(y);
        return inside(i, j) && tiles[i][j] >= 0;
    }

    @Override
    public boolean storm(float x, float y) {
        int i = column(x), j = row(y);
        return inside(i, j) && cells[i][j] != null && cells[i][j].isStorming();
    }

    void clear() {
        bolts.clear();
        ships.clear();
        storms = null;
    }
}
