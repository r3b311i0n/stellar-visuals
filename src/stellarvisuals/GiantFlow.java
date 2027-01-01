package stellarvisuals;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * Drifting clouds for one picture of a giant. Draws the moved picture into the texture the game already uses, so it moves on every
 * planet with this picture. Keeps a copy of the still one and puts it back in the end. Shared with the preview tool.
 */
public final class GiantFlow {

    /** Of the fastest wind, in radians a second. */
    private static final float SPEED = (float) Math.toRadians(0.4);
    /** Seconds until the picture starts again. Longer pulls it more out of shape. */
    private static final float CYCLE = 24f;

    static final int SAVED = GL11.GL_ENABLE_BIT | GL11.GL_TEXTURE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_VIEWPORT_BIT;

    private static int frame = 0;

    private final int picture;
    private final int program, wind, width, height;
    private int still = 0;
    private double time;

    /**
     * @param program svfx_giant.vert and svfx_giant.frag
     * @param picture texture of the surface or of the clouds above it, from now on drawn into
     * @param wind    texture of its wind map
     * @param clouds  whether it is the picture of the clouds. They run ahead a little, so that they don't start again together with the
     *                surface below them
     * @throws IllegalStateException if this graphics card can't draw into the picture, which then stays as it is
     */
    public GiantFlow(int program, int picture, int wind, boolean clouds) {
        prepare();
        this.program = program;
        this.picture = picture;
        this.wind = wind;
        time = clouds ? CYCLE / 5f : 0f;

        GL11.glPushAttrib(SAVED);
        int before = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        try {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, picture);
            width = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
            height = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
            attach(picture);
            int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
            if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
                throw new IllegalStateException("Can't draw into the picture of a giant, status " + status);
            }
            still = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, still);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            GL11.glCopyTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, 0, 0, width, height, 0);
            GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        } finally {
            detach(before);
            GL11.glPopAttrib();
        }
    }

    /** @param seconds since the last call. The clouds only move on while this is called, so they never jump. */
    public void draw(float seconds) {
        time = (time + seconds) % CYCLE;

        GL11.glPushAttrib(SAVED);
        int before = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        try {
            attach(picture);
            GL11.glViewport(0, 0, width, height);
            drawPlainly();

            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, wind);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, still);

            GL20.glUseProgram(program);
            GL20.glUniform1i(GL20.glGetUniformLocation(program, "still"), 0);
            GL20.glUniform1i(GL20.glGetUniformLocation(program, "wind"), 1);
            GL20.glUniform1f(GL20.glGetUniformLocation(program, "phase"), (float) (time / CYCLE));
            GL20.glUniform1f(GL20.glGetUniformLocation(program, "reach"), SPEED * CYCLE);
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glVertex2f(-1f, -1f);
            GL11.glVertex2f(1f, -1f);
            GL11.glVertex2f(1f, 1f);
            GL11.glVertex2f(-1f, 1f);
            GL11.glEnd();
            GL20.glUseProgram(0);

            GL11.glBindTexture(GL11.GL_TEXTURE_2D, picture);
            GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        } finally {
            detach(before);
            GL11.glPopAttrib();
        }
    }

    /** Puts the still picture back and frees the copy. Not to be used afterwards. */
    public void end() {
        GL11.glPushAttrib(SAVED);
        int before = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        try {
            attach(still);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, picture);
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);
            GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        } finally {
            detach(before);
            GL11.glPopAttrib();
            GL11.glDeleteTextures(still);
        }
    }

    /** Every pixel replaces the one before. */
    static void drawPlainly() {
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glDisable(GL11.GL_STENCIL_TEST);
        GL11.glColorMask(true, true, true, true);
    }

    /**
     * Comes before anything is changed, or nothing could put it back.
     *
     * @throws IllegalStateException if this computer can't draw into pictures, as on a Mac
     */
    static void prepare() {
        if (frame == 0) {
            frame = GL30.glGenFramebuffers();
        }
    }

    /** From now on, everything is drawn into the texture. */
    static void attach(int texture) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, frame);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0);
    }

    /** @param before what was drawn into until then */
    static void detach(int before) {
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, 0, 0);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, before);
    }
}
