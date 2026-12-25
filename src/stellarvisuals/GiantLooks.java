package stellarvisuals;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.PlanetSpecAPI;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.impl.campaign.ids.Tags;

/**
 * Decides which picture and which colours a gas or ice giant gets. Always the same for the same planet, worked out from its ID, so
 * nothing has to be saved. GiantPainter puts it on the planet. Only reads, never changes a planet.
 */
public final class GiantLooks {

    static final String FOLDER = "graphics/svfx/planets/svfx_giant_";
    static final String HAZE = FOLDER + "haze.png";
    /** The game's picture of a blurry aurora, and our copy of it, which CloudSheets fills while the game starts. See PolarRenderer. */
    static final String OLD_AURORA = "graphics/planets/clouds_aurorae.png", AURORA = FOLDER + "aurora.png";
    /** Loose banks of thick cloud, for hand-made gas giants. Several, or they would all look alike. */
    static final List<String> CLOUDS = List.of(FOLDER + "clouds1.png", FOLDER + "clouds2.png", FOLDER + "clouds3.png");

    /** Where the air of a picture flows to, see svfx_giant.frag. Null if the picture isn't ours or stands still, like the haze. */
    static String windOf(String picture) {
        return Look.of(picture) == null && !CLOUDS.contains(picture) ? null : picture.substring(0, picture.lastIndexOf('.')) + "_wind.png";
    }

    /** The pictures of tools/make_giants.py with their average colour. The script reads this list and stops if a colour is off. */
    public enum Look {
        CREAM("cream", 207, 179, 148),
        GOLD("gold", 225, 196, 149),
        RUST("rust", 168, 105, 77),
        BROWN("brown", 115, 90, 71),
        GREY("grey", 177, 174, 171),
        STORM("storm", 207, 169, 136),
        BLUE("blue", 86, 146, 206),
        AZURE("azure", 78, 154, 195),
        PALE("pale", 174, 221, 229),
        BALAR("balar", 92, 154, 197),
        /** Changes its colour from band to band like the game's old picture. For hand-made giants, any tint gives them several tones. */
        AMBER("amber", 213, 152, 66),
        FLUORESCENT("fluorescent", 37, 26, 143);

        final Color average;
        final String picture;

        Look(String name, int red, int green, int blue) {
            average = new Color(red, green, blue);
            picture = FOLDER + name + ".jpg";
        }

        /** The look with this picture, or null. */
        static Look of(String picture) {
            for (Look look : values()) {
                if (look.picture.equals(picture)) {
                    return look;
                }
            }
            return null;
        }
    }

    /**
     * What a giant gets.
     *
     * @param tint    the picture is multiplied by it
     * @param edge    the bright band around the planet
     * @param cloudPicture HAZE, one of CLOUDS or a picture of another mod
     * @param clouds  colour of the clouds
     * @param flipped upside down, so that two planets with the same picture differ
     */
    public record Style(Look look, Color tint, Color edge, String cloudPicture, Color clouds, boolean flipped) {
    }

    /**
     * What players saw before us: the picture of the game or of Unknown Skies under its clouds, which no tint ever changed.
     *
     * @param surface average colour of the old picture
     * @param clouds  average colour and opacity of the old clouds
     * @param cover   how much of the planet they hide at full opacity
     */
    private record Before(Color surface, Color clouds, float cover) {
    }

    /** The types we give looks to. The Fluorescent Giant is missing, it only has one. */
    private static final Map<String, Before> BEFORE = Map.of(
            "gas_giant", new Before(new Color(211, 154, 61), new Color(220, 174, 96, 200), 0.415f),
            "US_gas_giantB", new Before(new Color(173, 108, 81), new Color(59, 75, 102, 100), 0.778f),
            "ice_giant", new Before(new Color(32, 98, 153), new Color(83, 153, 199, 150), 0.415f),
            "US_gas_giant", new Before(new Color(98, 118, 148), new Color(59, 75, 102, 100), 0.778f));
    private static final Set<String> GAS = Set.of("gas_giant", "US_gas_giantB");
    /** Not simply all others: Unknown Skies makes its fluorescent giant out of any type. */
    private static final Set<String> ICE = Set.of("ice_giant", "US_gas_giant");

