package stellarvisuals;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/**
 * Gas that a star loses to a denser one close to it. Decides between which stars it flows and along which curve, and draws it. All of that
 * comes from the kinds, sizes and places of the stars, so it fits any that the generator or a mod puts beside each other.
 * It does no harm. The preview uses this class too, so it must not know the game.
 */
public final class GasStream {

    /** The densest first: gas always flows to the denser star. */
    public enum Kind {
        HOLE, NEUTRON, WHITE, NORMAL;

        /** @param type as in planets.json */
        public static Kind of(String type) {
            return switch (type) {
                case "black_hole" -> HOLE;
                case "star_neutron" -> NEUTRON;
                case "star_white" -> WHITE;
                default -> NORMAL;
            };
        }
    }

    /** How much of its gas a star loses to a strong wind, 0 to 1. That gas surrounds the stream in wide, torn clumps, as around Cygnus X-1. */
    public static float wind(String type) {
        return type.equals("star_blue_giant") || type.equals("star_blue_supergiant") ? 1f : 0f;
    }

    /**
     * @param wind  see above
     * @param color of its corona, or of the disc around a black hole
     * @param turn  the way it goes around the other star or their middle: 1 counter-clockwise, -1 clockwise, 0 if it stands still
     * @param seed  0 to 1, different for every star
     * @param ours  whether we may draw on it. Stars that belong to other mods neither give nor receive anything
     */
    public record Star(String id, Kind kind, float wind, float x, float y, float radius, Color color, int turn, float seed, boolean ours) {}

    /** @param strength 0 to 1, less if they are far from each other. @param turn the way the gas goes around the receiver, 1 is counter-clockwise */
    public record Flow(Star from, Star to, float strength, int turn) {}

    /** No gas between stars whose surfaces are farther apart. The generator puts close ones 750 to 3180 units apart, but 98% less than this. */
    static final float FARTHEST = 2400f;
    /** From here on the stream gets weaker, for stars of mods whose distance changes. */
    private static final float WEAKER = 2100f;
    /** Stars that touch have no room for a stream. */
    private static final float CLOSEST = 60f;
    /** The game lets stars go around each other clockwise, and gas goes around its receiver the same way. */
    private static final int USUAL_TURN = -1;
    /** The discs of our black holes turn counter-clockwise (svfx_blackhole.frag, svfx_gargantua.frag). */
    private static final int DISC_TURN = 1;

    /** Of the gas that flows into the disc of a Gargantua. Purple ones have the colour of their corona. */
    public static final Color GOLD = new Color(255, 176, 87);

    private static final int WAY = 72, AROUND = 96;
    /** Chosen by the user at the farthest zoom of the game: twice as wide was too thick. */
    private static final float THICKNESS = 0.5f;
    /** The mesh is so many times as wide as the stream, for loose strands. */
    private static final float ROOM = 3f;

    /** The denser star first. Never asks where they are, or the gas would change its mind while they move. */
    private static final Comparator<Star> DENSER = Comparator.comparing(Star::kind).thenComparing(Star::radius).thenComparing(Star::id);

    /** Between which of these stars gas flows. Each gives or receives once at most. */
    public static List<Flow> flows(List<Star> stars) {
        List<Star> all = new ArrayList<>(stars);
        all.sort(DENSER);
        List<Flow> flows = new ArrayList<>();
        Set<Star> busy = new HashSet<>();
        for (Star to : all) {
            // The largest one gives. All after it in the list are less dense
            for (int i = all.size() - 1; all.get(i) != to; i--) {
                Star from = all.get(i);
                float strength = from.ours && to.ours && from.kind.compareTo(Kind.NEUTRON) > 0 && !busy.contains(from) && !busy.contains(to) ? strength(from, to) : 0f;
                if (strength > 0f) {
                    flows.add(new Flow(from, to, strength, to.turn != 0 ? to.turn : from.turn != 0 ? from.turn : USUAL_TURN));
                    busy.add(from);
                    busy.add(to);
                }
            }
        }
        return flows;
    }

    /** Whether gas flows on the screen, as far as the stars tell. @param view asks for a circle: x, y and radius */
    public static boolean isInView(Flow flow, View view) {
        Star a = flow.from, b = flow.to;
        return view.isNear((a.x + b.x) / 2f, (a.y + b.y) / 2f, distance(a, b) / 2f + 4.5f * b.radius); // its disc is up to 4.3 radii wide
    }

    public interface View {
        boolean isNear(float x, float y, float radius);
    }

    /** Whether the disc of this black hole has to be drawn mirrored, because the gas it gets would turn against it otherwise. */
    public static boolean isMirrored(String hole, List<Flow> flows) {
        for (Flow flow : flows) {
            if (flow.to.id.equals(hole)) {
                return flow.turn != DISC_TURN;
            }
        }
        return false;
    }

