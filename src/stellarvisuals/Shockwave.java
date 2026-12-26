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

    /** Usual lengths of frigates, destroyers, cruisers and capital ships, and that of a super-capital. */
    private static final float[] LENGTHS = {92f, 164f, 226f, 364f, 800f}, PARTS = {0.75f, 1f, 1.25f, 1.5f, 2f};

    private Shockwave() {
    }

    /** @param strength the player's setting for explosions. What GraphicsLib would add itself follows its own settings instead */
    static void add(DeathWatch.Death death, float strength) {
        DeathWatch.Giant giant = death.giant;
        float radius = (giant == null ? 2f * (death.halfLength + death.halfWidth) : giant.length() + giant.width()) * 0.375f * death.scale;
        float part = part(giant == null ? death.length : Math.max(giant.length(), giant.width()));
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

    /** GraphicsLib has one number for each class. Here it follows from the length, and grows further for ships beyond the game's. */
    private static float part(float length) {
        for (int i = 1; i < LENGTHS.length; i++) {
            if (length < LENGTHS[i]) {
                return PARTS[i - 1] + (PARTS[i] - PARTS[i - 1]) * Math.max(0f, length - LENGTHS[i - 1]) / (LENGTHS[i] - LENGTHS[i - 1]);
            }
        }
        return PARTS[PARTS.length - 1];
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
