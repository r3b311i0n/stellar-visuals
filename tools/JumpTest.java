package stellarvisuals;

import java.awt.Color;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.fs.graphics.util.Fader;
import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.JumpPointAPI;
import com.fs.starfarer.api.campaign.JumpPointAPI.JumpDestination;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.OrbitAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.characters.AbilityPlugin;
import com.fs.starfarer.api.combat.MutableStat;
import com.fs.starfarer.api.combat.ShipAPI.HullSize;
import com.fs.starfarer.api.fleet.FleetMemberViewAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.campaign.BaseLocation;
import com.fs.starfarer.campaign.CampaignEngine;
import com.fs.starfarer.campaign.fleet.CampaignFleet;
import com.fs.starfarer.campaign.fleet.CampaignFleetMemberView;
import com.fs.starfarer.campaign.fleet.CampaignFleetView;
import com.fs.starfarer.campaign.fleet.FleetMember;
import com.fs.starfarer.campaign.fleet.MutableFleetStats;
import com.fs.starfarer.combat.CombatViewport;
import com.fs.starfarer.loading.specs.O00o;
import org.lwjgl.util.vector.Vector2f;

/**
 * Started by check_jumps.py. The game's own script for jumps moves fleets that only pretend to be some, while JumpWatch looks on.
 * In the package of the mod, because it uses what is hidden from others.
 */
public class JumpTest {

    private static final float DT = 1 / 60f;
    private static final sun.misc.Unsafe UNSAFE = unsafe();

    private static int good = 0, bad = 0;
    private static String scene = "";

    private static Engine engine;
    private static JumpWatch watch;
    private static CombatViewport viewport;
    /** The watch must only read. */
    private static boolean watching;
    private static int noises;

    public static void main(String[] args) throws Exception {
        SpriteAPI sprite = pretend(SpriteAPI.class, (n, b) -> n.equals("getHeight") ? 300f : n.equals("getWidth") ? 150f : missing(n));
        // Classes of the game read many settings when they are loaded, none of which matters here
        Global.setSettings((SettingsAPI) Proxy.newProxyInstance(JumpTest.class.getClassLoader(), new Class<?>[] {SettingsAPI.class}, (proxy, method, a) -> {
            Class<?> type = method.getReturnType();
            return type == SpriteAPI.class ? sprite : type == boolean.class ? (Object) false : type == float.class ? (Object) 1f : type == int.class ? (Object) 1
                    : type == Color.class ? Color.WHITE : type == String.class ? "" : null;
        }));
        for (int fast : new int[] {1, 3}) {
            String speed = fast == 1 ? "" : ", sped up";
            player(5, fast, "The player, 5 ships" + speed);
            player(1, fast, "The player, 1 ship" + speed);
            player(30, fast, "The player, 30 ships" + speed);
            others(1, fast, "Another fleet, 1 ship" + speed);
            others(12, fast, "Another fleet, 12 ships" + speed);
        }
        withinOneSystem();
        windUp();
        unseen();
        System.out.println("> " + good + " right, " + bad + " wrong");
    }

