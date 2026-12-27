package stellarvisuals;

import java.util.function.IntFunction;
import java.util.function.IntSupplier;

/**
 * A shader together with the object that draws with it, both made on first use. Keep it in a static field: the plugin makes new renderers
 * on every game load, but shaders only need compiling once.
 */
final class LazyShader<T> {

    private final IntSupplier load;
    private final IntFunction<T> drawing;
    private boolean attempted = false;
    private T ready;

    /** @param load returns the program, or 0 if it can't be used. @param drawing makes the object from the program */
    LazyShader(IntSupplier load, IntFunction<T> drawing) {
        this.load = load;
        this.drawing = drawing;
    }

    /** Must run while the game is drawing. @return null if it can't be used, which is logged once */
    T get() {
        if (!attempted) {
            attempted = true; // first, or a crash would come back in every frame
            int program = load.getAsInt();
            ready = program == 0 ? null : drawing.apply(program);
        }
        return ready;
    }
}
