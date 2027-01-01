package stellarvisuals;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

/**
 * Shadows of planets and moons on their rings and on each other, with svfx_shadow.frag. ShadowRenderer finds the families. Shared with the
 * preview tool, so no game classes in here.
 * <p>
 * The stars and all bodies are in the plane of the map. How long and how soft a shadow is follows from the size of the star: its core ends
 * where the star looks larger than the body.
 * <p>
 * Bands of a ring overlap, up to four of them. Black painted over each would make the soft edges far too dark. So the sky from before the
 * rings is put back, the rings are drawn over it in black, and then the lit rings come back wherever there is light.
 * <p>
 * The air of a planet is see-through as well. Black over it would show as a dark circle before a nebula, so it fades into what lay behind the
 * planets.
 */
public final class Shadow {

    /** How much of the light a full shadow takes away, if the setting is missing. Chosen by the user in the game (2026-12-31), after 0.85 on films. */
    public static final float DARK = 0.7f;

    /** The same as in svfx_shadow.frag. */
    static final int SUNS = 3, BODIES = 8;

    /** The bright part of the disc around a black hole, in radii. That is where its light comes from. */
    public static final float DISC = 2.5f;

    /** Below this share of the light, a star casts no shadow of its own. */
    private static final float FAINT = 0.04f;

    /** @param share of the light of all stars, from 0 to 1 */
    public record Sun(float x, float y, float radius, float share) {}

    public record Body(float x, float y, float radius) {}

    private final int program;
    private final int uPart, uToMap, uCorner, uSuns, uBodies, uCount, uStrength, uWorld, uLight, uPicture, uScreen;
    private final ScreenCopy ground = new ScreenCopy(false), sky = new ScreenCopy(false), lit = new ScreenCopy(false);
    private final int[] view = new int[4];
    private final IntBuffer values = BufferUtils.createIntBuffer(16);
    private final FloatBuffer matrix = BufferUtils.createFloatBuffer(16);
    private final FloatBuffer sunValues = BufferUtils.createFloatBuffer(4 * SUNS), bodyValues = BufferUtils.createFloatBuffer(3 * BODIES);

    /** @param program svfx_shadow.vert with svfx_shadow.frag */
    public Shadow(int program) {
        this.program = program;
        uPart = GL20.glGetUniformLocation(program, "part");
        uToMap = GL20.glGetUniformLocation(program, "toMap");
        uCorner = GL20.glGetUniformLocation(program, "corner");
        uSuns = GL20.glGetUniformLocation(program, "suns");
        uBodies = GL20.glGetUniformLocation(program, "bodies");
        uCount = GL20.glGetUniformLocation(program, "count");
        uStrength = GL20.glGetUniformLocation(program, "strength");
        uWorld = GL20.glGetUniformLocation(program, "world");
        uLight = GL20.glGetUniformLocation(program, "light");
        uPicture = GL20.glGetUniformLocation(program, "picture");
        uScreen = GL20.glGetUniformLocation(program, "screen");
    }

    // ---------------------------------------------------------------- the rule

    /** Gives each star its share of the light at a place. @param stars their shares don't matter */
    public static List<Sun> shares(List<Sun> stars, float x, float y) {
        double all = 0;
        for (Sun s : stars) {
            all += light(s, x, y);
        }
        List<Sun> shared = new ArrayList<>();
        for (Sun s : stars) {
            float share = (float) (light(s, x, y) / all);
            if (share >= FAINT) {
                shared.add(new Sun(s.x, s.y, s.radius, share));
            }
        }
        shared.sort(Comparator.comparingDouble(s -> -s.share));
        return shared.size() > SUNS ? shared.subList(0, SUNS) : shared;
    }

    private static double light(Sun s, float x, float y) {
        double dx = s.x - x, dy = s.y - y;
        return s.radius * s.radius / Math.max(1, dx * dx + dy * dy);
    }