    /** Leaves through a jump point, and arrives in open hyperspace. */
    private static void player(int ships, int fast, String name) throws Exception {
        scene = name;
        Place system = start(), hyper = place(true);
        SectorEntityToken point = token(system, 300f, 0f, 75f, true, false);
        system.points.add(point);
        SectorEntityToken open = token(hyper, 5000f, 5000f, 0f, false, false);
        Fleet fleet = fleet(system, 260f, 10f, ships, true);
        EveryFrameScript script = jump(fleet, point, open, 0f);

        Record out = new Record(), in = new Record();
        JumpFx.Passage passage = new JumpFx.Passage();
        float before = -1f, most = -1f, backwards = 0f, jumpedOver = 0f;
        int began = 0, drawnDark = 0, dark = 0;
        float took = 0f;
        for (int frame = 0; frame < 1500; frame++) {
            int noisesBefore = noises;
            boolean wasMoving = !script.isDone();
            step(script, fast, fleet);
            LocationAPI here = engine.where;
            (here == system ? out : in).look(fast);
            float shown = viewport.getAlphaMult(), at = passage.follow(fleet.isInHyperspaceTransition(), here, shown, DT);
            if (noises > noisesBefore) {
                check(shown < 1f && at >= 0f, "the static would begin before our own way through");
            }
            if (at >= 0f) {
                began += before < 0f ? 1 : 0;
                if (before >= 0f) {
                    backwards = Math.max(backwards, before - at);
                    jumpedOver = Math.max(jumpedOver, at - before);
                }
                most = Math.max(most, at);
                took += DT;
            }
            if (shown < 0.5f) {
                dark++;
                drawnDark += at > 0.1f && at < 0.95f ? 1 : 0;
            }
            before = at;
            if (!wasMoving && watch.fx.isEmpty() && at < 0f) {
                break;
            }
        }
        check(script.isDone(), "the jump never ended");
        check(noises == 1, "the static began " + noises + " times");
        out.expect(ships, 0, 1, JumpFx.Place.POINT);
        in.expect(0, ships, 1, JumpFx.Place.SPACE);
        check(began == 1, "the way through began " + began + " times");
        check(backwards == 0f, "the way through went back by " + backwards);
        check(jumpedOver < 0.12f * fast, "the way through leaped by " + jumpedOver);
        check(most > 0.9f, "the way through ended at " + most);
        check(dark > 0 && drawnDark == dark, "nothing was drawn in " + (dark - drawnDark) + " of " + dark + " dark frames");
        check(fast > 1 || Math.abs(took - 0.75f) < 0.08f, "the way through took " + took + " s");
        check(watch.fx.isEmpty(), "something was left over");
        // The next jump has to work the same way
        check(passage.follow(false, hyper, 1f, DT) < 0f && passage.follow(true, hyper, 0.9f, DT) >= 0f, "the second jump has no way through");
    }

    /** A fleet of the computer leaves at a jump point, another arrives at one. */
    private static void others(int ships, int fast, String name) throws Exception {
        scene = name + " leaves";
        Place system = start(), hyper = place(true);
        SectorEntityToken point = token(system, 300f, 0f, 75f, true, false), far = token(hyper, 5000f, 5000f, 75f, true, false);
        system.points.add(point);
        Fleet fleet = fleet(system, 600f, 0f, ships, false);
        run(jump(fleet, point, far, 0f), fast, fleet).expect(ships, 0, 1, JumpFx.Place.POINT);
        check(fleet.where == hyper, "the fleet is still there");

        scene = name + " arrives";
        start();
        engine.where = system;
        fleet = fleet(hyper, 5000f, 5000f, ships, false);
        run(jump(fleet, far, point, 0f), fast, fleet).expect(0, ships, 1, JumpFx.Place.POINT);
    }

    private static void withinOneSystem() throws Exception {
        for (int kind = 0; kind < 8; kind++) {
            boolean player = kind % 2 == 0;
            int fast = kind % 4 < 2 ? 1 : 3, ships = kind < 4 ? 6 : 1;
            scene = "From gate to gate within one system, " + (player ? "the player, " : "another fleet, ") + ships + " ships" + (fast == 1 ? "" : ", sped up");
            Place system = start();
            SectorEntityToken first = token(system, 0f, 0f, 120f, false, true), second = token(system, 900f, 900f, 120f, false, true);
            system.gates.add(first);
            system.gates.add(second);
            Fleet fleet = fleet(system, 20f, 0f, ships, player);
            EveryFrameScript script = jump(fleet, first, second, 2f);
            Record record = new Record();
            JumpFx.Passage passage = new JumpFx.Passage();
            float at = -1f, most = -1f;
            int began = 0;
            for (int i = 0; i < 1500 && (!script.isDone() || at >= 0f); i++) {
                step(script, fast, fleet);
                record.look(fast);
                float next = passage.follow(fleet.isInHyperspaceTransition(), engine.where, viewport.getAlphaMult(), DT);
                began += at < 0f && next >= 0f ? 1 : 0;
                check(next < 0f || next >= at, "the way through went back");
                at = next;
                most = Math.max(most, at);
            }
            check(script.isDone() && at < 0f, "the jump never ended");
            check(began == (player ? 1 : 0) && (!player || most > 0.9f), "the way through began " + began + " times and came to " + most);
            check(end(fleet, record) < 1.1f, "its light stayed");
            record.expect(ships, ships, 2, JumpFx.Place.GATE);
        }
    }

