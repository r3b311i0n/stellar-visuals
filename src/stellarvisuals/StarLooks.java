package stellarvisuals;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.PlanetSpecAPI;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.impl.campaign.ids.Tags;

/**
 * Decides which effect a star gets, if any. Stars that belong to other mods are left alone: both star
 * types they add, and vanilla-type stars they have restyled. There are two exceptions: mods that only add or edit
 * celestial bodies, we may draw over what those do, and the types in MODDED_STARS.
 */
final class StarLooks {

    enum Look { CORONA, NEUTRON, PURPLE_HOLE, GARGANTUA }

    /** The game's own types. Anything not listed here or below is never drawn on. */
    private static final Set<String> NORMAL_STARS = Set.of(
            "star_yellow", "star_white", "star_blue_giant", "star_blue_supergiant", "star_orange",
            "star_orange_giant", "star_red_dwarf", "star_red_giant", "star_red_supergiant", "star_browndwarf");

    /**
     * Ordinary stars of other mods, that would look plain beside ours: the Yellow Supergiant of VIC and the Red Giant of Scy Nation. They keep
     * the picture and colours of their mod. Nothing has to ask whether those mods are there, because without them no star has such a type.
     */
    private static final Set<String> MODDED_STARS = Set.of("star_yellow_supergiant", "SCY_companionStar");

    private static final String BLACK_HOLE = "black_hole";

    /** Texture paths of the celestial-only mods: Unknown Skies and Kaleidoscope. */
    private static final List<String> CELESTIAL_MODS = List.of("/US_", "/kaleidoscope/");

    /** The game itself gives this glow to one of its stars, Duzahk. */
    private static final String DUZAHK_GLOW = "graphics/planets/clouds_banded01.png";
    private static final Color DUZAHK_GLOW_COLOR = new Color(255, 235, 50, 128);

    private static final int MAX_RARE = 3;

    private static Map<String, PlanetSpecAPI> typeDefaults;

    private StarLooks() {
    }

    /**
     * The effect to draw, or null to leave the star alone.
     *
     * @param gargantuas result of findGargantuas()
     */
    static Look pick(PlanetAPI star, String blackHoleStyle, Set<String> gargantuas) {
        return pick(star.getSpec(), gargantuas.contains(star.getId()), blackHoleStyle);
    }

    /** Whether it is a normal star, with a corona of ours. */
    static boolean isNormal(PlanetAPI star) {
        return pick(star.getSpec(), false, null) == Look.CORONA;
    }

    /** Whether it is a neutron star that we draw. */
    static boolean isNeutron(PlanetAPI star) {
        return pick(star.getSpec(), false, null) == Look.NEUTRON;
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

    /** @return the values that all planets of this type begin with, or null for an unknown type */
    static PlanetSpecAPI typeDefault(PlanetSpecAPI spec) {
        if (typeDefaults == null) {
            typeDefaults = new HashMap<>();
            for (PlanetSpecAPI type : Global.getSettings().getAllPlanetSpecs()) {
                typeDefaults.put(type.getPlanetType(), type);
            }
        }
        return typeDefaults.get(spec.getPlanetType());
    }

    private static Look pick(PlanetSpecAPI spec, boolean gargantua, String blackHoleStyle) {
        String type = spec.getPlanetType();
        Look look;
        if (NORMAL_STARS.contains(type) || MODDED_STARS.contains(type)) {
            look = Look.CORONA;
        } else if ("star_neutron".equals(type)) {
            look = Look.NEUTRON;
        } else if (BLACK_HOLE.equals(type)) {
            boolean gold = "Gargantua".equals(blackHoleStyle) || (gargantua && !"Purple".equals(blackHoleStyle));
            look = gold ? Look.GARGANTUA : Look.PURPLE_HOLE;
        } else {
            return null;
        }
        PlanetSpecAPI typeDefault = typeDefault(spec);
        return typeDefault == null || isRestyled(spec, typeDefault) ? null : look;
    }

    /** The IDs of this game's few Gargantuas. */
    static Set<String> findGargantuas() {
        return findRare(star -> pick(star.getSpec(), true, null) == Look.GARGANTUA);
    }

    /**
     * The IDs of the 1 to 3 stars or planets of this game that get a rare look: the ones with the lowest seeds. How many depends on the
     * sector's own seed, but never more than a quarter of the candidates, so they stay rare in sectors with few of them.
     * <p>
     * Only looks at those made during map generation, in systems the player can find. Those never change, so neither does the result. Others
     * that appear later, while exploring the Abyss, could otherwise take the place of an existing one.
     */
    static Set<String> findRare(Predicate<PlanetAPI> candidate) {
        List<String> found = new ArrayList<>();
        for (StarSystemAPI system : Global.getSector().getStarSystems()) {
            if (!system.isProcgen() || system.hasTag(Tags.SYSTEM_ABYSSAL) || system.hasTag(Tags.THEME_HIDDEN)) {
                continue;
            }
            for (PlanetAPI planet : system.getPlanets()) {
                if (candidate.test(planet)) {
                    found.add(planet.getId());
                }
            }
        }
        int count = 1 + (int) (seed(String.valueOf(Global.getSector().getSeedString())) * MAX_RARE);
        count = Math.max(1, Math.min(count, found.size() / 4));
        found.sort(Comparator.comparing(StarLooks::seed).thenComparing(Comparator.naturalOrder()));
        return new HashSet<>(found.subList(0, Math.min(count, found.size())));
    }

    /** One that the system doesn't have yet if there is any, beginning with the first. @param used those it has */
    static <T> T unused(List<T> all, int first, Collection<T> used) {
        for (int i = 0; i < all.size(); i++) {
            T next = all.get((first + i) % all.size());
            if (!used.contains(next)) {
                return next;
            }
        }
        return all.get(first);
    }

    /** True if another mod changed how this particular star looks. */
    private static boolean isRestyled(PlanetSpecAPI spec, PlanetSpecAPI typeDefault) {
        return isForeign(spec.getTexture(), typeDefault.getTexture())
                || isForeign(spec.getCloudTexture(), typeDefault.getCloudTexture())
                || isForeign(spec.getCoronaTexture(), typeDefault.getCoronaTexture())
                || (isForeign(spec.getGlowTexture(), typeDefault.getGlowTexture()) && !isDuzahk(spec))
                || !Objects.equals(spec.getPlanetColor(), typeDefault.getPlanetColor())
                || !Objects.equals(spec.getAtmosphereColor(), typeDefault.getAtmosphereColor())
                || !Objects.equals(spec.getCoronaColor(), typeDefault.getCoronaColor());
    }

    private static boolean isDuzahk(PlanetSpecAPI spec) {
        return DUZAHK_GLOW.equals(spec.getGlowTexture()) && DUZAHK_GLOW_COLOR.equals(spec.getGlowColor());
    }

    private static boolean isForeign(String texture, String typeDefault) {
        return texture != null && !texture.isEmpty() && !texture.equals(typeDefault) && !isCelestial(texture);
    }

    /** Whether the picture comes from a mod that only adds or edits stars and planets. We may replace those. */
    static boolean isCelestial(String texture) {
        return texture != null && CELESTIAL_MODS.stream().anyMatch(texture::contains);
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
