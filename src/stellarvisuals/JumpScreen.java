package stellarvisuals;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.JumpPointAPI.JumpDestination;
import com.fs.starfarer.api.campaign.listeners.CampaignUIRenderingListener;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.campaign.CampaignState;
import com.fs.starfarer.campaign.fleet.CampaignFleet;
import lunalib.lunaSettings.LunaSettings;
import org.apache.log4j.Logger;

/**
 * The player's own way through a jump, instead of the game's static. LunaLib's layers aren't drawn while the map is black, so this is a
 * listener. Only add it as a transient one. It is called before the static is drawn, and below the status display.
 */
public class JumpScreen implements CampaignUIRenderingListener {

    private static final Logger LOG = Global.getLogger(JumpScreen.class);

    private final JumpFx.Passage passage = new JumpFx.Passage();
    private long last = 0L;
    private float seed = 0f;
    private boolean hyperspace = true, broken = false;

    @Override
    public void renderInUICoordsBelowUI(ViewportAPI viewport) {
        if (broken) {
            return;
        }
        try {
            long now = System.nanoTime();
            float seconds = Math.min(0.1f, (now - last) / 1e9f);
            last = now;
            CampaignFleetAPI fleet = Global.getSector().getPlayerFleet();
            boolean jumping = fleet != null && fleet.isInHyperspaceTransition();
            float at = passage.follow(jumping, Global.getSector().getCurrentLocation(), viewport.getAlphaMult(), seconds);
            if (at < 0f) {
                seed = (now >>> 20) % 997 / 997f;
            }
            if (at < 0f || Boolean.FALSE.equals(LunaSettings.getBoolean(StellarVisualsPlugin.MOD_ID, "svfx_jumpScreen")) || JumpRenderer.batch() == null) {
                return; // the static begins in the first frame in which the map gets darker, so never before this
            }
            draw(fleet, viewport, at);
            if (Global.getSector().getCampaignUI() instanceof CampaignState screen) {
                screen.showNoise(0.01f, 0.01f, 0f); // only jumps use the static. The next one sets its own values again
            }
        } catch (RuntimeException | LinkageError e) {
            broken = true;
            LOG.error("Jumps of the player show the game's static until a game is loaded again", e);
        }
    }

    private void draw(CampaignFleetAPI fleet, ViewportAPI viewport, float at) {
        float x = 0.5f, y = 0.5f, radius = 0.07f;
        if (fleet != null) {
            JumpDestination aim = ((CampaignFleet) fleet).getJumpDestination();
            if (aim != null && aim.getDestination() != null && aim.getDestination().getContainingLocation() != null) {
                hyperspace = aim.getDestination().getContainingLocation().isHyperspace();
            }
            x = clamp((fleet.getLocation().x - viewport.getLLX()) / viewport.getVisibleWidth());
            y = clamp((fleet.getLocation().y - viewport.getLLY()) / viewport.getVisibleHeight());
            radius = (fleet.getRadius() + 30f) / viewport.getVisibleHeight();
        }
        JumpBatch batch = JumpRenderer.batch();
        batch.begin(1f, 1f);
        try {
            batch.drawScreen(x, y, radius, at, seed, JumpRenderer.sky(hyperspace), !hyperspace); // see sky()
        } finally {
            batch.end();
        }
    }

    private static float clamp(float share) {
        return Math.max(0f, Math.min(1f, share));
    }

    @Override
    public void renderInUICoordsAboveUIBelowTooltips(ViewportAPI viewport) {
    }

    @Override
    public void renderInUICoordsAboveUIAndTooltips(ViewportAPI viewport) {
    }
}
