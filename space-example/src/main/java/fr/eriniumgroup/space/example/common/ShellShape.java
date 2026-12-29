package fr.eriniumgroup.space.example.common;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.api.zones.ZoneShape;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.example.EriniumSpaceExample;

/**
 * Une coquille : ce qui est entre deux sphères. C'est la forme d'une ceinture de radiation autour d'un astre, que les
 * formes du moteur (boîte, sphère, blocs) ne disent pas : l'intérieur, l'astre et son sol, en est exclu.
 *
 * @param inner le rayon intérieur, en mètres
 * @param outer le rayon extérieur
 */
public record ShellShape(double inner, double outer) implements ZoneShape {
    public static final Id TYPE = new Id(EriniumSpaceExample.ID, "shell");

    public ShellShape {
        if (!(inner >= 0) || !(outer > inner) || !Double.isFinite(outer)) {
            throw new IllegalArgumentException("a shell needs 0 <= inner < outer: " + inner + ", " + outer);
        }
    }

    @Override
    public Id type() {
        return TYPE;
    }

    @Override
    public String params() {
        JsonObject object = new JsonObject();
        object.addProperty("inner", inner);
        object.addProperty("outer", outer);
        return object.toString();
    }

    @Override
    public boolean contains(Vec3d offset) {
        double distance = offset.length();
        return distance >= inner && distance <= outer;
    }

    @Override
    public double boundingRadius() {
        return outer;
    }

    /** Lit la forme d'un data pack ou d'une sauvegarde : {@code {"inner": 9000, "outer": 30000}}. */
    public static ZoneShape.Factory factory() {
        return new ZoneShape.Factory() {
            @Override
            public Id type() {
                return TYPE;
            }

            @Override
            public ZoneShape read(String params) {
                try {
                    JsonElement element = JsonParser.parseString(params);
                    JsonObject object = element.getAsJsonObject();
                    return new ShellShape(object.get("inner").getAsDouble(), object.get("outer").getAsDouble());
                } catch (IllegalArgumentException e) {
                    throw e;
                } catch (RuntimeException e) {
                    throw new IllegalArgumentException("a shell needs the numbers inner and outer: " + params, e);
                }
            }
        };
    }
}