    private static void windUp() throws Exception {
        scene = "Transverse jump";
        Place system = start(), hyper = place(true);
        system.points.add(token(system, 60f, 0f, 75f, true, false)); // must not be taken for the way out
        Fleet fleet = fleet(system, 0f, 0f, 4, true);
        Record record = new Record();
        float largest = 0f;
        for (int i = 0; i <= 240; i++) {
            fleet.level = i / 240f;
            step(null, 1, fleet);
            record.look(1);
            largest = Math.max(largest, watch.fx.openings.isEmpty() ? 0f : watch.fx.openings.get(0).open);
        }
        check(Math.abs(largest - JumpFx.WOUND_UP) < 0.03f, "it opened to " + largest + " while winding up");
        fleet.level = 0f;
        EveryFrameScript script = jump(fleet, fleet, token(hyper, 5000f, 5000f, 0f, false, false), 0f);
        while (engine.where == system) {
            step(script, 1, fleet);
            if (engine.where == system) {
                record.look(1);
            }
        }
        record.expect(4, 0, 1, JumpFx.Place.SPACE);

        scene = "Transverse jump that is broken off";
        system = start();
        fleet = fleet(system, 0f, 0f, 4, true);
        record = new Record();
        for (int i = 0; i < 150; i++) {
            fleet.level = i / 240f;
            step(null, 1, fleet);
            record.look(1);
        }
        fleet.level = 0f;
        float ends = end(fleet, record);
        record.expect(0, 0, 1, JumpFx.Place.SPACE);
        check(ends < 1f, "the opening stayed for " + ends + " s");

        scene = "Pause";
        fleet.level = 0.5f;
        for (int i = 0; i < 40; i++) {
            step(null, 1, fleet);
        }
        float open = watch.fx.openings.get(0).open, age = watch.fx.openings.get(0).age;
        for (int i = 0; i < 40; i++) {
            step(null, 0, fleet);
        }
        check(watch.fx.openings.size() == 1 && watch.fx.openings.get(0).open == open && watch.fx.openings.get(0).age == age, "something moved during a pause");
    }

    private static void unseen() throws Exception {
        for (int kind = 0; kind < 4; kind++) {
            scene = new String[] {"A hidden fleet", "A fleet out of sensor range", "A fleet that is no contact", "A fleet outside the view"}[kind];
            Place system = start();
            SectorEntityToken point = token(system, 300f, 0f, 75f, true, false);
            system.points.add(point);
            Fleet fleet = fleet(system, 300f, 0f, 5, false);
            if (kind == 0) fleet.hidden = true;
            if (kind == 1) fleet.sensor = 0f;
            if (kind == 2) fleet.contact = 0f;
            if (kind == 3) {
                point.getLocation().set(9000f, 0f);
                fleet.at.set(9000f, 0f);
            }
            fleet.level = 0.5f;
            for (int i = 0; i < 30; i++) {
                step(null, 1, fleet);
                check(watch.fx.isEmpty(), "the winding up shows");
            }
            fleet.level = 0f;
            EveryFrameScript script = jump(fleet, point, token(place(true), 0f, 0f, 75f, true, false), 0f);
            boolean shown = false;
            while (!script.isDone()) {
                step(script, 1, fleet);
                shown |= !watch.fx.isEmpty();
            }
            check(!shown, "its jump shows");
        }
        for (boolean arrives : new boolean[] {true, false}) {
            scene = "A fleet that comes into view while it " + (arrives ? "arrives" : "leaves");
            Place system = start(), other = place(true);
            SectorEntityToken point = token(system, 300f, 0f, 75f, true, false), far = token(other, 0f, 0f, 75f, true, false);
            system.points.add(point);
            Fleet fleet = fleet(arrives ? other : system, 300f, 0f, 20, false);
            EveryFrameScript script = arrives ? jump(fleet, far, point, 0f) : jump(fleet, point, far, 0f);
            fleet.sensor = 0f;
            Set<Ship> there = new HashSet<>();
            Record record = new Record();
            boolean seen = false;
            for (int still = 0; !script.isDone() && (fleet.where == system || arrives);) {
                step(script, 1, fleet);
                if (fleet.sensor == 0f) {
                    still = 0;
                    for (Ship ship : fleet.ships) {
                        still += fleet.where == system && ship.getExtraAlphaMult() > 0f && !ship.isJittering() ? 1 : 0;
                    }
                    if (arrives ? still == 5 : fleet.ships.get(0).getExtraAlphaMult() == 0f) {
                        fleet.sensor = 1f;
                    }
                } else if (fleet.where == system) {
                    if (!seen) { // counted now, because another ship can be done in this very frame
                        seen = true;
                        fleet.ships.stream().filter(s -> arrives ? s.getExtraAlphaMult() > 0f && !s.isJittering() : s.getExtraAlphaMult() == 0f).forEach(there::add);
                    }
                    record.look(1);
                }
            }
            check(!there.isEmpty(), "the test missed it");
            check(there.stream().noneMatch(s -> record.keysArrived.contains(s) || record.keysLeft.contains(s)), "ships that were done move again");
            // A known limit: the last ship can go in the same frame as its fleet. If it was shaking before we saw it, it is just gone
            int missed = arrives || record.keysLeft.contains(fleet.ships.get(19)) ? 0 : 1;
            check((arrives ? record.arrived : record.left).size() == 20 - there.size() - missed, (arrives ? record.arrived : record.left).size() + " ships moved");
        }
        scene = "A fleet that is half seen, then lost";
        Place system = start();
        Fleet fleet = fleet(system, 0f, 0f, 5, false);
        fleet.sensor = 0.5f;
        fleet.level = 0.5f;
        for (int i = 0; i < 60; i++) {
            step(null, 1, fleet);
        }
        check(watch.fx.openings.size() == 1 && watch.fx.openings.get(0).light == 0.5f, "its opening is not half as bright");
        fleet.sensor = 0f;
        float ends = end(fleet, new Record());
        check(ends < 1f, "its opening stayed for " + ends + " s");
    }