    // How often each picture is used, in the order in which the next one is tried if a system already has it
    private static final List<Look> GAS_LOOKS = List.of(Look.CREAM, Look.GOLD, Look.RUST, Look.GREY, Look.BROWN);
    private static final float[] GAS_SHARES = {0.24f, 0.22f, 0.20f, 0.17f, 0.17f};
    private static final List<Look> ICE_LOOKS = List.of(Look.BLUE, Look.AZURE, Look.PALE);
    private static final float[] ICE_SHARES = {0.40f, 0.33f, 0.27f};

    /** StarSystemGenerator builds IDs like this. Every other giant was placed by hand, by the game or a mod. */
    private static final String GENERATED = ":planet_";
    private record Banks(int picture, boolean flipped) {
    }

    /** The game's own gas giants. Chosen by hand, so that those with similar colours don't get the same clouds. Others get theirs by chance. */
    private static final Map<String, Banks> BANKS = Map.ofEntries(
            Map.entry("barad", new Banks(1, false)), Map.entry("pontus", new Banks(0, true)),
            Map.entry("salus", new Banks(2, false)), Map.entry("gad", new Banks(2, true)),
            Map.entry("phaosphoros", new Banks(0, false)), Map.entry("penelope5", new Banks(1, true)),
            Map.entry("duzahk1", new Banks(1, false)), Map.entry("chaxiraxi", new Banks(1, false)),
            Map.entry("melikah", new Banks(2, false)), Map.entry("yggdrasil", new Banks(2, false)),
            Map.entry("elada", new Banks(0, false)), Map.entry("typhon", new Banks(0, false)),
            Map.entry("penelope4", new Banks(0, true)), Map.entry("kumari_aru", new Banks(1, true)),
            Map.entry("chupi_orco", new Banks(2, true)), Map.entry("satanazes", new Banks(2, true)));
    private static final String BALAR = "balar";
    private static final String FLUORESCENT = "US_fluorescent";

    private static Map<String, PlanetSpecAPI> types;

    private GiantLooks() {
    }

    /** False for everything but gas and ice giants, and for giants whose surface another mod has changed. */
    static boolean isOurs(PlanetAPI planet) {
        PlanetSpecAPI spec = planet.getSpec();
        if (!BEFORE.containsKey(spec.getPlanetType()) && !FLUORESCENT.equals(spec.getPlanetType())) {
            return false;
        }
        PlanetSpecAPI type = typeOf(spec);
        return type != null && Look.of(type.getTexture()) != null // otherwise another mod has replaced the whole type
                && Objects.equals(spec.getTexture(), type.getTexture());
    }

    private static PlanetSpecAPI typeOf(PlanetSpecAPI spec) {
        if (types == null) {
            types = new HashMap<>();
            for (PlanetSpecAPI type : Global.getSettings().getAllPlanetSpecs()) {
                types.put(type.getPlanetType(), type);
            }
        }
        return types.get(spec.getPlanetType());
    }

    /** The IDs of the 1 to 3 giants of this game with a great storm. Only looks at planets made during map generation, so it never changes. */
    static Set<String> findStorms() {
        List<String> candidates = new ArrayList<>();
        for (StarSystemAPI system : Global.getSector().getStarSystems()) {
            if (!system.isProcgen() || system.hasTag(Tags.SYSTEM_ABYSSAL) || system.hasTag(Tags.THEME_HIDDEN)) {
                continue;
            }
            for (PlanetAPI planet : system.getPlanets()) {
                if (isOurs(planet) && GAS.contains(planet.getSpec().getPlanetType()) && isGenerated(planet.getId())) {
                    candidates.add(planet.getId());
                }
            }
        }
        return StarLooks.chooseGargantuas(candidates, Global.getSector().getSeedString());
    }

