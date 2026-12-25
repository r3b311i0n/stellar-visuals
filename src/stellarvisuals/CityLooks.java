package stellarvisuals;

import java.awt.Color;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * What the city lights of a world look like: how people live there and the colours. Worlds that the game already gives lights keep their
 * colour, all others get one that fits the kind of world. Shared with the preview tool.
 */
public final class CityLooks {

    /** What happens to the haze or aurora that some worlds have in place of city lights. */
    public enum Sky {
        /** It goes on below the lights. */
        KEPT,
        /** It gives way to the lights. */
        CLEARED,
        /** The world gets a new aurora in the same colour. */
        AURORA
    }

    /** What the game draws on the night side of a world without us. */
    public enum Glow {
        NONE, CITY, HAZE,
        /** Lava, machines, pictures of other mods: such worlds are left alone. */
        OTHER
    }

    /**
     * @param wet    whether blue on the surface is water
     * @param air    whether air scatters the light into a faint glow around cities
     * @param core   colour of the middle of a city
     * @param town   colour of the rest
     * @param other  some towns lean towards this one
     * @param road   colour of roads and lonely lights
     * @param tint   colour the game draws the picture with. It also gives the edge of the air on the night side a faint shine, as it always had
     *               around worlds with lights
     * @param glow   how strong that shine is, 0 to 1
     * @param few    how many towns there are compared with other worlds
     * @param traced whether the cities lie where the game's own picture has them
     * @param sky    what becomes of its haze or aurora
     */
    public record Look(CityPlan.Kind kind, boolean wet, boolean air, Color core, Color town, Color other, Color road, Color tint, float glow, float few, boolean traced, Sky sky) {}

    /** Colours the game's scripts gave these worlds: its picture times the colour of the light, as bright as possible. */
    private static final Map<String, Color> KNOWN = Map.ofEntries(
            Map.entry("agreus", new Color(255, 175, 72)), Map.entry("sindria", new Color(255, 167, 67)), Map.entry("volturn", new Color(213, 255, 251)),
            Map.entry("nortia", new Color(255, 255, 226)), Map.entry("umbra", new Color(255, 255, 226)), Map.entry("chicomoztoc", new Color(255, 84, 14)),
            Map.entry("coatl", new Color(200, 225, 255)), Map.entry("gilead", new Color(237, 255, 218)), Map.entry("asher", new Color(237, 255, 218)),
            Map.entry("asharu", new Color(255, 255, 226)), Map.entry("jangala", new Color(213, 255, 251)), Map.entry("tartessus", new Color(255, 174, 69)),
            Map.entry("hesperus", new Color(255, 174, 69)), Map.entry("ancyra", new Color(255, 255, 226)), Map.entry("eochu_bres", new Color(213, 255, 251)),
            Map.entry("chalcedon", new Color(142, 255, 237)), Map.entry("eventide", new Color(213, 255, 251)), Map.entry("kazeron", new Color(255, 105, 18)),
            Map.entry("salamanca", new Color(255, 24, 71)), Map.entry("mazalot", new Color(255, 122, 56)), Map.entry("ilm", new Color(12, 255, 148)));

    private static final Set<String> CITIES = Set.of("asharu_sparse_glow.png", "sindria_glow.png", "volturn_glow.png", "barren_bombarded_lights.png"),
            HAZES = Set.of("clouds_aurorae.png", "clouds_banded01.png");

    private CityLooks() {}

    /**
     * @param picture path of the glow, or null
     * @param night   whether it only shows on the night side
     */
    public static Glow glowOf(String picture, boolean night) {
        if (picture == null || picture.isEmpty()) {
            return Glow.NONE;
        }
        String file = picture.substring(picture.lastIndexOf('/') + 1);
        return CITIES.contains(file) ? Glow.CITY : HAZES.contains(file) && night ? Glow.HAZE : Glow.OTHER;
    }

    /**
     * @param id   of the planet
     * @param type of the planet, a key in planets.json
     * @param has  whether the world has a condition
     */
    public static Look of(String id, String type, Predicate<String> has) {
        boolean open = has.test("habitable") || has.test("water_surface");
        boolean ice = type.contains("ice") || type.contains("frozen") || type.contains("cryo") || has.test("cold") || has.test("very_cold");
        boolean poison = has.test("toxic_atmosphere") || has.test("dense_atmosphere");
        boolean sealed = !open && (has.test("no_atmosphere") || ice || poison);
        boolean air = !has.test("no_atmosphere");
        CityPlan.Kind kind = sealed ? CityPlan.Kind.SEALED : CityPlan.Kind.OPEN;
        boolean traced = id.equals("sindria"); // its ring city is well known
        Sky sky = skyOf(id);
        float few = switch (id) {
            case "cethlenn" -> 0.3f; // one city and some rigs
            case "fikenhild" -> 0.4f; // five great arcologies
            default -> 1f;
        };
        Color known = KNOWN.get(id);
        if (known != null) {
            // Orange and red get hotter towards the middle, not paler
            Color hot = known.getRed() > known.getBlue() + 60 ? new Color(255, 205, 105) : Color.WHITE;
            return new Look(kind, open, air, mix(known, hot, 0.3f), known, mix(known, hot, 0.12f), mix(known, Color.BLACK, 0.12f), mix(known, Color.WHITE, 0.15f), 1f, few, traced, sky);
        }
        if (!sealed) {
            return new Look(kind, open, air, new Color(255, 222, 178), new Color(255, 186, 108), new Color(255, 148, 52), new Color(255, 146, 50), new Color(255, 205, 150), 0.7f, few, traced, sky);
        }
        return ice
                ? new Look(kind, false, air, new Color(236, 246, 255), new Color(178, 214, 255), new Color(222, 236, 255), new Color(150, 192, 255), new Color(200, 225, 255), 0.7f, few, traced, sky)
                : new Look(kind, false, air, new Color(250, 250, 255), new Color(222, 230, 248), new Color(255, 214, 160), new Color(196, 208, 236), Color.WHITE, 0.7f, few, traced, sky);
    }

    static Sky skyOf(String id) {
        return switch (id) {
            case "nachiketa", "raesvelg" -> Sky.AURORA;
            case "mairaath", "eldfell", "qaras" -> Sky.CLEARED; // so faint that nobody will miss it
            default -> Sky.KEPT;
        };
    }

    /** @return where the cities of a world are, always the same for the same world */
    public static long seed(String id) {
        long seed = 1125899906842597L;
        for (int i = 0; i < id.length(); i++) {
            seed = 31 * seed + id.charAt(i);
        }
        return seed ^ seed >>> 29;
    }

    /** The colour to draw our pictures with. The game multiplies it with the light of the star, which would turn orange cities under a blue star
     *  brown, so that is taken out again. */
    public static Color light(Look look, Color star) {
        float[] tint = look.tint.getRGBColorComponents(null), light = star.getRGBColorComponents(null);
        float most = 0f;
        for (int i = 0; i < 3; i++) {
            tint[i] *= look.glow / Math.max(0.2f, light[i]);
            most = Math.max(most, tint[i]);
        }
        most = Math.max(1f, most);
        return new Color(tint[0] / most, tint[1] / most, tint[2] / most);
    }

    private static Color mix(Color a, Color b, float share) {
        return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * share), Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * share),
                Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * share));
    }
}