    private static float strength(Star from, Star to) {
        float gap = distance(from, to) - from.radius - to.radius;
        if (!(gap > CLOSEST) || gap >= FARTHEST || from.radius <= 0f || to.radius <= 0f) {
            return 0f;
        }
        return Math.min(1f, (gap - CLOSEST) / CLOSEST) * Math.min(1f, (FARTHEST - gap) / (FARTHEST - WEAKER));
    }

    private static float distance(Star a, Star b) {
        return (float) Math.hypot(b.x - a.x, b.y - a.y);
    }

    /**
     * The curve that the gas follows. In here the giver is at (0, 0), the receiver at (distance, 0), and the gas turns counter-clockwise.
     * It bends to one side because both stars move, falls past the receiver, and winds around it from rim inwards.
     */
    static final class Curve {
        final float distance, gap, rim, neck;
        final float[] x = new float[WAY + AROUND + 1], y = new float[x.length];
        /** Along the curve: the way in units, how long the gas took, in units of the noise, and half the width of the stream. */
        final float[] way = new float[x.length], age = new float[x.length], width = new float[x.length];
        /** Direction at each point. */
        final float[] dx = new float[x.length], dy = new float[x.length];
        /** Where on the rim it arrives, in radians. */
        final double arrival;

        Curve(Flow flow) {
            float a = flow.from.radius, b = flow.to.radius;
            distance = distance(flow.from, flow.to);
            gap = distance - a - b;
            rim = rim(flow.to.kind, b, gap);
            float vary = flow.from.seed - 0.5f;
            neck = 0.05f * (float) Math.sqrt(a * gap) * (1f + 0.35f * vary);

            // From the giver straight towards the receiver, then along its rim. A straight line would touch the rim at the angle with the acos
            float room = distance - a;
            arrival = Math.PI + Math.acos(Math.min(1f, rim / room)) + 0.28 + 0.16 * vary;
            float x0 = 0.86f * a, x3 = distance + rim * (float) Math.cos(arrival), y3 = rim * (float) Math.sin(arrival);
            float length = (float) Math.hypot(x3 - x0, y3), lean = -0.10f + 0.10f * vary;
            float x1 = x0 + 0.45f * length * (float) Math.cos(lean), y1 = 0.45f * length * (float) Math.sin(lean);
            float x2 = x3 + 0.40f * length * (float) Math.sin(arrival), y2 = y3 - 0.40f * length * (float) Math.cos(arrival);
            for (int i = 0; i <= WAY; i++) {
                float t = (float) i / WAY, r = 1f - t;
                x[i] = r * r * r * x0 + 3f * r * r * t * x1 + 3f * r * t * t * x2 + t * t * t * x3;
                y[i] = 3f * r * r * t * y1 + 3f * r * t * t * y2 + t * t * t * y3;
            }
            float inner = switch (flow.to.kind) {
                case HOLE -> Math.min(1.7f * b, 0.6f * rim);
                case NEUTRON -> 1.2f * b;
                case WHITE -> 1.05f * b;
                case NORMAL -> 0.97f * b;
            };
            double turns = flow.to.kind == Kind.NORMAL ? 0.8 : 1.15;
            for (int i = 1; i <= AROUND; i++) {
                float t = (float) i / AROUND, r = rim + (Math.min(inner, rim) - rim) * t * t * (1.6f - 0.6f * t);
                double angle = arrival + 2 * Math.PI * turns * t;
                x[WAY + i] = distance + r * (float) Math.cos(angle);
                y[WAY + i] = r * (float) Math.sin(angle);
            }

            for (int i = 0; i < x.length; i++) {
                int before = Math.max(0, i - 1), after = Math.min(x.length - 1, i + 1);
                float along = (float) Math.hypot(x[after] - x[before], y[after] - y[before]);
                dx[i] = (x[after] - x[before]) / along;
                dy[i] = (y[after] - y[before]) / along;
                if (i > 0) {
                    way[i] = way[i - 1] + (float) Math.hypot(x[i] - x[i - 1], y[i] - y[i - 1]);
                }
            }
            for (int i = 0; i < x.length; i++) {
                float out = Math.max(0f, way[i] - 0.14f * a) / gap, near = Math.min(1f, way[i] / way[WAY]);
                width[i] = THICKNESS * (neck * (1f + 0.45f * near) + (0.26f * a - neck) * (float) Math.exp(-out / 0.11f));
                if (i > 0) { // it falls faster and faster, which draws out everything in it
                    age[i] = age[i - 1] + (way[i] - way[i - 1]) / (neck * (0.9f + 2.4f * near * near));
                }
            }
        }

        /** How far from its middle the receiver catches the gas. The discs of black holes are 4.2 radii wide, but hardly seen at their edge. */
        private static float rim(Kind kind, float radius, float gap) {
            return radius + switch (kind) {
                case HOLE -> Math.min(2.3f * radius, 0.6f * gap);
                case NEUTRON -> Math.min(1.5f * radius, 0.32f * gap);
                case WHITE -> Math.min(0.5f * radius, 0.28f * gap);
                case NORMAL -> Math.min(0.12f * radius, 0.18f * gap);
            };
        }

