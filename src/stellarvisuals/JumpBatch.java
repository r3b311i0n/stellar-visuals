package stellarvisuals;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

/**
 * Draws jumps with svfx_jump.frag. Copies of the screen from below and above the fleets let it bend space, and move a ship without touching
 * the game's own drawing of it. The preview uses this class too, so it must not know the game.
 */
public final class JumpBatch {

    /** Half the size of the square around an opening, in its radii, and around the ripple of a ship, in its half lengths. */
    private static final float OPENING = 3f, RIPPLE = 4f;
    /** The game's shaking copies reach this many units beyond the ship. */
    private static final float SHAKING = 8f;

    /** A picture of the sky, and the part of its texture that it takes up. */
    public record Sky(int texture, float wide, float high) {
    }

    private final int program;
    private final int uScreen, uOther, uBelow, uWindow, uFill, uPart, uSize, uTime, uAge, uCame, uSeed, uLight, uBright;
    private final int uAround, uSwaps, uOpen, uClosing, uPlace, uExtent, uTint;
    /** Copies of the screen without and with the fleets. */
    private int clean = 0, full = 0;
    private int copyWide = 0, copyHigh = 0;
    /** The part of the window that the game draws in. LWJGL wants room for 16 numbers. */
    private final int[] view = new int[4];
    private final IntBuffer values = BufferUtils.createIntBuffer(16);
    private float light, bright;
    private boolean checked = false;

    public JumpBatch(int program) {
        this.program = program;
        uScreen = at("screen");
        uOther = at("other");
        uBelow = at("below");
        uWindow = at("window");
        uFill = at("fill");
        uPart = at("part");
        uSize = at("size");
        uTime = at("time");
        uAge = at("age");
        uCame = at("came");
        uSeed = at("seed");
        uLight = at("light");
        uBright = at("bright");
        uAround = at("around_");
        uSwaps = at("swaps");
        uOpen = at("open");
        uClosing = at("closing");
        uPlace = at("place");
        uExtent = at("extent");
        uTint = at("tint");
    }

