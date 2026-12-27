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

    /** Usual sizes of frigates, destroyers, cruisers and capital ships, and that of a super-capital. */
    private static final float[] EXTENTS = {93f, 165f, 228f, 361f, 800f}, PARTS = {0.75f, 1f, 1.25f, 1.5f, 2f};

    private Shockwave() {
    }

    /**
     * @param bright   with a white flash
     * @param strength the player's setting for explosions. What GraphicsLib would add itself follows its own settings instead
     */
    static void add(DeathWatch.Death death, boolean bright, float strength) {
        DeathWatch.Giant giant = death.giant;
        float radius = (giant == null ? 2f * (death.halfLength + death.halfWidth) : giant.length() + giant.width()) * 0.375f * death.scale;
        float part = part(giant == null ? death.extent : giant.extent());
        Vector2f at = giant == null ? death.location : giant.middle();
        if (!death.wreck && GraphicsLibSettings.enableExplosionShockwave()) {
            float from = radius * 1.5f, to = radius * 4.5f, seconds = PACE * part, growing = 1.5f * seconds;
            if (giant != null) { // together with the first shock ring of ShipFire, which starts at the edge of the fire
                float reach = ShipFire.reach(giant.extent(), giant.grandeur());
                from = 0.8f * reach;
                to = 2.6f * reach;
                seconds = growing = 0.9f * ShipFire.pace(giant.grandeur());
            }
            RippleDistortion ripple = new RippleDistortion(at, death.velocity);
            ripple.setSize(to);
            ripple.setIntensity(radius);
            ripple.setFrameRate(60f / seconds);
            ripple.fadeInSize(growing); // grows up to the size above
            ripple.fadeOutIntensity(seconds);
            ripple.setSize(from);
            DistortionShader.addDistortion(ripple);
        }
        if (GraphicsLibSettings.enableExplosionEffects()) {
            float seconds = 2f * part - 1f, size = radius * part * 4f, intensity = 0.5f + part;
            light(at, death.velocity, size, intensity, seconds, seconds + 0.5f, LIGHT);
            if (bright) {
                // The game's largest ships have a radius of about 300 here. With those of some mods all of the battle would flash
                light(at, death.velocity, Math.min(radius, 300f) * part * 5.2f, intensity * 1.5f * Math.min(1f, strength), 0.1f, 0.6f * part, FLASH);
            }
        }
    }

    /** GraphicsLib has one number for each class. Here it follows from the size, and grows further for ships beyond the game's. */
    private static float part(float extent) {
        for (int i = 1; i < EXTENTS.length; i++) {
            if (extent < EXTENTS[i]) {
                return PARTS[i - 1] + (PARTS[i] - PARTS[i - 1]) * Math.max(0f, extent - EXTENTS[i - 1]) / (EXTENTS[i] - EXTENTS[i - 1]);
            }
        }
        return PARTS[PARTS.length - 1];
    }

    private static void light(Vector2f at, Vector2f drift, float size, float intensity, float seconds, float fade, Color colour) {
        StandardLight light = new StandardLight(at, drift, new Vector2f(), null);
        light.setSize(size);
        light.setIntensity(intensity);
        light.setLifetime(seconds);
        light.setAutoFadeOutTime(fade);
        light.setColor(colour);
        LightShader.addLight(light);
    }
}
