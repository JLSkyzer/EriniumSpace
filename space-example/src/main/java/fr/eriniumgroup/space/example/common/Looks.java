package fr.eriniumgroup.space.example.common;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import fr.eriniumgroup.space.api.bodies.ComponentKey;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.example.EriniumSpaceExample;

/**
 * Ce que l'exemple ajoute aux astres sous forme de composants : leurs teintes, leur atmosphère, leur ceinture de
 * radiations. Le moteur les conserve et les donne aux clients sans les comprendre.
 */
public final class Looks {
    /** Une couleur écrite {@code "#rrggbb"}. */
    private static final Codec<Integer> COLOR = Codec.STRING.comapFlatMap(text -> {
        try {
            if (text.length() == 7 && text.charAt(0) == '#') {
                return DataResult.success(Integer.parseInt(text.substring(1), 16));
            }
        } catch (NumberFormatException e) {
            // Refusé ci-dessous.
        }
        return DataResult.error(() -> "not a #rrggbb color: " + text);
    }, value -> String.format("#%06x", value));

    public record Colors(int main, int secondary) {
    }

    public record Atmosphere(double height, int color) {
    }

    /** @param radius distance au centre de l'astre, en mètres, en deçà de laquelle on est prévenu */
    public record Radiation(double radius) {
    }

    public static final ComponentKey<Colors> COLORS = new ComponentKey<>(new Id(EriniumSpaceExample.ID, "colors"),
            RecordCodecBuilder.create(it -> it.group(
                    COLOR.fieldOf("color").forGetter(Colors::main),
                    COLOR.optionalFieldOf("secondary_color", 0x777777).forGetter(Colors::secondary)
            ).apply(it, Colors::new)));

    public static final ComponentKey<Atmosphere> ATMOSPHERE = new ComponentKey<>(new Id(EriniumSpaceExample.ID, "atmosphere"),
            RecordCodecBuilder.create(it -> it.group(
                    Codec.DOUBLE.fieldOf("height").forGetter(Atmosphere::height),
                    COLOR.fieldOf("color").forGetter(Atmosphere::color)
            ).apply(it, Atmosphere::new)));

    public static final ComponentKey<Radiation> RADIATION = new ComponentKey<>(new Id(EriniumSpaceExample.ID, "radiation"),
            RecordCodecBuilder.create(it -> it.group(
                    Codec.DOUBLE.fieldOf("radius").forGetter(Radiation::radius)
            ).apply(it, Radiation::new)));

    private static final Colors GREY = new Colors(0x9a9a9a, 0x6f6f75);

    private Looks() {
    }

    public static Colors colors(Body body) {
        return COLORS.read(body).orElse(GREY);
    }

    /** Vrai si cet astre a de l'air : le ciel s'y teinte et la rentrée s'y enflamme. */
    public static boolean hasAir(Body body) {
        return ATMOSPHERE.read(body).map(air -> air.height() > 0).orElse(false);
    }
}