        /** The way until it reaches the rim. */
        float arrive() {
            return way[WAY];
        }
    }

    /** What the shader has to draw. */
    private static final int STREAM = 0, DISC = 1, SPOT = 2;

    private final int program;
    private final int uTime, uSeed, uTint, uHot, uAlpha, uWind, uPart, uRadius, uRim, uNeck, uArrive, uFar, uSpot, uKind;

    /** @param program svfx_flare.vert with svfx_common.frag and the shader for streams */
    public GasStream(int program) {
        this.program = program;
        uTime = GL20.glGetUniformLocation(program, "time");
        uSeed = GL20.glGetUniformLocation(program, "seed");
        uTint = GL20.glGetUniformLocation(program, "tint");
        uHot = GL20.glGetUniformLocation(program, "hot");
        uAlpha = GL20.glGetUniformLocation(program, "alpha");
        uWind = GL20.glGetUniformLocation(program, "wind");
        uPart = GL20.glGetUniformLocation(program, "part");
        uRadius = GL20.glGetUniformLocation(program, "radius");
        uRim = GL20.glGetUniformLocation(program, "rim");
        uNeck = GL20.glGetUniformLocation(program, "neck");
        uArrive = GL20.glGetUniformLocation(program, "arrive");
        uFar = GL20.glGetUniformLocation(program, "far");
        uSpot = GL20.glGetUniformLocation(program, "spot");
        uKind = GL20.glGetUniformLocation(program, "kind");
    }

    /**
     * @param front true for the glow on the surface of the receiver, over the stars. False for everything else, behind them
     * @param time  in seconds
     */
    public void draw(Flow flow, boolean front, double time, float alpha) {
        Star from = flow.from, to = flow.to;
        if (front && to.kind != Kind.NORMAL) {
            return; // their disc catches the gas
        }
        Curve curve = new Curve(flow);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        GL11.glPushMatrix();
        try {
            GL11.glDisable(GL11.GL_CULL_FACE); // clockwise ones are mirrored
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GL11.glTranslatef(from.x, from.y, 0f);
            GL11.glRotated(Math.toDegrees(Math.atan2(to.y - from.y, to.x - from.x)), 0, 0, 1);
            GL11.glScalef(1f, flow.turn, 1f);

            GL20.glUseProgram(program);
            GL20.glUniform1f(uTime, (float) (time % StarShader.TIME_PERIOD));
            GL20.glUniform1f(uSeed, from.seed);
            color(uTint, from.color);
            color(uHot, to.color);
            GL20.glUniform1f(uAlpha, alpha * flow.strength);
            GL20.glUniform1f(uWind, from.wind);
            GL20.glUniform1f(uRadius, to.radius);
            GL20.glUniform1f(uRim, curve.rim);
            GL20.glUniform1f(uNeck, curve.neck);
            GL20.glUniform1f(uArrive, curve.arrive());
            GL20.glUniform1f(uFar, curve.way[curve.way.length - 1]);
            GL20.glUniform2f(uSpot, (float) Math.cos(curve.arrival), (float) Math.sin(curve.arrival));
            GL20.glUniform1f(uKind, to.kind.ordinal());

            if (front) {
                around(curve.distance, 1.05f * to.radius, SPOT);
                return;
            }
            if (to.kind != Kind.HOLE) { // those have a disc of their own
                around(curve.distance, 1.7f * curve.rim, DISC);
            }
            GL20.glUniform1f(uPart, STREAM);
            ribbon(curve.x, curve.y, curve.dx, curve.dy, curve.way, curve.age, curve.width);
        } finally {
            GL20.glUseProgram(0);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    private static void color(int uniform, Color color) {
        GL20.glUniform3f(uniform, color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f);
    }

    /** A square around the receiver. The shader gets the place relative to its middle, in units. */
    private void around(float x, float half, int part) {
        GL20.glUniform1f(uPart, part);
        StarShader.square(x, 0f, half, half);
    }

    /** The shader gets the way along the curve and the place beside it in units, then the age of the gas and half the width of the stream. */
    private static void ribbon(float[] x, float[] y, float[] dx, float[] dy, float[] way, float[] age, float[] width) {
        for (int side = -1; side <= 1; side += 2) { // two halves, or the curve would be crooked in the middle
            GL11.glBegin(GL11.GL_QUAD_STRIP);
            for (int i = 0; i < x.length; i++) {
                float across = side * ROOM * width[i];
                GL11.glTexCoord4f(way[i], 0f, age[i], width[i]);
                GL11.glVertex2f(x[i], y[i]);
                GL11.glTexCoord4f(way[i], across, age[i], width[i]);
                GL11.glVertex2f(x[i] - dy[i] * across, y[i] + dx[i] * across);
            }
            GL11.glEnd();
        }
    }
}