    // ---- What happened

    private static final class Record {
        final Set<JumpFx.Opening> openings = new HashSet<>();
        final Set<JumpFx.Ship> left = new HashSet<>(), arrived = new HashSet<>();
        final Set<Object> keysLeft = new HashSet<>(), keysArrived = new HashSet<>();
        boolean cameBack = false, late = false, wrongPlace = false;

        void look(int fast) {
            openings.addAll(watch.fx.openings);
            for (JumpFx.Ship s : watch.fx.ships) {
                if (s.gone >= 0f) {
                    left.add(s);
                    keysLeft.add(s.key);
                    late |= s.shake < 0.94f; // the game's second and ours may differ by a frame or two
                    if (s.drawn) {
                        cameBack |= JumpBatch.progress(s) < 0.8f;
                    }
                }
                if (s.came >= 0f) {
                    arrived.add(s);
                    keysArrived.add(s.key);
                }
                wrongPlace |= Math.hypot(s.toX - s.x, s.toY - s.y) > 121f || s.half <= 0f || s.red <= 0f;
            }
        }

        void expect(int leave, int arrive, int openings, JumpFx.Place place) {
            check(left.size() == leave && keysLeft.size() == leave, left.size() + " times a ship left, not " + leave);
            check(arrived.size() == arrive && keysArrived.size() == arrive, arrived.size() + " times a ship arrived, not " + arrive);
            check(this.openings.size() == openings, this.openings.size() + " openings, not " + openings);
            check(this.openings.stream().allMatch(o -> o.place == place), "an opening isn't at " + place);
            check(this.openings.stream().allMatch(o -> o.radius >= 45f && o.radius <= 150f), "an opening has an odd size");
            check(!cameBack, "a ship came back after it was gone");
            check(!late, "a ship was gone too early");
            check(!wrongPlace, "a ship was drawn in from an odd place");
        }
    }

    private static Record run(EveryFrameScript script, int fast, Fleet fleet) throws Exception {
        Record record = new Record();
        for (int i = 0; i < 3000 && !script.isDone(); i++) {
            step(script, fast, fleet);
            record.look(fast);
        }
        check(script.isDone(), "the jump never ended");
        float ends = end(fleet, record);
        check(ends < 1.1f, "its light stayed for " + ends + " s");
        return record;
    }

    /** @return seconds until nothing is left */
    private static float end(Fleet fleet, Record record) throws Exception {
        for (int i = 0; i < 300; i++) {
            if (watch.fx.isEmpty()) {
                return i * DT;
            }
            step(null, 1, fleet);
            record.look(1);
        }
        return 99f;
    }

