package stellarvisuals;

import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

import stellarvisuals.GasStream.Curve;
import stellarvisuals.GasStream.Flow;
import stellarvisuals.GasStream.Kind;
import stellarvisuals.GasStream.Star;

/** Asks GasStream about many systems. Run it with check_streams.py, which writes them. */
public class StreamTest {

    private static int good = 0, bad = 0;
    /** The worst values found, for whoever changes the curve. */
    private static float sharpest = 0f, tightest = 0f, nearest = Float.MAX_VALUE;

    private static void check(boolean right, String what) {
        if (right) {
            good++;
        } else if (++bad <= 20) {
            System.out.println("> WRONG: " + what);
        }
    }

    public static void main(String[] args) throws Exception {
        Random random = new Random(5);
        Map<String, int[]> counts = new TreeMap<>();
        Map<String, Integer> kinds = new TreeMap<>();
        for (String line : Files.readAllLines(Path.of(System.getenv("SYSTEMS")))) {
            String[] parts = line.split("\t");
            List<Star> stars = new ArrayList<>();
            for (int i = 1; i < parts.length; i++) {
                String[] p = parts[i].split(" ");
                stars.add(new Star("system_" + i, Kind.of(p[0]), GasStream.wind(p[0]), Float.parseFloat(p[2]), Float.parseFloat(p[3]), Float.parseFloat(p[1]), Color.WHITE,
                        Integer.parseInt(p[4]), random.nextFloat(), true));
            }
            List<Flow> flows = GasStream.flows(stars);
            int[] count = counts.computeIfAbsent(parts[0], name -> new int[2]);
            count[0]++;
            count[1] += flows.isEmpty() ? 0 : 1;
            for (Flow flow : flows) {
                kinds.merge(parts[0] + ": to " + flow.to().kind(), 1, Integer::sum);
            }
            rules(line, stars, flows);
            for (Flow flow : flows) {
                curve(line, flow, stars);
            }
            same(line, stars, flows, random);
        }
        moving();
        others();
        StringBuilder text = new StringBuilder();
        counts.forEach((name, count) -> text.append(name).append(": ").append(count[1]).append(" of ").append(count[0]).append(" systems with several stars have a stream, "));
        System.out.printf("> %s%s, sharpest bend %.1f degrees, stream at most %.2f as wide as a bend, at least %.0f units from other stars, %d right, %d wrong%n", text, kinds,
                sharpest, tightest, nearest, good, bad);
    }

    private static float gap(Star a, Star b) {
        return (float) Math.hypot(a.x() - b.x(), a.y() - b.y()) - a.radius() - b.radius();
    }

    private static boolean denser(Star a, Star b) {
        return a.kind() != b.kind() ? a.kind().compareTo(b.kind()) < 0 : a.radius() != b.radius() ? a.radius() < b.radius() : a.id().compareTo(b.id()) < 0;
    }

    private static boolean gives(Star star) {
        return star.kind() == Kind.WHITE || star.kind() == Kind.NORMAL;
    }

    private static void rules(String line, List<Star> stars, List<Flow> flows) {
        Set<Star> busy = new HashSet<>();
        for (Flow flow : flows) {
            check(busy.add(flow.from()) & busy.add(flow.to()), "a star with two streams in " + line);
            check(gives(flow.from()) && denser(flow.to(), flow.from()), "the wrong star gives in " + line);
            float gap = gap(flow.from(), flow.to());
            check(gap > 0f && gap < GasStream.FARTHEST && flow.strength() > 0f && flow.strength() <= 1f, "a stream over " + gap + " in " + line);
            check(flow.turn() == -1, "the gas turns against the orbit in " + line);
            check(!GasStream.isMirrored(flow.from().id(), flows), "a star that gives is mirrored in " + line);
            check(GasStream.isMirrored(flow.to().id(), flows), "the disc turns against the gas in " + line);
        }
        for (Star a : stars) {
            for (Star b : stars) {
                if (a != b && !busy.contains(a) && !busy.contains(b) && gives(a) && denser(b, a) && gap(a, b) > 60f && gap(a, b) < GasStream.FARTHEST) {
                    check(false, "no stream in " + line);
                }
            }
        }
        for (Flow flow : flows) { // the largest one that is free and close enough gives
            for (Star other : stars) {
                check(busy.contains(other) || !denser(flow.from(), other) || !gives(other) || gap(other, flow.to()) >= GasStream.FARTHEST, "a larger star could give in " + line);
            }
        }
    }

