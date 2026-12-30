package stellarvisuals;

import java.awt.Color;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import com.fs.graphics.util.GLListManager;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.RingBandAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.campaign.RingBand;
import com.fs.starfarer.combat.CombatViewport;
import org.apache.log4j.Logger;

/**
 * Lights the rings around Gargantuas in a warm colour. The game tints rings with the light of the system's main
 * star and ignores their own colour, so rings around black holes are usually purplish.
 *
 * Light colours are saved, so ours is only set while the rings are being drawn: call warm() right before and
 * restore() right after.
 */
final class RingLight {

    private static final Logger LOG = Global.getLogger(RingLight.class);

    private static final Color WARM = new Color(255, 172, 104);

    /** After this long without a call, the game may have drawn the rings without us. */
    private static final long GAP_NANOS = 500_000_000L;

    private List<PlanetAPI> gargantuas = List.of(); // those drawn in this frame
    private final Map<RingBandAPI, Color> originals = new IdentityHashMap<>();
    private Set<RingBandAPI> lastWarmed = Set.of();
    private long lastTime;
    private boolean cacheSuspended = false, wasSuspended = false, broken = false;

    /** @param gargantuas may be empty, which gives rings that were warm before their own light back */
    void warm(LocationAPI location, List<PlanetAPI> gargantuas) {
        if (broken) {
            return;
        }
        try {
            this.gargantuas = gargantuas;
            warm(location);
            refreshCache();
        } catch (RuntimeException | LinkageError e) {
            broken = true;
            this.gargantuas = List.of();
            restore();
            LOG.error("Rings around Gargantuas have the game's light until a game is loaded again", e);
        }
    }

    private void warm(LocationAPI location) {
        for (PlanetAPI star : gargantuas) {
            for (SectorEntityToken entity : location.getAllEntities()) {
                if (entity instanceof RingBandAPI ring && surrounds(ring, star) && ring.getLightColor() != null) {
                    Color light = ring.getLightColor();
                    if (originals.putIfAbsent(ring, light) == null) {
                        ring.setLightSource(ring.getLightSource(), warmed(light));
                    }
                }
            }
        }
    }

    /** Whether rings around this star are drawn in warm light. Correct from the layer of the rings until the next frame. */
    boolean isWarm(SectorEntityToken star) {
        return star instanceof PlanetAPI && gargantuas.contains(star);
    }

    void restore() {
        originals.forEach((ring, light) -> ring.setLightSource(ring.getLightSource(), light));
        originals.clear();
        wasSuspended = cacheSuspended;
        if (cacheSuspended) {
            GLListManager.suspend = false;
            cacheSuspended = false;
        }
    }

    /**
     * The game keeps the tint of spiral rings for as long as they stay on screen, and after a jump it draws them
     * before our renderer gets its first call. Suspending its cache for one frame makes it forget the old tint.
     */
    private void refreshCache() {
        Set<RingBandAPI> warmed = Collections.newSetFromMap(new IdentityHashMap<>());
        warmed.addAll(originals.keySet());

        long now = System.nanoTime();
        boolean outdated = !warmed.equals(lastWarmed) || (!warmed.isEmpty() && now - lastTime > GAP_NANOS);
        if (outdated && !GLListManager.suspend) {
            GLListManager.suspend = true;
            cacheSuspended = true;
        }
        lastWarmed = warmed;
        lastTime = now;
    }

    /**
     * Draws rings a second time, for their shadows. Right after the game has drawn them and restore() was called. In a frame without the game's
     * cache it has to stay off here too: otherwise the cache would keep the tint of this moment, which isn't warm.
     *
     * @param before called before each of them
     */
    void drawAgain(List<RingBandAPI> rings, ViewportAPI viewport, Consumer<RingBandAPI> before) {
        boolean usual = GLListManager.suspend;
        GLListManager.suspend = usual || wasSuspended;
        try {
            for (RingBandAPI ring : rings) {
                before.accept(ring);
                ((RingBand) ring).render(CampaignEngineLayers.RINGS, (CombatViewport) viewport);
            }
        } finally {
            GLListManager.suspend = usual;
        }
    }

    /** In close binaries, the accretion disk surrounds the point both stars orbit instead of the black hole. */
    private static boolean surrounds(RingBandAPI ring, PlanetAPI star) {
        SectorEntityToken focus = ring.getFocus();
        return focus == star
                || (ring.isSpiral() && !(focus instanceof PlanetAPI) && focus == star.getOrbitFocus());
    }

    /** Our hue at the original brightness. */
    static Color warmed(Color light) {
        float brightness = Math.max(light.getRed(), Math.max(light.getGreen(), light.getBlue())) / 255f;
        return new Color(Math.round(WARM.getRed() * brightness), Math.round(WARM.getGreen() * brightness),
                Math.round(WARM.getBlue() * brightness), light.getAlpha());
    }
}