    /**
     * The looks of all giants in a system, by planet ID.
     *
     * @param storms result of findStorms()
     * @param varied false for only one look for each type. Hand-made giants look the same either way
     */
    static Map<String, Style> choose(LocationAPI location, Set<String> storms, boolean varied) {
        Map<String, PlanetSpecAPI> giants = new HashMap<>();
        for (PlanetAPI planet : location.getPlanets()) {
            if (isOurs(planet)) {
                giants.put(planet.getId(), planet.getSpec());
            }
        }
        Map<String, Style> styles = new HashMap<>();
        Map<String, Look> looks = chooseLooks(giants, storms);
        if (!varied) {
            looks.replaceAll((id, look) -> isGenerated(id) ? Look.of(giants.get(id).getTexture()) : look);
        }
        looks.forEach((id, look) -> styles.put(id, style(id, giants.get(id), typeOf(giants.get(id)), look)));
        return styles;
    }

    /** @param giants the values of all giants of one system by planet ID */
    public static Map<String, Look> chooseLooks(Map<String, PlanetSpecAPI> giants, Set<String> storms) {
        Map<String, Look> looks = new HashMap<>();
        List<String> generated = new ArrayList<>();
        for (String id : new TreeSet<>(giants.keySet())) { // sorted, because the order must not depend on the game's list
            String type = giants.get(id).getPlanetType();
            boolean gas = GAS.contains(type);
            if (FLUORESCENT.equals(type)) {
                looks.put(id, Look.FLUORESCENT);
            } else if (storms.contains(id)) {
                looks.put(id, Look.STORM);
            } else if (BALAR.equals(id) && !gas) {
                looks.put(id, Look.BALAR);
            } else if (isGenerated(id)) {
                generated.add(id);
            } else if (gas) {
                looks.put(id, type.equals("gas_giant") ? Look.AMBER : Look.GOLD); // closest to what they looked like before
            } else {
                looks.put(id, looks.containsValue(Look.BLUE) ? Look.AZURE : Look.BLUE);
            }
        }
        Collection<Look> used = EnumSet.noneOf(Look.class);
        used.addAll(looks.values());
        for (String id : generated) {
            boolean gas = GAS.contains(giants.get(id).getPlanetType());
            Look look = gas ? pick(id, GAS_LOOKS, GAS_SHARES, used) : pick(id, ICE_LOOKS, ICE_SHARES, used);
            used.add(look);
            looks.put(id, look);
        }
        return looks;
    }

    /** By chance, but one that the system doesn't have yet if there is any. */
    private static Look pick(String id, List<Look> looks, float[] shares, Collection<Look> used) {
        float chance = StarLooks.seed(id);
        int first = 0;
        while (first < looks.size() - 1 && chance >= shares[first]) {
            chance -= shares[first];
            first++;
        }
        for (int i = 0; i < looks.size(); i++) {
            Look look = looks.get((first + i) % looks.size());
            if (!used.contains(look)) {
                return look;
            }
        }
        return looks.get(first);
    }

    public static Style style(String id, PlanetSpecAPI spec, PlanetSpecAPI type, Look look) {
        boolean ownPicture = !Objects.equals(spec.getCloudTexture(), type.getCloudTexture());
        if (look == Look.FLUORESCENT) { // everything but the clouds as before
            return new Style(look, spec.getPlanetColor(), spec.getAtmosphereColor(), ownPicture ? spec.getCloudTexture() : HAZE,
                    ownPicture ? spec.getCloudColor() : new Color(150, 150, 255), false);
        }

        // Somebody chose these clouds for this one planet. The generator never gives a planet its own, but other mods do so during a game,
        // for example when they bombard it
        boolean generated = isGenerated(id), ownClouds = !Objects.equals(spec.getCloudColor(), type.getCloudColor());
        boolean thick = generated ? ownClouds : GAS.contains(spec.getPlanetType()); // the old ice giants were blue on blue
        Color tint;
        if (look == Look.BALAR) {
            tint = Color.WHITE; // the picture was made for it
        } else if (generated || (!GAS.contains(spec.getPlanetType()) && isUsual(spec))) {
            tint = natural(spec.getPlanetColor());
        } else {
            tint = familiar(spec, type, look, thick);
        }
        Color seen = multiply(look.average, tint);

        // The generator mixes an edge for every planet from the type's colour and the tint, so there it says nothing
        boolean ownEdge = generated ? ownClouds : thick || !Objects.equals(spec.getAtmosphereColor(), type.getAtmosphereColor());
        Color edge = ownEdge ? spec.getAtmosphereColor() : scale(seen, 0.62f, spec.getAtmosphereColor().getAlpha());
        Color clouds = ownClouds ? withAlpha(spec.getCloudColor(), 255) : scale(seen, 1.12f, 255);
        if (thick) {
            clouds = cloudsBefore(spec, type);
        }
        if (ownPicture) {
            clouds = spec.getCloudColor();
        }
        boolean flipped = generated ? look != Look.STORM && StarLooks.seed(id + "flipped") < 0.5f : look == Look.AMBER && banks(id).flipped;
        String cloudPicture = ownPicture ? spec.getCloudTexture() : thick ? CLOUDS.get(banks(id).picture) : HAZE;
        return new Style(look, tint, edge, cloudPicture, clouds, flipped);
    }