    private static void curve(String line, Flow flow, List<Star> stars) {
        Curve c = new Curve(flow);
        float a = flow.from().radius(), b = flow.to().radius();
        int last = c.x.length - 1, there = 0;
        while (c.way[there] < c.arrive()) {
            there++;
        }
        boolean numbers = true, onward = true, clear = true, smooth = true, wound = true, left = false;
        for (int i = 0; i <= last; i++) {
            float here = (float) Math.hypot(c.x[i], c.y[i]), to = (float) Math.hypot(c.x[i] - c.distance, c.y[i]);
            for (float value : new float[] {c.x[i], c.y[i], c.dx[i], c.dy[i], c.way[i], c.age[i], c.width[i]}) {
                numbers &= Float.isFinite(value);
            }
            numbers &= c.width[i] > 0f;
            left |= here > a;
            clear &= !left || here > a;
            clear &= i >= there || to > 0.985f * c.rim;
            wound &= i < there || to < 1.01f * c.rim;
            if (i > 0) {
                onward &= c.way[i] > c.way[i - 1] && c.age[i] > c.age[i - 1];
                double turn = Math.abs(Math.atan2(c.dx[i - 1] * c.dy[i] - c.dy[i - 1] * c.dx[i], c.dx[i - 1] * c.dx[i] + c.dy[i - 1] * c.dy[i]));
                sharpest = Math.max(sharpest, (float) Math.toDegrees(turn));
                smooth &= turn < Math.toRadians(10);
                tightest = Math.max(tightest, (float) (turn / (c.way[i] - c.way[i - 1]) * c.width[i]));
            }
        }
        check(numbers, "invalid numbers in " + line);
        check(onward, "the curve goes back in " + line);
        check(clear, "the curve crosses a star in " + line);
        check(wound, "the gas leaves the receiver in " + line);
        check(smooth, "a kink in " + line);
        check(Math.hypot(c.x[0], c.y[0]) < a, "the curve begins outside of its star in " + line);
        check(Math.abs(Math.hypot(c.x[there] - c.distance, c.y[there]) - c.rim) < 0.01f * c.rim, "the curve misses the rim in " + line);
        check(c.rim > b && c.rim < b + c.gap, "a rim of " + c.rim + " in " + line);
        // The third star, in the curve's own directions
        double way = -Math.atan2(flow.to().y() - flow.from().y(), flow.to().x() - flow.from().x());
        for (Star other : stars) {
            if (other != flow.from() && other != flow.to()) {
                float dx = other.x() - flow.from().x(), dy = other.y() - flow.from().y();
                float x = (float) (dx * Math.cos(way) - dy * Math.sin(way)), y = (float) (dx * Math.sin(way) + dy * Math.cos(way)) * flow.turn();
                float closest = Float.MAX_VALUE;
                for (int i = 0; i <= last; i++) {
                    closest = Math.min(closest, (float) Math.hypot(c.x[i] - x, c.y[i] - y) - other.radius() - c.width[i]);
                }
                nearest = Math.min(nearest, closest);
                check(closest > 0f, "the stream runs through another star in " + line);
            }
        }
    }

    /** All the way around the orbit, and in whatever order the game names the stars. */
    private static void same(String line, List<Star> stars, List<Flow> flows, Random random) {
        double angle = random.nextDouble() * 2 * Math.PI;
        List<Star> moved = new ArrayList<>();
        for (Star s : stars) {
            moved.add(new Star(s.id(), s.kind(), s.wind(), (float) (s.x() * Math.cos(angle) - s.y() * Math.sin(angle)), (float) (s.x() * Math.sin(angle) + s.y() * Math.cos(angle)),
                    s.radius(), s.color(), s.turn(), s.seed(), s.ours()));
        }
        Collections.shuffle(moved, random);
        List<Flow> now = GasStream.flows(moved);
        boolean same = now.size() == flows.size();
        for (int i = 0; same && i < flows.size(); i++) {
            Curve before = new Curve(flows.get(i)), after = new Curve(now.get(i));
            same = flows.get(i).from().id().equals(now.get(i).from().id()) && flows.get(i).to().id().equals(now.get(i).to().id());
            for (int k = 0; same && k < before.x.length; k += 7) {
                same = Math.hypot(before.x[k] - after.x[k], before.y[k] - after.y[k]) < 2;
            }
        }
        check(same, "another stream after half an orbit in " + line);
    }

    /** Two stars that drift apart, as mods could make them: nothing may jump. */
    private static void moving() {
        for (Kind kind : Kind.values()) {
            float before = 0f, x = 0f;
            for (float gap = 10f; gap < 2600f; gap += 5f) {
                float b = kind == Kind.HOLE || kind == Kind.NEUTRON ? 180f : 520f;
                List<Flow> flows = GasStream.flows(List.of(star("a", Kind.NORMAL, 0f, 900f, true), star("b", kind, 900f + b + gap, b, true)));
                float strength = flows.isEmpty() ? 0f : flows.get(0).strength();
                check(Math.abs(strength - before) < 0.1f, "the stream to " + kind + " comes or goes suddenly at " + gap);
                before = strength;
                if (!flows.isEmpty()) {
                    Curve c = new Curve(flows.get(0));
                    check(x == 0f || Math.abs(c.x[40] - x) < 12f, "the stream to " + kind + " jumps at " + gap);
                    x = c.x[40];
                }
            }
            check(before == 0f, "a stream to " + kind + " over 2600 units");
        }
    }

    private static Star star(String id, Kind kind, float x, float radius, boolean ours) {
        return new Star(id, kind, 0f, x, 0f, radius, Color.WHITE, -1, 0.5f, ours);
    }

    private static void others() {
        check(GasStream.flows(List.of()).isEmpty() && GasStream.flows(List.of(star("a", Kind.NORMAL, 0f, 900f, true))).isEmpty(), "a stream without two stars");
        check(GasStream.flows(List.of(star("a", Kind.HOLE, 0f, 180f, true), star("b", Kind.NEUTRON, 1500f, 200f, true))).isEmpty(), "a stream between dead stars");
        check(GasStream.flows(List.of(star("a", Kind.NORMAL, 0f, 900f, false), star("b", Kind.HOLE, 2000f, 180f, true))).isEmpty(), "gas from a star of another mod");
        check(GasStream.flows(List.of(star("a", Kind.NORMAL, 0f, 900f, true), star("b", Kind.HOLE, 2000f, 180f, false))).isEmpty(), "gas to a star of another mod");
        check(GasStream.flows(List.of(star("a", Kind.NORMAL, 0f, 600f, true), star("b", Kind.NORMAL, 2000f, 600f, true))).get(0).to().id().equals("a"), "twins don't go by ID");
        check(GasStream.flows(List.of(star("a", Kind.NORMAL, 0f, 900f, true), star("b", Kind.NORMAL, 1000f, 600f, true))).isEmpty(), "a stream between stars that touch");
    }
}