    /**
     * Always follow with {@link #end()}, in a finally block.
     *
     * @param light  how much of the map shows, from 0 to 1
     * @param bright strength of all that glows, 1 is the intended look
     */
    public void begin(float light, float bright) {
        this.light = light;
        this.bright = bright;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_TEXTURE_BIT);
        values.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, values);
        values.get(view);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
    }

    public void end() {
        GL20.glUseProgram(0);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glPopAttrib();
    }

    /** Below the fleets. @param sky what lies on the other side */
    public void drawOpenings(JumpFx fx, Sky sky) {
        if (fx.openings.isEmpty()) {
            return;
        }
        copy(false);
        for (int i = 0; i < 2 * fx.openings.size(); i++) {
            // First the space around all of them, then their insides and rims, or one wipes out another beside it
            JumpFx.Opening o = fx.openings.get(i % fx.openings.size());
            boolean around = i < fx.openings.size();
            if (!around && o.place != JumpFx.Place.SPACE) {
                continue;
            }
            use(0, clean, o.radius, o.age, o.seed, o.light * light);
            sky(sky);
            set(uAround, around ? 1f : 0f);
            set(uOpen, o.open);
            set(uClosing, 1f - JumpFx.left(o));
            set(uPlace, o.place.ordinal());
            set(uExtent, OPENING);
            square(o.x, o.y, o.radius, OPENING);
        }
    }

    /** Call it right before the fleets are drawn. */
    public void copyBelowShips(JumpFx fx) {
        if (!fx.ships.isEmpty()) {
            copy(false);
        }
    }

    /** Above the fleets. */
    public void drawShips(JumpFx fx) {
        if (fx.ships.isEmpty()) {
            return;
        }
        copy(true);
        // First all ships that move are taken away, then each is put where it belongs
        boolean moved = false;
        for (JumpFx.Ship s : fx.ships) {
            moved |= stamp(s, true);
        }
        for (JumpFx.Ship s : fx.ships) {
            stamp(s, false);
        }
        if (moved) {
            copy(true); // ripples must not bring back ships that are gone
        }
        for (JumpFx.Ship s : fx.ships) {
            float since = s.came >= 0f ? s.came : s.gone;
            if (since >= 0f && since < JumpFx.AFTER) {
                use(2, full, s.half, since, s.seed, s.light * light);
                set(uCame, s.came);
                GL20.glUniform3f(uTint, s.red, s.green, s.blue);
                square(s.toX, s.toY, s.half, RIPPLE);
            }
        }
    }

    /**
     * The player's way through, over the whole screen.
     *
     * @param x and y  the place of the fleet, from 0 to 1
     * @param radius   of the opening, in heights of the screen
     * @param progress from 0 to 1
     * @param seed     from 0 to 1, another one for every jump
     * @param swaps    whether the picture of the sky is another one until the game changes it, a third of the way through
     */
    public void drawScreen(float x, float y, float radius, float progress, float seed, Sky sky, boolean swaps) {
        use(3, 0, 1f, 0.75f * progress, seed, 1f);
        sky(sky);
        set(uSwaps, swaps ? 1f : 0f);
        set(uOpen, progress);
        set(uExtent, radius);
        float shape = (float) view[2] / view[3];
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < 4; i++) {
            float u = i == 1 || i == 2 ? 1f : 0f, v = i > 1 ? 1f : 0f;
            GL11.glTexCoord2f((u - x) * shape, v - y);
            GL11.glVertex2f(2f * u - 1f, 2f * v - 1f);
        }
        GL11.glEnd();
    }

    /** How far a ship has gone, from 0 (its normal shape, or the game doesn't draw it at the moment) to 1. */
    static float progress(JumpFx.Ship s) {
        if (!s.drawn) {
            return 0f;
        }
        float t = Math.max(0f, s.came >= 0f ? 1f - s.came / JumpFx.ARRIVE : (s.shake - 0.35f) / 0.65f);
        return t * t * t;
    }

    /** Takes the ship off the screen, or puts it back in the size and place it has at this moment. @return whether there was anything to do */
    private boolean stamp(JumpFx.Ship s, boolean away) {
        float go = progress(s);
        if (go <= 0.001f) {
            return false;
        }
        use(1, away ? clean : full, 1f, 0f, s.seed, away ? Math.min(1f, 12f * go) : 1f);
        GL13.glActiveTexture(GL13.GL_TEXTURE2);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, clean);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        set(uPlace, away ? 0f : 1f);
        set(uOpen, go);
        GL20.glUniform3f(uTint, s.red, s.green, s.blue);
        float x = s.x, y = s.y, size = 1f;
        if (!away) {
            x += go * (s.toX - s.x);
            y += go * (s.toY - s.y);
            size = 1f - 0.97f * go;
        }
        // Ships don't turn exactly with their fleet, so there is some room at the sides
        float halfX = s.half + SHAKING, halfY = Math.min(s.half, s.wide + 0.25f * s.half) + SHAKING;
        double angle = Math.toRadians(s.heading);
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < 4; i++) {
            float u = i == 1 || i == 2 ? 1f : -1f, v = i > 1 ? 1f : -1f;
            float alongX = u * halfX * cos - v * halfY * sin, alongY = u * halfX * sin + v * halfY * cos;
            GL13.glMultiTexCoord2f(GL13.GL_TEXTURE1, s.x + alongX, s.y + alongY);
            GL11.glTexCoord2f(u, v);
            GL11.glVertex2f(x + size * alongX, y + size * alongY);
        }
        GL11.glEnd();
        return true;
    }

    private void use(int part, int screen, float size, float time, float seed, float light) {
        GL20.glUseProgram(program);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, screen);
        GL20.glUniform1i(uScreen, 0);
        GL20.glUniform1i(uOther, 1);
        GL20.glUniform1i(uBelow, 2);
        GL20.glUniform4f(uWindow, view[0], view[1], 1f / view[2], 1f / view[3]);
        set(uPart, part);
        set(uSize, size);
        set(uTime, time);
        set(uAge, time);
        set(uCame, -1f);
        set(uSeed, seed);
        set(uLight, light);
        set(uBright, bright);
    }

    private void sky(Sky sky) {
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, sky.texture);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL20.glUniform2f(uFill, sky.wide, sky.high);
    }

    private int at(String name) {
        return GL20.glGetUniformLocation(program, name);
    }

    private static void set(int uniform, float value) {
        GL20.glUniform1f(uniform, value);
    }

    private static void square(float x, float y, float size, float extent) {
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < 4; i++) {
            float u = i == 1 || i == 2 ? extent : -extent, v = i > 1 ? extent : -extent;
            GL11.glTexCoord2f(u, v);
            GL11.glVertex2f(x + u * size, y + v * size);
        }
        GL11.glEnd();
    }

    /** Copies the screen as it is now. */
    private void copy(boolean withShips) {
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        if (!checked) {
            for (int i = 0; i < 20 && GL11.glGetError() != GL11.GL_NO_ERROR; i++) {
                // errors of others
            }
        }
        if (view[2] != copyWide || view[3] != copyHigh) {
            copyWide = view[2];
            copyHigh = view[3];
            clean = picture(clean);
            full = picture(full);
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, withShips ? full : clean);
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, view[0], view[1], view[2], view[3]);
        if (!checked) {
            checked = true;
            int error = GL11.glGetError();
            if (error != GL11.GL_NO_ERROR) {
                throw new IllegalStateException("The screen can't be copied, OpenGL error " + error);
            }
        }
    }

    private int picture(int old) {
        if (old != 0) {
            GL11.glDeleteTextures(old);
        }
        int id = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGB8, copyWide, copyHigh, 0, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        return id;
    }
}