    /** One picture: the script and the ships move, then we look. */
    private static void step(EveryFrameScript script, int fast, Fleet fleet) throws Exception {
        for (int i = 0; i < fast; i++) {
            if (script != null && !script.isDone()) {
                script.advance(DT);
            }
            for (Ship ship : fleet.ships) {
                ship.shake();
            }
            fleet.move();
        }
        if (fleet.player) {
            viewport.setCenter(new Vector2f(fleet.at));
        }
        watching = true;
        watch.read(engine.where, viewport, fast * DT);
        watching = false;
    }

    // ---- The world

    private static Place start() throws Exception {
        engine = (Engine) UNSAFE.allocateInstance(Engine.class);
        Class<?> screen = Class.forName("com.fs.starfarer.campaign.CampaignEngine$o");
        set(CampaignEngine.class, engine, "campaignUI", Proxy.newProxyInstance(JumpTest.class.getClassLoader(), new Class<?>[] {screen}, (p, m, a) -> {
            if (m.getName().equals("showNoise")) {
                noises++;
                return null;
            }
            return missing(m.getName());
        }));
        viewport = new CombatViewport(-1000f, -600f, 2000f, 1200f);
        set(CampaignEngine.class, engine, "viewport", viewport);
        set(CampaignEngine.class, null, "instance", engine);
        Global.setSector(engine);
        noises = 0;
        watch = new JumpWatch();
        Place place = place(false);
        engine.where = place;
        return place;
    }

    /** The game's own script, started like in CampaignEngine.doHyperspaceTransition. */
    private static EveryFrameScript jump(Fleet fleet, SectorEntityToken from, SectorEntityToken to, float delay) throws Exception {
        JumpDestination aim = new JumpDestination(to, null);
        fleet.setInJumpTransition(true);
        fleet.setJumpDestination(aim);
        Constructor<?> script = Class.forName("com.fs.starfarer.campaign.CampaignEngine$2").getDeclaredConstructors()[0];
        script.setAccessible(true);
        return (EveryFrameScript) script.newInstance(engine, delay, fleet, aim, from, fleet.player);
    }

    static class Engine extends CampaignEngine {
        BaseLocation where;

        Engine() {
            throw new IllegalStateException();
        }

        @Override
        public BaseLocation getCurrentLocation() {
            return where;
        }

        @Override
        public void setCurrentLocation(LocationAPI location) {
            where = (BaseLocation) location;
        }

        @Override
        public void reportFleetJumped(CampaignFleetAPI fleet, SectorEntityToken from, JumpDestination to) {
        }
    }

    /** The constructors of the game's classes need a running game, so these are made without one and filled by hand. */
    static class Place extends BaseLocation {
        List<CampaignFleetAPI> fleets;
        List<SectorEntityToken> points, gates;
        boolean hyper;

        Place() {
            super(false);
        }

        @Override
        public void addEntity(SectorEntityToken entity) {
            fleets.add((CampaignFleetAPI) entity);
            ((Fleet) entity).where = this;
        }

        @Override
        public void removeEntity(SectorEntityToken entity) {
            fleets.remove(entity);
        }

        @Override
        public List<CampaignFleetAPI> getFleets() {
            return fleets;
        }

        @Override
        public List<SectorEntityToken> getJumpPoints() {
            return points;
        }

        @Override
        public List<SectorEntityToken> getEntitiesWithTag(String tag) {
            return gates;
        }

        @Override
        public boolean isHyperspace() {
            return hyper;
        }

        @Override
        public boolean isCurrentLocation() {
            return engine.where == this;
        }
    }

    private static Place place(boolean hyper) throws Exception {
        Place place = (Place) UNSAFE.allocateInstance(Place.class);
        place.fleets = new ArrayList<>();
        place.points = new ArrayList<>();
        place.gates = new ArrayList<>();
        place.hyper = hyper;
        return place;
    }

    /** A jump point, a gate or just a place. */
    private static SectorEntityToken token(Place where, float x, float y, float radius, boolean point, boolean gate) {
        Vector2f at = new Vector2f(x, y);
        return JumpTest.<SectorEntityToken>pretend(point ? JumpPointAPI.class : SectorEntityToken.class, (name, a) -> switch (name) {
            case "getContainingLocation" -> where;
            case "getLocation" -> at;
            case "getRadius" -> radius;
            case "hasTag" -> gate && a[0].equals("gate");
            default -> missing(name);
        });
    }

