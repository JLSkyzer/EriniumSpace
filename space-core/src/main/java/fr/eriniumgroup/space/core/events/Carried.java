package fr.eriniumgroup.space.core.events;

import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.function.ToIntFunction;
import fr.eriniumgroup.space.core.Id;

/**
 * La place et les données qu'un événement reçoit d'un autre, ou de qui l'a demandé.
 *
 * @param anchor {@code null} : celle de son type
 * @param data   {@code null} : celles de son type
 */
public record Carried(Anchor anchor, Blob data) {
    public static final Carried NONE = new Carried(null, null);

    void write(DataOutputStream out, ToIntFunction<Id> lawVersion) throws IOException {
        out.writeBoolean(anchor != null);
        if (anchor != null) {
            Wire.anchor(out, anchor, lawVersion);
        }
        out.writeBoolean(data != null);
        if (data != null) {
            Wire.data(out, data);
        }
    }

    static Carried read(DataInputStream in) throws IOException {
        Anchor anchor = in.readBoolean() ? Wire.anchor(in) : null;
        return new Carried(anchor, in.readBoolean() ? Wire.data(in) : null);
    }
}
