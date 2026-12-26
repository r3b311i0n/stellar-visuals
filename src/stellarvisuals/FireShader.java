package stellarvisuals;

import org.dark.shaders.util.ShaderLib;

/** The shaders that turn puffs of gas into fire, for FxBatch.drawFire and drawBlaze. */
enum FireShader {
    FIRE("svfx_fire"), BLAZE("svfx_blaze");

    private final String name;
    private boolean loadAttempted = false;
    private int program = 0;

    FireShader(String name) {
        this.name = name;
    }

    /** Loads the shader on first use, so it must run while the game is drawing. 0 if it can't be used. */
    int program() {
        if (!ShaderLib.areShadersAllowed()) {
            return 0;
        }
        if (!loadAttempted) {
            loadAttempted = true;
            program = ShaderFiles.load(name + ".vert", null, name + ".frag"); // the sheet is on unit 0, the default. FxBatch says where the other picture is
        }
        return program;
    }
}
