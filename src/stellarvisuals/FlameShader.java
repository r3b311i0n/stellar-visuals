package stellarvisuals;

import com.fs.starfarer.api.Global;
import org.dark.shaders.util.ShaderLib;

/** The shader for FlameBatch and the picture it needs. */
final class FlameShader {

    private static boolean loadAttempted = false;
    private static int program = 0;

    private FlameShader() {
    }

    /** Loads the shader on first use, so it must run while the game is drawing. 0 if it can't be used. */
    static int program() {
        if (!ShaderLib.areShadersAllowed()) {
            return 0;
        }
        if (!loadAttempted) {
            loadAttempted = true;
            program = ShaderFiles.load("svfx_engine.vert", null, "svfx_engine.frag"); // its picture is on unit 0, the default
        }
        return program;
    }

    static int noise() {
        return Global.getSettings().getSprite("svfx_fx", "noise").getTextureId();
    }
}
