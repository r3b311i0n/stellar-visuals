package stellarvisuals;

import java.awt.Color;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import org.lwjgl.util.vector.Vector2f;

/**
 * Keeps something going where a beam burns a ship. The game deals the damage of beams in ten steps per second. HitListener
 * passes them on, which says what a beam touches. In between, the effect continues at the end of the beam.
 */
final class BeamHits {

    /** Seconds after the last damage. */
    private static final float HOLD = 0.2f;

    private final WeaponFx fx;
    private final Map<BeamAPI, Contact> contacts = new IdentityHashMap<>();
    private int count = 0;

    private static final class Contact {
        ShipAPI ship;
        boolean shield, hull;
        /** Per second. */
        float damage;
        float hold = HOLD;
        /** Where the beam ended when it was last drawn, null before that. */
        WeaponFx.Spot spot;
    }

    BeamHits(WeaponFx fx) {
        this.fx = fx;
    }

    void touch(BeamAPI beam, ShipAPI ship, boolean shield, boolean hull, float damagePerSecond) {
        Contact contact = contacts.get(beam);
        if (contact == null) {
            contact = new Contact();
            contacts.put(beam, contact);
            count++;
        }
        contact.ship = ship;
        contact.shield = shield;
        contact.hull = hull;
        contact.damage = damagePerSecond;
        contact.hold = HOLD;
    }

    /** Call it while drawing. Only then all beams have been cut off at what they hit in this frame. */
    void look() {
        for (Iterator<Map.Entry<BeamAPI, Contact>> i = contacts.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<BeamAPI, Contact> entry = i.next();
            BeamAPI beam = entry.getKey();
            Contact contact = entry.getValue();
            if (beam.getDamageTarget() != contact.ship) {
                i.remove(); // it moved on to something else
            } else {
                Vector2f end = beam.getTo();
                contact.spot = HitListener.spot(contact.ship, end.x, end.y, Vector2f.sub(end, beam.getFrom(), null));
            }
        }
    }

    void advance(float amount) {
        for (Iterator<Map.Entry<BeamAPI, Contact>> i = contacts.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<BeamAPI, Contact> entry = i.next();
            Contact contact = entry.getValue();
            contact.hold -= amount;
            if (contact.hold <= 0f) {
                i.remove();
            } else if (contact.spot != null) {
                burn(entry.getKey(), contact, amount);
            }
        }
    }

    private void burn(BeamAPI beam, Contact contact, float amount) {
        float brightness = Math.min(1f, beam.getBrightness());
        if (contact.shield) {
            HitListener.glow(fx, contact.ship, beam, contact.spot.x(), contact.spot.y(), 0.2f * contact.damage, brightness);
            return;
        }
        Color colour = beam.getFringeColor();
        fx.beam(contact.spot, contact.hull, contact.damage, beam.getWidth(), brightness, amount,
                colour.getRed() / 255f, colour.getGreen() / 255f, colour.getBlue() / 255f);
    }

    void clear() {
        contacts.clear();
    }

    /** For the log. */
    @Override
    public String toString() {
        return count + " by beams";
    }
}