    /**
     * How much of the light is hidden from a place, from 0 to 1. The same as in the shader.
     *
     * @param z height above the map
     */
    public static float hidden(float x, float y, float z, List<Sun> suns, List<Body> bodies) {
        double all = 0;
        for (Sun s : suns) {
            double sx = s.x - x, sy = s.y - y, far = Math.sqrt(sx * sx + sy * sy + z * z), a = s.radius / far, open = 1;
            for (Body body : bodies) {
                double bx = body.x - x, by = body.y - y, near = Math.sqrt(bx * bx + by * by + z * z);
                if (bx * sx + by * sy + z * z <= 0 || near > far) {
                    continue;
                }
                double b = body.radius / near, c1 = z * (sy - by), c2 = z * (bx - sx), c3 = bx * sy - by * sx;
                double apart = Math.sqrt(c1 * c1 + c2 * c2 + c3 * c3) / (near * far), from = Math.abs(a - b);
                double t = Math.max(0, Math.min(1, (apart - from) / (a + b - from)));
                open *= 1 - (1 - t * t * (3 - 2 * t)) * Math.min(1, b * b / (a * a));
            }
            all += s.share * (1 - open);
        }
        return (float) all;
    }

    /**
     * Those whose shadow can fall on this body, the largest ones first. With them come those that its air touches on the screen, because they
     * hide what is behind it. None if there is no shadow.
     *
     * @param air how far its atmosphere reaches from the middle
     */
    public static List<Body> onWorld(Body world, float air, List<Sun> suns, List<Body> bodies) {
        List<Body> found = casters(world, world.radius, suns, bodies);
        for (Body b : found.isEmpty() ? found : bodies) {
            if (b != world && !found.contains(b) && Math.hypot(b.x - world.x, b.y - world.y) < air + b.radius) {
                found.add(b);
            }
        }
        return found.size() > BODIES ? found.subList(0, BODIES) : found;
    }

    /** Those whose shadow can fall on the rings around this body: first itself, then the largest ones. @param reach how far the rings reach from its middle */
    public static List<Body> onRings(Body middle, float reach, List<Sun> suns, List<Body> bodies) {
        List<Body> found = casters(middle, reach, suns, bodies);
        found.add(0, middle);
        return found.size() > BODIES ? found.subList(0, BODIES) : found;
    }

    private static List<Body> casters(Body on, float reach, List<Sun> suns, List<Body> bodies) {
        List<Body> found = new ArrayList<>();
        for (Body b : bodies) {
            if (b == on) {
                continue;
            }
            float dx = on.x - b.x, dy = on.y - b.y;
            for (Sun s : suns) {
                float ax = b.x - s.x, ay = b.y - s.y, far = (float) Math.sqrt(ax * ax + ay * ay);
                float behind = (dx * ax + dy * ay) / far, beside = Math.abs(dx * ay - dy * ax) / far;
                float widens = (s.radius + b.radius) / far; // a little more than its soft edge does
                // From 1 on it touches the star on the map, and some of the light passes it in every direction
                if (widens >= 1f || behind > -reach && beside < reach + (b.radius + (behind + reach) * widens) / (1f - widens)) {
                    found.add(b);
                    break;
                }
            }
        }
        found.sort(Comparator.comparingDouble(b -> -b.radius));
        return found;
    }

    // ---------------------------------------------------------------- drawing

    /** Keeps what is on the screen right before the planets are drawn. */
    public void keepGround() {
        keep(ground);
    }

