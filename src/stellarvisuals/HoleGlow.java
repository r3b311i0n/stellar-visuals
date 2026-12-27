package stellarvisuals;

import java.awt.Color;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.JumpPointAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.PlanetSpecAPI;
import com.fs.starfarer.api.campaign.RenderingAffectedByAbyssalDepth;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.vector.Vector2f;

/**
 * Gives a black hole its glow back wherever our animated disc isn't drawn. Our planets.json makes the game's glow much
 * weaker, because it would drown the disc. This draws the missing part on top: both are additive, so together they look
 * exactly like the game's, or gold for a Gargantua in hyperspace. It never changes the star.
 */
final class HoleGlow {

    /** The values in our planets.json. If a black hole has another one, a different mod chose it. */
    private static final Color WEAK_HALO = new Color(255, 170, 255, 30), WEAK_EDGE = new Color(255, 170, 255, 50);
    /** The game's colour for both. */
    private static final Color PURPLE = new Color(255, 170, 255);
    /** The same as in svfx_gargantua.frag. */
    private static final Color GOLD = new Color(255, 176, 87);

    private static final int SEGMENTS = 64;

    private HoleGlow() {
    }

    /** The wide glow. The game draws it above ships and planets. */
    static void drawHalo(PlanetAPI star, ViewportAPI viewport) {
        if (viewport.isNearViewport(star.getLocation(), haloSize(star))) {
            halo(star, star.getLocation(), 1f, viewport.getAlphaMult(), PURPLE);
        }
    }

    /** The bright band along the edge. The game draws it with the star itself. */
    static void drawEdge(PlanetAPI star, ViewportAPI viewport) {
        if (viewport.isNearViewport(star.getLocation(), haloSize(star))) {
            edge(star, star.getLocation(), 1f, viewport.getAlphaMult(), PURPLE);
        }
    }

    /** Both for the small copy of a star that marks its gravity well in hyperspace, see JumpPoint.render. */
    static void drawWell(JumpPointAPI well, PlanetAPI star, ViewportAPI viewport, boolean gold) {
        float scale = wellRadius(well, star) / star.getRadius();
        if (!viewport.isNearViewport(well.getLocation(), scale * haloSize(star))) {
            return;
        }
        float alpha = viewport.getAlphaMult();
        if (well instanceof RenderingAffectedByAbyssalDepth deep) {
            alpha *= deep.getAlphaMultFromAbyssalDepth(); // also hides the ones the player hasn't found
        }
        if (well.hasSensorProfile()) {
            alpha *= well.getSensorFaderBrightness();
        }
        if (alpha > 0f) {
            edge(star, well.getLocation(), scale, alpha, gold ? GOLD : PURPLE);
            halo(star, well.getLocation(), scale, alpha, gold ? GOLD : PURPLE);
        }
    }

    /** The size of the small copy. It depends on the gravity well, and hardly ever on the star. */
    private static float wellRadius(JumpPointAPI well, PlanetAPI star) {
        float width = Math.max(60f, Math.min(well.getRadius() - 10f, 0.85f * well.getRadius()));
        return Math.min(0.5f * width - 20f, 2f * star.getRadius());
    }

    private static float haloSize(PlanetAPI star) {
        return star.getRadius() * star.getSpec().getCoronaSize();
    }

    private static void halo(PlanetAPI star, Vector2f place, float scale, float alpha, Color wanted) {
        PlanetSpecAPI spec = star.getSpec();
        if (!WEAK_HALO.equals(spec.getCoronaColor()) || spec.getCoronaTexture() == null || spec.getCoronaSize() <= 1f) {
            return;
        }
        SpriteAPI halo = Global.getSettings().getSprite(spec.getCoronaTexture());
        halo.setAdditiveBlend();
        halo.setSize(2f * scale * haloSize(star), 2f * scale * haloSize(star));
        halo.setColor(missing(wanted, WEAK_HALO));
        halo.setAlphaMult(alpha);
        halo.renderAtCenter(place.x, place.y);
    }

    /** See Planet.renderSphere and renderAtmosphere. */
    private static void edge(PlanetAPI star, Vector2f place, float scale, float alpha, Color wanted) {
        PlanetSpecAPI spec = star.getSpec();
        if (!WEAK_EDGE.equals(spec.getAtmosphereColor()) || spec.getAtmosphereThickness() <= 0f) {
            return;
        }
        float width = scale * Math.max(star.getRadius() * spec.getAtmosphereThickness(), spec.getAtmosphereThicknessMin());
        float inner = scale * star.getRadius() - 0.4f * width, outer = inner + width;
        Color colour = missing(wanted, WEAK_EDGE);

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        try {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            Global.getSettings().getSprite("planets", "atmosphere2").bindTexture();
            GL11.glColor4ub((byte) colour.getRed(), (byte) colour.getGreen(), (byte) colour.getBlue(), (byte) (int) (255 * alpha));
            GL11.glBegin(GL11.GL_QUAD_STRIP);
            for (int i = 0; i <= SEGMENTS; i++) {
                double angle = 2 * Math.PI * (i % SEGMENTS) / SEGMENTS;
                float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
                GL11.glTexCoord2f(0f, 0f);
                GL11.glVertex2f(place.x + cos * inner, place.y + sin * inner);
                GL11.glTexCoord2f(0f, 0.99f);
                GL11.glVertex2f(place.x + cos * outer, place.y + sin * outer);
            }
            GL11.glEnd();
        } finally {
            GL11.glPopAttrib();
        }
    }

    /** What the weak glow needs on top to end up in the colour we want. */
    private static Color missing(Color wanted, Color weak) {
        float there = weak.getAlpha() / 255f;
        return new Color(Math.round(wanted.getRed() - there * weak.getRed()), Math.round(wanted.getGreen() - there * weak.getGreen()),
                Math.round(wanted.getBlue() - there * weak.getBlue()));
    }
}
