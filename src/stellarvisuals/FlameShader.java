package stellarvisuals;

import com.fs.starfarer.api.Global;
import org.dark.shaders.util.ShaderLib;

/** The shaders for FlameBatch, TrailBatch, ShieldBatch and the fire of FxBatch, and the pictures for effects. */
enum FlameShader {
    ENGINE("svfx_engine"), TRAIL("svfx_trail"), SHIELD("svfx_shield"),
    /** Turn puffs of gas into fire, for FxBatch.drawFire and drawBlaze. */
    FIRE("svfx_fire"), BLAZE("svfx_blaze");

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
            program = ShaderFiles.load(file + ".vert", null, file + ".frag"); // the picture is on unit 0, the default. FxBatch says where its second one is
        }
        return program;
    }

    /** For engines and trails. */
    static int noise() {
        return texture("noise");
    }

    /** @param name of a picture in graphics/svfx/fx, as in settings.json */
    static int texture(String name) {
        return Global.getSettings().getSprite("svfx_fx", name).getTextureId();
    }
}
