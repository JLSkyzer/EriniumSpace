package fr.eriniumgroup.space.core.environment;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.LawRef;
import java.util.Optional;

/** The altitude laws the engine provides: mechanisms, a body chooses one and gives its numbers. */
public final class BuiltinAltitudeLaws {
    /**
     * {@code {near, far, scale}}: one metre per block up to {@code near} blocks, then each block is worth more,
     * exponentially, until it is worth {@code scale} metres at {@code far} blocks and beyond. {@code scale} is at least
     * 1.
     */
    public static final Id EXPONENTIAL_FADE = new Id("eriniumspace", "exponential_fade");

    private static final AltitudeLaw IDENTITY = new AltitudeLaw() {
        @Override
        public double altitude(double height) {
            return height;
        }

        @Override
        public double height(double altitude) {
            return altitude;
        }

        @Override
        public double metresPerBlock(double height) {
            return 1;
        }
    };

    private BuiltinAltitudeLaws() {
    }

    /** {@return the law of a body that declares none: the altitude is the height} */
    public static AltitudeLaw identity() {
        return IDENTITY;
    }

    /**
     * {@return the law {@link #EXPONENTIAL_FADE}, or the identity when the numbers cannot make one: {@code far} not
     * above {@code near}, {@code scale} below 1, a value that is not finite or too large to compute with}
     *
     * @param near  the height in blocks up to which a block is a metre
     * @param far   the height from which a block is worth {@code scale} metres
     * @param scale the metres per block far from the ground, at least 1
     */
    public static AltitudeLaw exponentialFade(double near, double far, double scale) {
        double span = far - near;
        if (!Double.isFinite(near) || !(span > 0) || !Double.isFinite(span) || !(scale > 1)
                || !Double.isFinite(scale)) {
            // A scale of exactly one is the identity too.
            return IDENTITY;
        }
        double log = Math.log(scale);
        double altitudeAtFar = near + span * (scale - 1) / log;
        if (!Double.isFinite(altitudeAtFar)) {
            return IDENTITY;
        }
        return new ExponentialFade(near, far, scale, log, altitudeAtFar);
    }

    /**
     * {@return the built-in law this reference names, with its parameters, the identity when they are missing or bad;
     * empty for a law the engine does not provide}
     *
     * @param law the reference a body carries
     */
    public static Optional<AltitudeLaw> of(LawRef law) {
        if (!law.id().equals(EXPONENTIAL_FADE)) {
            return Optional.empty();
        }
        JsonObject params;
        try {
            params = JsonParser.parseString(law.paramsJson()).getAsJsonObject();
        } catch (JsonParseException | IllegalStateException e) {
            return Optional.of(IDENTITY);
        }
        return Optional.of(exponentialFade(number(params, "near"), number(params, "far"), number(params, "scale")));
    }

    private static double number(JsonObject params, String name) {
        JsonElement value = params.get(name);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                ? value.getAsDouble() : Double.NaN;
    }

    private record ExponentialFade(double near, double far, double scale, double log, double altitudeAtFar)
            implements AltitudeLaw {
        @Override
        public double altitude(double height) {
            if (height <= near) {
                return height;
            }
            if (height >= far) {
                return altitudeAtFar + scale * (height - far);
            }
            double t = (height - near) / (far - near);
            // expm1 keeps the precision when the scale is barely above one.
            return near + (far - near) * Math.expm1(t * log) / log;
        }

        @Override
        public double height(double altitude) {
            if (altitude <= near) {
                return altitude;
            }
            if (altitude >= altitudeAtFar) {
                return far + (altitude - altitudeAtFar) / scale;
            }
            return near + (far - near) * Math.log1p((altitude - near) * log / (far - near)) / log;
        }

        @Override
        public double metresPerBlock(double height) {
            if (height >= far) {
                return scale;
            }
            // Below near, and for an unknown height, nothing is stretched.
            return height > near ? Math.exp((height - near) / (far - near) * log) : 1;
        }
    }
}
