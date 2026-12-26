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

    private static final Color LIGHT = new Color(255, 215, 170), FLASH = new Color(255, 248, 235);

    /** The ring of ExplosionFx is this much faster than GraphicsLib's ripple, and they should look like one. */
    private static final float PACE = 0.6f;

    private Shockwave() {
    }

    /** @param strength the player's setting for explosions. What GraphicsLib would add itself follows its own settings instead */
    static void add(DeathWatch.Death death, float strength) {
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
            ripple.setFrameRate(60f / (PACE * part));
            ripple.fadeInSize(PACE * part * 1.5f); // grows up to the size above
            ripple.fadeOutIntensity(PACE * part);
            ripple.setSize(radius * 1.5f);
            DistortionShader.addDistortion(ripple);
        }
        if (GraphicsLibSettings.enableExplosionEffects()) {
            float seconds = 2f * part - 1f, size = radius * part * 4f, intensity = 0.5f + part;
            light(death, size, intensity, seconds, seconds + 0.5f, LIGHT);
            if (death.bright) {
                // The game's largest ships have a radius of about 300 here. With those of some mods all of the battle would flash
                light(death, Math.min(radius, 300f) * part * 5.2f, intensity * 1.5f * Math.min(1f, strength), 0.1f, 0.6f * part, FLASH);
            }
        }
    }

    private static void light(DeathWatch.Death death, float size, float intensity, float seconds, float fade, Color colour) {
        StandardLight light = new StandardLight(death.location, death.velocity, new Vector2f(), null);
        light.setSize(size);
        light.setIntensity(intensity);
        light.setLifetime(seconds);
        light.setAutoFadeOutTime(fade);
        light.setColor(colour);
        LightShader.addLight(light);
    }
}
