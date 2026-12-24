package stellarvisuals;

import java.awt.Color;

import org.dark.shaders.distortion.DistortionShader;
import org.dark.shaders.distortion.RippleDistortion;
import org.dark.shaders.light.LightShader;
import org.dark.shaders.light.StandardLight;
import org.dark.shaders.util.GraphicsLibSettings;
import org.lwjgl.util.vector.Vector2f;

/**
 * The ripple in space and the light on nearby hulls when a ship explodes. Both follow the numbers in GraphicsLib's
 * ShipDestructionEffects, whose own ones are suppressed, and the player's GraphicsLib settings still apply.
 */
final class Shockwave {

    private static final Color LIGHT = new Color(255, 165, 90);

    private Shockwave() {
    }

    static void add(DeathWatch.Death death) {
        float radius = (death.halfLength + death.halfWidth) * 0.75f * death.scale;
        float part = switch (death.hullSize) {
            case FRIGATE -> 0.75f;
            case CRUISER -> 1.25f;
            case CAPITAL_SHIP -> 1.5f;
            default -> 1f;
        };
        if (!death.wreck && GraphicsLibSettings.enableExplosionShockwave()) {
            RippleDistortion ripple = new RippleDistortion(death.location, death.velocity);
            ripple.setSize(radius * 4.5f);
            ripple.setIntensity(radius);
            ripple.setFrameRate(60f / part);
            ripple.fadeInSize(part * 1.5f); // grows up to the size above
            ripple.fadeOutIntensity(part);
            ripple.setSize(radius * 1.5f);
            DistortionShader.addDistortion(ripple);
        }
        if (GraphicsLibSettings.enableExplosionEffects()) {
            float seconds = 2f * part - 1f;
            StandardLight light = new StandardLight(death.location, death.velocity, new Vector2f(), null);
            light.setSize(radius * part * 4f);
            light.setIntensity(0.5f + part);
            light.setLifetime(seconds);
            light.setAutoFadeOutTime(seconds + 0.5f);
            light.setColor(LIGHT);
            LightShader.addLight(light);
        }
    }
}
