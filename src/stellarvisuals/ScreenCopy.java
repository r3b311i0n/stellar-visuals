package stellarvisuals;

import java.nio.ByteBuffer;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;

/** A copy of what is on the screen, for shaders that bend it. The preview uses this class too, so it must not know the game. */
final class ScreenCopy {

    /** Beyond its edges the picture is mirrored, and it has smaller versions of itself for places where it is pressed together. */
    private final boolean mirrored;
    private int texture = 0;
    private int wide = 0, high = 0;
    private boolean checked = false;

    /** @param mirrored false for one that repeats its last pixel beyond the edges */
    ScreenCopy(boolean mirrored) {
        this.mirrored = mirrored;
    }

    /** 0 before the first copy. */
    int texture() {
        return texture;
    }

    /**
     * Copies the screen as it is now, and leaves the copy bound to the current texture unit.
     *
     * @param view the part of the window that the game draws in, as in GL_VIEWPORT
     */
    void take(int[] view) {
        if (!checked) {
            for (int i = 0; i < 20 && GL11.glGetError() != GL11.GL_NO_ERROR; i++) {
                // errors of others
            }
        }
        if (view[2] != wide || view[3] != high) {
            wide = view[2];
            high = view[3];
            make();
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, view[0], view[1], wide, high);
        if (mirrored && hasMipmaps()) {
            GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        }
        if (!checked) {
            checked = true;
            int error = GL11.glGetError();
            if (error != GL11.GL_NO_ERROR) {
                throw new IllegalStateException("The screen can't be copied, OpenGL error " + error);
            }
        }
    }

    private void make() {
        if (texture != 0) {
            GL11.glDeleteTextures(texture);
        }
        texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        int beyond = mirrored ? GL14.GL_MIRRORED_REPEAT : GL12.GL_CLAMP_TO_EDGE;
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, mirrored && hasMipmaps() ? GL11.GL_LINEAR_MIPMAP_LINEAR : GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, beyond);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, beyond);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGB8, wide, high, 0, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
    }

    private static boolean hasMipmaps() {
        return GLContext.getCapabilities().OpenGL30;
    }
}