    /**
     * Darkens a planet or moon that has just been drawn. Only after {@link #keepGround()} in the same frame.
     *
     * @param air      how far its atmosphere reaches from the middle
     * @param light    direction from which the game lights it, length 1. The third value points at the viewer
     * @param casters  see {@link #onWorld}
     * @param strength how much of the light a full shadow takes away, times how much of the map shows
     */
    public void drawWorld(Body world, float air, float[] light, List<Sun> suns, List<Body> casters, float strength) {
        if (casters.isEmpty() || suns.isEmpty()) {
            return;
        }
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_TEXTURE_BIT);
        try {
            begin(world.x, world.y, suns, casters, strength);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, ground.texture());
            float outer = Math.max(air, world.radius + 1.5f);
            GL20.glUniform1f(uPart, 0f);
            GL20.glUniform4f(uWorld, 0f, 0f, world.radius, outer);
            GL20.glUniform3f(uLight, light[0], light[1], light[2]);
            square(world.x, world.y, outer);
        } finally {
            GL20.glUseProgram(0);
            GL11.glPopAttrib();
        }
    }

    /** Keeps what is on the screen right before the rings are drawn. */
    public void keepSky() {
        keep(sky);
    }

    private void keep(ScreenCopy copy) {
        GL11.glPushAttrib(GL11.GL_TEXTURE_BIT);
        try {
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            readView();
            copy.take(view);
        } finally {
            GL11.glPopAttrib();
        }
    }

    /**
     * Darkens rings that have just been drawn. Only after {@link #keepSky()} in the same frame.
     *
     * @param x       middle of the rings
     * @param reach   how far they reach from there
     * @param casters see {@link #onRings}
     * @param rings   draws them once more, without a shader of its own, and all others that reach into the same square. {@link #next} comes before
     *                each of those that has another answer than the one before it
     */
    public void drawRings(float x, float y, float reach, List<Sun> suns, List<Body> casters, float strength, Runnable rings) {
        if (casters.isEmpty() || suns.isEmpty()) {
            return;
        }
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_TEXTURE_BIT);
        try {
            begin(x, y, suns, casters, strength);
            lit.take(view);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, sky.texture());
            GL20.glUniform1f(uPart, 1f);
            square(x, y, reach);
            GL20.glUniform1f(uPart, 2f);
            rings.run();
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, lit.texture());
            GL20.glUniform1f(uPart, 3f);
            square(x, y, reach);
        } finally {
            GL20.glUseProgram(0);
            GL11.glPopAttrib();
        }
    }

    /** Only while {@link #drawRings} draws them again. @param shaded false for rings that no shadow falls on, which keep their light */
    public void next(boolean shaded) {
        GL20.glUniform1f(uPart, shaded ? 2f : 4f);
    }

    /** @param x and y become the middle of everything the shader works with, which keeps its numbers small */
    private void begin(float x, float y, List<Sun> suns, List<Body> casters, float strength) {
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL20.glUseProgram(program);
        GL20.glUniform1i(uPicture, 0);
        GL20.glUniform1f(uStrength, strength);
        placeScreen(x, y);

        sunValues.clear();
        for (Sun s : suns) {
            sunValues.put(s.x - x).put(s.y - y).put(s.radius).put(s.share);
        }
        sunValues.position(0);
        bodyValues.clear();
        for (Body b : casters) {
            bodyValues.put(b.x - x).put(b.y - y).put(b.radius);
        }
        bodyValues.position(0);
        GL20.glUniform4(uSuns, sunValues);
        GL20.glUniform3(uBodies, bodyValues);
        GL20.glUniform2f(uCount, suns.size(), casters.size());
    }

    private void readView() {
        values.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, values);
        values.get(view);
    }

    /** Tells the shader where on the map each pixel is, because rings bring their own coordinates. */
    private void placeScreen(float x, float y) {
        readView();
        float[] m = read(GL11.GL_MODELVIEW_MATRIX), p = read(GL11.GL_PROJECTION_MATRIX);
        // From the map to the screen, -1 to 1: two axes and the place of (x, y)
        double ax = p[0] * m[0] + p[4] * m[1], ay = p[1] * m[0] + p[5] * m[1];
        double bx = p[0] * m[4] + p[4] * m[5], by = p[1] * m[4] + p[5] * m[5];
        double mx = m[0] * (double) x + m[4] * (double) y + m[12], my = m[1] * (double) x + m[5] * (double) y + m[13];
        double cx = p[0] * mx + p[4] * my + p[12], cy = p[1] * mx + p[5] * my + p[13], det = ax * by - ay * bx;
        double right = 2.0 / view[2], up = 2.0 / view[3];
        GL20.glUniform4f(uToMap, (float) (by * right / det), (float) (-ay * right / det), (float) (-bx * up / det), (float) (ax * up / det));
        double dx = -1 - cx, dy = -1 - cy;
        GL20.glUniform4f(uCorner, (float) ((by * dx - bx * dy) / det), (float) ((ax * dy - ay * dx) / det), view[0], view[1]);
        GL20.glUniform2f(uScreen, 1f / view[2], 1f / view[3]);
    }

    private float[] read(int name) {
        matrix.clear();
        GL11.glGetFloat(name, matrix);
        float[] m = new float[16];
        matrix.get(m);
        return m;
    }

    private static void square(float x, float y, float half) {
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex2f(x - half, y - half);
        GL11.glVertex2f(x + half, y - half);
        GL11.glVertex2f(x + half, y + half);
        GL11.glVertex2f(x - half, y + half);
        GL11.glEnd();
    }
}
