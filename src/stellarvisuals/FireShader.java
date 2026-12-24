package stellarvisuals;

import org.dark.shaders.util.ShaderLib;

/** The shader that turns puffs of gas into fire, for FxBatch.drawFire. */
final class FireShader {

    private static boolean loadAttempted = false;
    private static int program = 0;

    private FireShader() {
    }

    /** Loads the shader on first use, so it must run while the game is drawing. 0 if it can't be used. */
    static int program() {
        if (!ShaderLib.areShadersAllowed()) {
            return 0;
        }
        if (!loadAttempted) {
            loadAttempted = true;
            program = ShaderFiles.load("svfx_fire.vert", null, "svfx_fire.frag"); // its picture is on unit 0, the default
        }
        return program;
    }
}
