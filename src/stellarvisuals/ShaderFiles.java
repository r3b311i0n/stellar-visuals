package stellarvisuals;

import java.io.IOException;

import com.fs.starfarer.api.Global;
import org.apache.log4j.Logger;
import org.dark.shaders.util.ShaderLib;

/** Compiles the shaders in data/shaders/. */
final class ShaderFiles {

    private static final Logger LOG = Global.getLogger(ShaderFiles.class);
    private static final String DIR = "data/shaders/";

    private ShaderFiles() {
    }

    /**
     * @param common put in front of the fragment shader, or null
     * @return the program, or 0 if it can't be used, which is logged
     */
    static int load(String vertexFile, String common, String fragmentFile) {
        int program = 0;
        try {
            String fragment = Global.getSettings().loadText(DIR + fragmentFile);
            if (common != null) {
                fragment = Global.getSettings().loadText(DIR + common) + "\n" + fragment;
            }
            program = ShaderLib.loadShader(Global.getSettings().loadText(DIR + vertexFile), fragment);
        } catch (IOException e) {
            LOG.error("Could not read the files of " + DIR + fragmentFile, e);
        }

        if (program == 0) {
            LOG.error(fragmentFile + " failed to load, whatever uses it keeps its normal look");
        } else {
            LOG.info(fragmentFile + " loaded");
        }
        return program;
    }
}
