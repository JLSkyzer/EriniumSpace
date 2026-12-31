package fr.eriniumgroup.space.core.events;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.internal.Rows;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.storage.Records;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.ToIntFunction;

/**
 * La progression des déroulements de scénarios en cours, un par scénario et par nom. Sauvegardée ; le scénario lui-même
 * n'est que nommé.
 */
public final class ScenarioRuns {
    /** Entre le scénario et le nom dans une clé : un identifiant n'en contient pas. */
    private static final char NAMED = '#';

    /**
     * Où en est un déroulement.
     *
     * @param instance son nom, vide pour l'habituel
     * @param step     l'étape en cours ou attendue, à partir de zéro
     * @param readyAt  l'heure d'univers à partir de laquelle elle peut partir
     * @param event    son événement, {@code null} tant qu'elle n'est pas partie
     * @param given    la place et les données données au démarrage, pour toutes les étapes
     * @param last     celles de l'événement de la dernière étape partie
     */
    public record Run(Id scenario, String instance, int step, double readyAt, UUID event, Carried given,
            Carried last) {
        public Run(Id scenario, int step, double readyAt, UUID event) {
            this(scenario, "", step, readyAt, event, Carried.NONE, Carried.NONE);
        }

        /** {@return la clé sous laquelle il est gardé} */
        public String key() {
            return ScenarioRuns.key(scenario, instance);
        }

        public Run at(int otherStep, double at, Carried carried) {
            return new Run(scenario, instance, otherStep, at, null, given, carried);
        }

        public Run started(UUID id, Carried carried) {
            return new Run(scenario, instance, step, readyAt, id, given, carried);
        }
    }

    private final Rows<Run> rows;

    public ScenarioRuns(Records store) {
        this(store, law -> -1);
    }

    /** @param lawVersion la version actuelle d'une loi de mouvement, négative si elle est inconnue */
    public ScenarioRuns(Records store, ToIntFunction<Id> lawVersion) {
        this.rows = new Rows<>(store, "event_scenarios", 2, 1, new Rows.Codec<>() {
            @Override
            public void write(DataOutputStream out, Run run) throws IOException {
                out.writeInt(run.step());
                out.writeDouble(run.readyAt());
                out.writeBoolean(run.event() != null);
                if (run.event() != null) {
                    Wire.uuid(out, run.event());
                }
                run.given().write(out, lawVersion);
                run.last().write(out, lawVersion);
            }

            @Override
            public Run read(String key, DataInputStream in) throws IOException {
                return read(key, in, 2);
            }

            @Override
            public Run read(String key, DataInputStream in, int found) throws IOException {
                int step = in.readInt();
                double readyAt = in.readDouble();
                UUID event = in.readBoolean() ? Wire.uuid(in) : null;
                int cut = key.indexOf(NAMED);
                return new Run(Id.parse(cut < 0 ? key : key.substring(0, cut)), cut < 0 ? "" : key.substring(cut + 1),
                        step, readyAt, event, found < 2 ? Carried.NONE : Carried.read(in),
                        found < 2 ? Carried.NONE : Carried.read(in));
            }
        });
    }

    /** {@return la clé d'un déroulement} */
    public static String key(Id scenario, String instance) {
        return instance.isEmpty() ? scenario.toString() : scenario.toString() + NAMED + instance;
    }

    /** {@return combien d'enregistrements restent sur le disque sans qu'on sache les lire : ce qu'ils disent manque ici} */
    public int unreadable() {
        return rows.unreadable();
    }

    public List<Notice> problems() {
        return rows.problems();
    }

    public Optional<Run> get(Id scenario) {
        return get(key(scenario, ""));
    }

    public Optional<Run> get(String key) {
        return rows.get(key);
    }

    public List<Run> all() {
        return rows.values();
    }

    /** {@return faux si la progression enregistrée sous cette clé est illisible : elle n'est pas écrasée} */
    public boolean put(Run run) {
        return rows.put(run.key(), run);
    }

    public boolean remove(Id scenario) {
        return remove(key(scenario, ""));
    }

    public boolean remove(String key) {
        return rows.remove(key);
    }
}
