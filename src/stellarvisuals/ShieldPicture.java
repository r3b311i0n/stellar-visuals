package stellarvisuals;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.fs.graphics.Texture;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShieldAPI;

/**
 * Finds out whether a shield is drawn with one of the game's pictures or one of a mod's. The API doesn't tell, so this looks into
 * the fields of the game's shield, by their type, because their names change with each version of the game.
 *
 * The game doesn't let mods use java.lang.reflect by name. MagicLib does it this way too.
 */
final class ShieldPicture {

    /** The body of small, medium and large shields. The game also loads pictures of a ring for each, but never draws them. */
    private static final List<String> GAME = List.of("graphics/fx/shields64.png", "graphics/fx/shields128c.png", "graphics/fx/shields256.png");

    private final Class<?> shieldClass;
    private final MethodHandle get;
    private final List<Object> fields = new ArrayList<>();
    /** Texture IDs. The names of pictures are missing or changed for some, depending on how the game has loaded them. */
    private final Set<Integer> game = new HashSet<>();

    /**
     * @param shield any shield of the game
     * @throws ReflectiveOperationException or a RuntimeException if this version of the game keeps its pictures in another way
     */
    ShieldPicture(ShieldAPI shield) throws Throwable {
        Class<?> field = Class.forName("java.lang.reflect.Field", false, Class.class.getClassLoader());
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        MethodHandle type = lookup.findVirtual(field, "getType", MethodType.methodType(Class.class));
        MethodHandle open = lookup.findVirtual(field, "setAccessible", MethodType.methodType(void.class, boolean.class));
        MethodHandle fieldsOf = lookup.findVirtual(Class.class, "getDeclaredFields", MethodType.methodType(field.arrayType()));
        get = lookup.findVirtual(field, "get", MethodType.methodType(Object.class, Object.class))
                .asType(MethodType.methodType(Object.class, Object.class, Object.class));
        shieldClass = shield.getClass();
        for (Object each : (Object[]) fieldsOf.invoke(shieldClass)) {
            if ((Class<?>) type.invoke(each) == Texture.class) {
                open.invoke(each, true);
                fields.add(each);
            }
        }
        if (fields.isEmpty()) {
            throw new IllegalStateException("No pictures in " + shieldClass);
        }
        for (String picture : GAME) {
            game.add(Global.getSettings().getSprite(picture).getTextureId());
        }
    }

    /** Mods and scripts can change that at any time, also during a battle. */
    boolean isFromGame(ShieldAPI shield) {
        if (shield.getClass() != shieldClass) {
            return false; // a mod's own kind of shield
        }
        try {
            for (Object field : fields) {
                Object picture = (Object) get.invokeExact(field, (Object) shield);
                if (picture instanceof Texture texture && game.contains(texture.getTextureID())) {
                    return true;
                }
            }
        } catch (Throwable e) {
            throw new IllegalStateException("Can't read the picture of a shield", e);
        }
        return false;
    }
}