    static class Fleet extends CampaignFleet {
        Vector2f at, aim;
        BaseLocation where;
        List<Ship> ships;
        boolean player, hidden, jumping;
        float sensor, contact, level;
        JumpDestination to;

        void move() {
            if (aim != null) { // about as fast as a fleet
                float far = (float) Math.hypot(aim.x - at.x, aim.y - at.y), way = Math.min(far, 300f * DT);
                if (far > 0f) {
                    at.translate((aim.x - at.x) / far * way, (aim.y - at.y) / far * way);
                }
            }
        }

        @Override
        public CampaignFleetView getFleetView() {
            return view;
        }

        Views view;

        @Override
        @SuppressWarnings("unchecked")
        public List<FleetMemberViewAPI> getViews() {
            return (List<FleetMemberViewAPI>) (List<?>) ships;
        }

        @Override
        public MutableFleetStats getStats() {
            return STATS;
        }

        @Override
        public BaseLocation getContainingLocation() {
            return where;
        }

        @Override
        public Vector2f getLocation() {
            return at;
        }

        @Override
        public void setLocation(float x, float y) {
            at.set(x, y);
            aim = null;
        }

        @Override
        public Vector2f getVelocity() {
            return new Vector2f();
        }

        @Override
        public com.fs.starfarer.campaign.util.A getIndicator() {
            return INDICATOR;
        }

        @Override
        public void setMoveDestinationOverride(float x, float y) {
            aim = new Vector2f(x, y);
        }

        @Override
        public BaseLocation getMoveDestinationSetWhileInLocation() {
            return null;
        }

        @Override
        public void setNoEngaging(float seconds) {
        }

        @Override
        public void setOrbit(OrbitAPI orbit) {
        }

        @Override
        public boolean isInCurrentLocation() {
            return where == engine.where;
        }

        @Override
        public boolean isInHyperspaceTransition() {
            return jumping;
        }

        @Override
        public void setInJumpTransition(boolean jumping) {
            this.jumping = jumping;
        }

        @Override
        public void setInJumpTransitionWarpOutStage(boolean leaves) {
        }

        @Override
        public JumpDestination getJumpDestination() {
            return to;
        }

        @Override
        public void setJumpDestination(JumpDestination to) {
            this.to = to;
        }

        @Override
        public boolean isPlayerFleet() {
            return player;
        }

        @Override
        public boolean isHidden() {
            return hidden;
        }

        @Override
        public float getSensorFaderBrightness() {
            return sensor;
        }

        @Override
        public float getSensorContactFaderBrightness() {
            return contact;
        }

        @Override
        public float getRadius() {
            return 40f;
        }

        @Override
        public float getFacing() {
            return 30f;
        }

        @Override
        public AbilityPlugin getAbility(String id) {
            return !id.equals("fracture_jump") ? null : pretend(AbilityPlugin.class, (name, a) -> switch (name) {
                case "isInProgress" -> level > 0f;
                case "getLevel" -> level;
                default -> missing(name);
            });
        }
    }

    private static Fleet fleet(Place where, float x, float y, int ships, boolean player) throws Exception {
        Fleet fleet = (Fleet) UNSAFE.allocateInstance(Fleet.class);
        fleet.at = new Vector2f(x, y);
        fleet.player = player;
        fleet.sensor = fleet.contact = 1f;
        fleet.ships = new ArrayList<>();
        for (int i = 0; i < ships; i++) {
            Ship ship = (Ship) UNSAFE.allocateInstance(Ship.class);
            ship.fleet = fleet;
            ship.off = new Vector2f(12f * (float) Math.sqrt(i) * (float) Math.cos(2.4 * i), 12f * (float) Math.sqrt(i) * (float) Math.sin(2.4 * i));
            ship.setExtraAlphaMult(1f);
            fleet.ships.add(ship);
        }
        fleet.view = (Views) UNSAFE.allocateInstance(Views.class);
        fleet.view.ships = fleet.ships;
        where.addEntity(fleet);
        return fleet;
    }

    static class Views extends CampaignFleetView {
        List<Ship> ships;

        Views() {
            super(null);
        }

        @Override
        @SuppressWarnings("unchecked")
        public Collection<CampaignFleetMemberView> getViews() {
            return (Collection<CampaignFleetMemberView>) (Collection<?>) ships;
        }
    }

