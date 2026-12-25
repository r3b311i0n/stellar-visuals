package stellarvisuals;

import java.awt.Color;
import java.nio.ByteBuffer;
import java.nio.ShortBuffer;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * A moving aurora over the city lights of one world. Draws both into the texture the game uses for the lights. Shared with the preview tool.
 */
public final class AuroraFlow {

    /** Lines of the picture from each pole that the curtains can reach, as a share of its height. */
    private static final float REACH = 0.32f;

    private final int program, picture;
    private final Color color;
    private final CityLooks.Look look;
    private int width = 0, lights = 0, table = 0;
    private double time;

    /**
     * @param program svfx_giant.vert and svfx_aurora.frag
     * @param picture texture to draw into. If this fails, it holds nothing useful any more
     * @param width   of the picture, and
     * @param pixels  the city lights in it
     * @param color   the game draws the haze of this world with
     * @param start   seconds the aurora has moved already
     * @throws IllegalStateException if this graphics card can't draw into the picture
     */
    public AuroraFlow(int program, int picture, int width, ByteBuffer pixels, Color color, CityLooks.Look look, float start) {
        this.program = program;
        this.picture = picture;
        this.color = color;
        this.look = look;
        time = start % Aurora.LOOP;
        lights = GL11.glGenTextures();
        table = GL11.glGenTextures();
        try {
            uploadTable();
            setLights(width, pixels);
        } catch (IllegalStateException e) {
            end();
            throw e;
        }
    }

    private void uploadTable() {
        short[] values = Aurora.table();
        ShortBuffer data = BufferUtils.createShortBuffer(values.length);
        data.put(values).flip();
        GL11.glPushAttrib(GL11.GL_TEXTURE_BIT);
        GL11.glPushClientAttrib(GL11.GL_CLIENT_PIXEL_STORE_BIT);
        try {
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 2);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, table);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            // 16 bits, or the edges would show steps
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA16, Aurora.AROUND, Aurora.LINES, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_SHORT, data);
        } finally {
            GL11.glPopClientAttrib();
            GL11.glPopAttrib();
        }
    }

    /** The city lights have changed. The aurora goes on where it was. */
    public void setLights(int width, ByteBuffer pixels) {
        if (this.width != width) {
            this.width = width;
            CityLights.upload(picture, width, null, true);
        }
        CityLights.upload(lights, width, pixels, false); // drawn at the same size, so no smaller versions
        draw(0f, true);
    }

    /** @param seconds since the last call. The aurora only moves on while this is called, so it never jumps. */
    public void draw(float seconds) {
        draw(seconds, false);
    }

    /** @param whole whether the city lights are needed too */
    private void draw(float seconds, boolean whole) {
        float reach = whole ? 0.5f : REACH;
        time = (time + seconds) % Aurora.LOOP;
        GL11.glPushAttrib(GiantFlow.SAVED);
        int before = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        try {
            GiantFlow.attach(picture);
            if (whole && GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
                throw new IllegalStateException("Can't draw into the picture of an aurora");
            }
            GL11.glViewport(0, 0, width, width / 2);
            GiantFlow.drawPlainly();

            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, table);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, lights);

            GL20.glUseProgram(program);
            GL20.glUniform1i(GL20.glGetUniformLocation(program, "lights"), 0);
            GL20.glUniform1i(GL20.glGetUniformLocation(program, "table"), 1);
            GL20.glUniform1f(GL20.glGetUniformLocation(program, "time"), (float) (time / Aurora.LOOP));
            GL20.glUniform1f(GL20.glGetUniformLocation(program, "strong"), CityLights.AURORA * CityLights.strength);
            color("low", Aurora.low(color), 1f);
            color("high", Aurora.high(color), 1f);
            color("tint", look.tint(), look.glow());
            GL11.glBegin(GL11.GL_QUADS);
            for (int side = -1; side <= 1; side += 2) { // only around the poles, everything between stays as it is
                GL11.glVertex2f(-side, side * (1f - 2f * reach));
                GL11.glVertex2f(side, side * (1f - 2f * reach));
                GL11.glVertex2f(side, side);
                GL11.glVertex2f(-side, side);
            }
            GL11.glEnd();
            GL20.glUseProgram(0);

            GL11.glBindTexture(GL11.GL_TEXTURE_2D, picture);
            GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        } finally {
            GiantFlow.detach(before);
            GL11.glPopAttrib();
        }
    }

    private void color(String name, Color color, float times) {
        float[] c = color.getRGBColorComponents(null);
        GL20.glUniform3f(GL20.glGetUniformLocation(program, name), c[0] * times, c[1] * times, c[2] * times);
    }

    /** Frees what belongs to us. The picture keeps what was drawn last. Not to be used afterwards. */
    public void end() {
        GL11.glDeleteTextures(lights);
        GL11.glDeleteTextures(table);
    }
}
