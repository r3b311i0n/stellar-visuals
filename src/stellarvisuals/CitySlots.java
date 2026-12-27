package stellarvisuals;

import java.awt.Color;
import java.nio.ByteBuffer;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.apache.log4j.Logger;
import org.dark.shaders.util.ShaderLib;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GLContext;

/**
 * The small, empty pictures that carry the lights of colonies while CityPainter needs them, and the auroras that move in them. All static,
 * because the pictures outlive the game that is loaded.
 */
final class CitySlots {

    private static final Logger LOG = Global.getLogger(CitySlots.class);

    /** One picture per colony. No system of the game has more than 5. */
    static final int COUNT = 16;

    private static final boolean[] FILLED = new boolean[COUNT];
    private static final AuroraFlow[] AURORAS = new AuroraFlow[COUNT];
    private static int program = -1;
    private static boolean cantMove = false;

    private CitySlots() {
    }

    static String picture(int slot) {
        return "graphics/svfx/cities/svfx_city_" + (slot < 9 ? "0" : "") + (slot + 1) + ".png";
    }

    static int texture(String picture) {
        SpriteAPI sprite = Global.getSettings().getSprite(picture);
        return sprite == null ? 0 : sprite.getTextureId();
    }

    /** Also those of a game that was loaded before. Costs nothing if they are empty already. */
    static void emptyAll() {
        for (int slot = 0; slot < COUNT; slot++) {
            empty(slot);
        }
    }

    static void empty(int slot) {
        stop(slot);
        if (FILLED[slot]) {
            ByteBuffer black = BufferUtils.createByteBuffer(16);
            for (int i = 0; i < 4; i++) {
                black.putInt(0xff000000); // little-endian: opaque black
            }
            CityLights.upload(texture(picture(slot)), 2, black.flip());
            FILLED[slot] = false;
        }
    }

    /** Hands a finished picture to the graphics card. */
    static void show(int slot, int width, ByteBuffer lights) {
        FILLED[slot] = true;
        stop(slot);
        CityLights.upload(texture(picture(slot)), width, lights);
    }

    // ---------------------------------------------------------------- moving auroras

    /** @return whether this computer can let auroras move */
    static boolean canMove() {
        if (cantMove || !ShaderLib.areShadersAllowed()) {
            return false;
        }
        if (program < 0) {
            program = GLContext.getCapabilities().OpenGL30 ? ShaderFiles.load("svfx_giant.vert", null, "svfx_aurora.frag") : 0;
        }
        return program != 0;
    }

    /**
     * Shows the lights with an aurora that moves over them.
     *
     * @param haze the colour of the planet's own haze
     * @return false if this computer can't do it, then a still aurora has to be painted instead
     */
    static boolean showMoving(int slot, int width, ByteBuffer lights, Color haze, CityLooks.Look look) {
        FILLED[slot] = true;
        try {
            if (AURORAS[slot] != null) {
                AURORAS[slot].setLights(width, lights);
            } else {
                AURORAS[slot] = new AuroraFlow(program, texture(picture(slot)), width, lights, haze, look, (float) Math.random() * Aurora.LOOP);
            }
            return true;
        } catch (IllegalStateException e) {
            LOG.warn("Auroras stand still", e);
            cantMove = true;
            stop(slot);
            return false;
        }
    }

    static boolean hasAurora(int slot) {
        return AURORAS[slot] != null;
    }

    static void moveAurora(int slot, float seconds) {
        AURORAS[slot].draw(seconds);
    }

    private static void stop(int slot) {
        if (AURORAS[slot] != null) {
            AURORAS[slot].end();
            AURORAS[slot] = null;
        }
    }
}