    static boolean isIce(PlanetAPI planet) {
        return ICE.contains(planet.getTypeId());
    }

    private static Banks banks(String id) {
        Banks known = BANKS.get(id);
        return known != null ? known : new Banks((int) (StarLooks.seed(id + "clouds") * CLOUDS.size()), StarLooks.seed(id + "flipped") < 0.5f);
    }

    private static boolean isGenerated(String id) {
        return id.contains(GENERATED);
    }

    /** Whether the game's generator can make this tint. Any other was set on purpose. */
    private static boolean isUsual(PlanetSpecAPI spec) {
        Color tint = spec.getPlanetColor();
        return GAS.contains(spec.getPlanetType())
                ? tint.getRed() >= 180 && tint.getGreen() >= 160 && tint.getBlue() >= 150
                : tint.getRed() >= 150 && tint.getGreen() >= 230 && tint.getBlue() >= 230;
    }

    /** Only warmer or cooler, and half as strong. The game's own random tints make green and pink planets out of natural colours. */
    private static Color natural(Color tint) {
        int red = (tint.getRed() + 255) / 2, blue = (tint.getBlue() + 255) / 2;
        return new Color(red, (red + blue) / 2, blue);
    }

    private static Color cloudsBefore(PlanetSpecAPI spec, PlanetSpecAPI type) {
        return Objects.equals(spec.getCloudColor(), type.getCloudColor()) ? BEFORE.get(spec.getPlanetType()).clouds : spec.getCloudColor();
    }

    /**
     * The tint with which the new picture has the colour this planet had before.
     *
     * @param thick whether the old clouds are drawn on top again. Otherwise their share is mixed in
     */
    private static Color familiar(PlanetSpecAPI spec, PlanetSpecAPI type, Look look, boolean thick) {
        Before before = BEFORE.get(spec.getPlanetType());
        Color clouds = cloudsBefore(spec, type);
        float cover = thick ? 0f : before.cover * clouds.getAlpha() / 255f;
        float[] surface = multiply(before.surface, spec.getPlanetColor()).getRGBColorComponents(null);
        float[] above = clouds.getRGBColorComponents(null), now = look.average.getRGBColorComponents(null), tint = new float[3];
        float most = 1f;
        for (int i = 0; i < 3; i++) {
            tint[i] = (surface[i] * (1f - cover) + above[i] * cover) / now[i];
            most = Math.max(most, tint[i]);
        }
        return new Color(tint[0] / most, tint[1] / most, tint[2] / most); // a tint can't make the picture brighter
    }

    private static Color multiply(Color a, Color b) {
        return new Color(a.getRed() * b.getRed() / 255, a.getGreen() * b.getGreen() / 255, a.getBlue() * b.getBlue() / 255);
    }

    private static Color scale(Color color, float factor, int alpha) {
        return new Color(Math.min(255, Math.round(color.getRed() * factor)), Math.min(255, Math.round(color.getGreen() * factor)),
                Math.min(255, Math.round(color.getBlue() * factor)), alpha);
    }

    private static Color withAlpha(Color color, int alpha) {
        return new Color(color.getRed(), color.getGreen(), color.getBlue(), alpha);
    }
}