    /** Shaking and disappearing are the game's own. */
    static class Ship extends CampaignFleetMemberView {
        Fleet fleet;
        Vector2f off;

        Ship() {
            super(null, null);
        }

        /** The part of advance() that lets the shaking fade. */
        void shake() throws Exception {
            Field field = CampaignFleetMemberView.class.getDeclaredField("jitterFader");
            field.setAccessible(true);
            if (field.get(this) instanceof Fader fader) {
                fader.advance(DT);
                if (fader.isFadedOut() || Float.isNaN(fader.getBrightness())) {
                    field.set(this, null);
                }
            }
        }

        @Override
        public Vector2f getAbsoluteLocation() {
            return new Vector2f(fleet.at.x + off.x, fleet.at.y + off.y);
        }

        @Override
        public Vector2f getAbsoluteVelocity() {
            return new Vector2f();
        }

        @Override
        public float getScaleMult() {
            return 0.1f;
        }

        @Override
        public FleetMember getMember() {
            return MEMBER;
        }

        @Override
        public void setJitter(float in, float out, Color colour, int copies, float range) {
            readOnly();
            super.setJitter(in, out, colour, copies, range);
        }

        @Override
        public void endJitter() {
            readOnly();
            super.endJitter();
        }

        @Override
        public void setExtraAlphaMult(float alpha) {
            readOnly();
            super.setExtraAlphaMult(alpha);
        }

        private static void readOnly() {
            check(!watching, "the watch changes a ship");
        }
    }

    static class Member extends FleetMember {
        Member() {
            super(0, "", null);
        }

        @Override
        public O00o getHullSpec() {
            return HULL;
        }

        @Override
        public boolean isFighterWing() {
            return false;
        }
    }

    static class Hull extends O00o {
        Hull() {
            super("");
        }

        @Override
        public com.fs.starfarer.loading.specs.B getHullStyle() {
            return STYLE;
        }

        @Override
        public Color getHyperspaceJitterColor() {
            return Color.ORANGE;
        }

        @Override
        public HullSize getHullSize() {
            return HullSize.CRUISER;
        }

        @Override
        public String getSpriteName() {
            return "ship";
        }
    }

    static class Stats extends MutableFleetStats {
        @Override
        public void addTemporaryModMult(float days, String id, String text, float mult, MutableStat stat) {
        }

        @Override
        public MutableStat getAccelerationMult() {
            return null;
        }
    }

    private static final FleetMember MEMBER = make(Member.class);
    private static final O00o HULL = make(Hull.class);
    private static final com.fs.starfarer.loading.specs.B STYLE = make(com.fs.starfarer.loading.specs.B.class);
    private static final Stats STATS = make(Stats.class);
    private static final com.fs.starfarer.campaign.util.A INDICATOR = make(com.fs.starfarer.campaign.util.A.class);

    static {
        try {
            for (Field field : com.fs.starfarer.campaign.util.A.class.getDeclaredFields()) {
                if (field.getType() == Fader.class) {
                    field.setAccessible(true);
                    field.set(INDICATOR, new Fader(0f, 1f, 1f));
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    // ---- Tools

    private static void check(boolean right, String wrong) {
        if (right) {
            good++;
        } else {
            bad++;
            System.out.println("> WRONG " + scene + ": " + wrong);
        }
    }

    private interface Answer {
        Object to(String method, Object[] arguments);
    }

    private static <T> T pretend(Class<? extends T> type, Answer answer) {
        return type.cast(Proxy.newProxyInstance(JumpTest.class.getClassLoader(), new Class<?>[] {type}, (proxy, method, arguments) -> switch (method.getName()) {
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == arguments[0];
            case "toString" -> type.getSimpleName();
            default -> answer.to(method.getName(), arguments);
        }));
    }

    private static Object missing(String method) {
        throw new IllegalStateException("The test doesn't know " + method);
    }

    private static <T> T make(Class<T> type) {
        try {
            return type.cast(UNSAFE.allocateInstance(type));
        } catch (InstantiationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void set(Class<?> type, Object object, String name, Object value) throws ReflectiveOperationException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    private static sun.misc.Unsafe unsafe() {
        try {
            Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            return (sun.misc.Unsafe) field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
