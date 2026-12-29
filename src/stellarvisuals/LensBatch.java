package stellarvisuals;

import java.nio.IntBuffer;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

/**
 * Bends the sky around black holes with svfx_lens.frag. Call it while nothing but the sky is on the screen. The preview uses this class
 * too, so it must not know the game.
 */
public final class LensBatch {

    /** Where the bending ends, in radii of the hole. */
    public static final float EXTENT = 12f;

    private final int program;
    private final int uScreen, uWindow, uExtent, uLight, uPart, uSize;
    private final ScreenCopy sky = new ScreenCopy(true);
    /** The part of the window that the game draws in. LWJGL wants room for 16 numbers. */
    private final int[] view = new int[4];
    private final IntBuffer values = BufferUtils.createIntBuffer(16);

    /** @param program svfx_jump.vert with svfx_lens.frag */
    public LensBatch(int program) {
        this.program = program;
        uScreen = GL20.glGetUniformLocation(program, "screen");
        uWindow = GL20.glGetUniformLocation(program, "window");
        uExtent = GL20.glGetUniformLocation(program, "extent");
        uLight = GL20.glGetUniformLocation(program, "light");
        uPart = GL20.glGetUniformLocation(program, "part");
        uSize = GL20.glGetUniformLocation(program, "size");
    }

    /**
     * For a second hole call it again: it bends what the first one has left.
     *
     * @param x      centre of the hole, in units
     * @param radius of the hole, in units
     * @param light  how much of the map shows, from 0 to 1
     */
    public void draw(float x, float y, float radius, float light) {
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_TEXTURE_BIT);
        try {
            values.clear();
            GL11.glGetInteger(GL11.GL_VIEWPORT, values);
            values.get(view);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            sky.take(view);

            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL20.glUseProgram(program);
            GL20.glUniform1i(uScreen, 0);
            GL20.glUniform4f(uWindow, view[0], view[1], 1f / view[2], 1f / view[3]);
            GL20.glUniform1f(uExtent, EXTENT);
            GL20.glUniform1f(uLight, light);
            GL20.glUniform1f(uPart, 0f);
            GL20.glUniform1f(uSize, radius);
            StarShader.square(x, y, radius * EXTENT, EXTENT);
        } finally {
            GL20.glUseProgram(0);
            GL11.glPopAttrib();
        }
    }
}
