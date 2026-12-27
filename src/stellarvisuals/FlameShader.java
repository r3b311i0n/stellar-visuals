package stellarvisuals;

import com.fs.starfarer.api.Global;
import org.dark.shaders.util.ShaderLib;

/** The shaders for FlameBatch, TrailBatch and ShieldBatch, and the picture the first two need. */
enum FlameShader {
    ENGINE("svfx_engine"), TRAIL("svfx_trail"), SHIELD("svfx_shield");

    private final String file;
    private boolean loadAttempted = false;
    private int program = 0;

    FlameShader(String file) {
        this.file = file;
    }

    /** Loads the shader on first use, so it must run while the game is drawing. 0 if it can't be used. */
    int program() {
        if (!ShaderLib.areShadersAllowed()) {
            return 0;
        }
        if (!loadAttempted) {
            loadAttempted = true;
            program = ShaderFiles.load(file + ".vert", null, file + ".frag"); // the picture is on unit 0, the default
        }
        return program;
    }

    static int noise() {
        return Global.getSettings().getSprite("svfx_fx", "noise").getTextureId();
    }
}
