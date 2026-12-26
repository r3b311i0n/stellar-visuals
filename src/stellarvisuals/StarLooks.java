package stellarvisuals;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.PlanetSpecAPI;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.impl.campaign.ids.Tags;

/**
 * Decides which effect a star gets, if any. Stars that belong to other mods are left alone: both star
 * types they add, and vanilla-type stars they have restyled. The exception is mods that only add or edit
 * celestial bodies: we may draw over what those do.
 */
final class StarLooks {

    enum Look { CORONA, NEUTRON, PURPLE_HOLE, GARGANTUA }

    /** Vanilla types only. Anything not listed here is never drawn on. */
    private static final Set<String> NORMAL_STARS = Set.of(
            "star_yellow", "star_white", "star_blue_giant", "star_blue_supergiant", "star_orange",
            "star_orange_giant", "star_red_dwarf", "star_red_giant", "star_red_supergiant", "star_browndwarf");

    private static final String BLACK_HOLE = "black_hole";

    /** Texture paths of the celestial-only mods: Unknown Skies and Kaleidoscope. */
    private static final List<String> CELESTIAL_MODS = List.of("/US_", "/kaleidoscope/");

    private static final int MAX_GARGANTUAS = 3;

    private static Map<String, PlanetSpecAPI> typeDefaults;

    private StarLooks() {
    }

    /**
     * The effect to draw, or null to leave the star alone.
     *
     * @param gargantuas result of findGargantuas()
     */
    static Look pick(PlanetAPI star, String blackHoleStyle, Set<String> gargantuas) {
        PlanetSpecAPI spec = star.getSpec();
        return pick(spec, typeDefault(spec), gargantuas.contains(star.getId()), blackHoleStyle);
    }

    /** Whether it is one of the game's normal stars, with a corona of ours. */
    static boolean isNormal(PlanetAPI star) {
        return pick(star.getSpec(), typeDefault(star.getSpec()), false, null) == Look.CORONA;
    }

    /** Whether the star still has the picture of its type, and that is one of ours. */
    static boolean hasOurPicture(PlanetSpecAPI spec) {
        PlanetSpecAPI type = typeDefault(spec);
        return type != null && type.getTexture() != null && type.getTexture().startsWith("graphics/svfx/") && type.getTexture().equals(spec.getTexture());
    }

    /** Also true for the ones whose look another mod has changed. */
    static boolean isBlackHole(PlanetAPI star) {
        return BLACK_HOLE.equals(star.getSpec().getPlanetType());
    }

    private static PlanetSpecAPI typeDefault(PlanetSpecAPI spec) {
        if (typeDefaults == null) {
            typeDefaults = new HashMap<>();
            for (PlanetSpecAPI type : Global.getSettings().getAllPlanetSpecs()) {
                typeDefaults.put(type.getPlanetType(), type);
            }
        }
        return typeDefaults.get(spec.getPlanetType());
    }

    static Look pick(PlanetSpecAPI spec, PlanetSpecAPI typeDefault, boolean gargantua, String blackHoleStyle) {
        String type = spec.getPlanetType();
        Look look;
        if (NORMAL_STARS.contains(type)) {
            look = Look.CORONA;
        } else if ("star_neutron".equals(type)) {
            look = Look.NEUTRON;
        } else if (BLACK_HOLE.equals(type)) {
            boolean gold = "Gargantua".equals(blackHoleStyle) || (gargantua && !"Purple".equals(blackHoleStyle));
            look = gold ? Look.GARGANTUA : Look.PURPLE_HOLE;
        } else {
            return null;
        }
        return typeDefault == null || isRestyled(spec, typeDefault) ? null : look;
    }

    /**
     * The IDs of this game's few Gargantuas. Only looks at black holes made during map generation, in systems the
     * player can find. Those never change, so neither does the result. Black holes that appear later, while
     * exploring the Abyss, could otherwise take the place of an existing Gargantua.
     */
    static Set<String> findGargantuas() {
        List<String> candidates = new ArrayList<>();
        for (StarSystemAPI system : Global.getSector().getStarSystems()) {
            if (!system.isProcgen() || system.hasTag(Tags.SYSTEM_ABYSSAL) || system.hasTag(Tags.THEME_HIDDEN)) {
                continue;
            }
            for (PlanetAPI planet : system.getPlanets()) {
                if (pick(planet.getSpec(), typeDefault(planet.getSpec()), true, null) == Look.GARGANTUA) {
                    candidates.add(planet.getId());
                }
            }
        }
        return chooseGargantuas(candidates, Global.getSector().getSeedString());
    }

    /**
     * Picks 1 to 3 of the candidates: the ones with the lowest seeds. How many depends on the sector's own seed,
     * but never more than a quarter of them, so they stay rare in sectors with few black holes.
     */
    static Set<String> chooseGargantuas(List<String> candidates, String sectorSeed) {
        int count = 1 + (int) (seed(String.valueOf(sectorSeed)) * MAX_GARGANTUAS);
        count = Math.max(1, Math.min(count, candidates.size() / 4));

        List<String> sorted = new ArrayList<>(candidates);
        sorted.sort(Comparator.comparing(StarLooks::seed).thenComparing(Comparator.naturalOrder()));
        return new HashSet<>(sorted.subList(0, Math.min(count, sorted.size())));
    }

    /** True if another mod changed how this particular star looks. */
    private static boolean isRestyled(PlanetSpecAPI spec, PlanetSpecAPI typeDefault) {
        return isForeign(spec.getTexture(), typeDefault.getTexture())
                || isForeign(spec.getCloudTexture(), typeDefault.getCloudTexture())
                || isForeign(spec.getCoronaTexture(), typeDefault.getCoronaTexture())
                || isForeign(spec.getGlowTexture(), typeDefault.getGlowTexture())
                || !Objects.equals(spec.getPlanetColor(), typeDefault.getPlanetColor())
                || !Objects.equals(spec.getAtmosphereColor(), typeDefault.getAtmosphereColor())
                || !Objects.equals(spec.getCoronaColor(), typeDefault.getCoronaColor());
    }

    private static boolean isForeign(String texture, String typeDefault) {
        return texture != null && !texture.isEmpty() && !texture.equals(typeDefault)
                && CELESTIAL_MODS.stream().noneMatch(texture::contains);
    }

    /**
     * Turns a star's permanent ID into a fixed number from 0 to 1, so it always looks the same and nothing
     * has to be saved. IDs are nearly sequential and so are their hash codes. Without the multiplication,
     * long runs of stars would get similar numbers.
     */
    static float seed(String id) {
        return ((id.hashCode() * 0x9E3779B1) >>> 16) / 65536f;
    }
}
