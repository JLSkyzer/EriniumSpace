package fr.eriniumgroup.space.core.events;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.internal.Rows;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.storage.Records;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** La progression des scénarios en cours, un par scénario. Sauvegardée ; le scénario lui-même n'est que nommé. */
public final class ScenarioRuns {

    /**
     * Où en est un scénario.
     *
     * @param step    l'étape en cours ou attendue, à partir de zéro
     * @param readyAt l'heure d'univers à partir de laquelle elle peut partir
     * @param event   son événement, {@code null} tant qu'elle n'est pas partie
     */
    public record Run(Id scenario, int step, double readyAt, UUID event) {
    }

    private final Rows<Run> rows;

    public ScenarioRuns(Records store) {
        this.rows = new Rows<>(store, "event_scenarios", 1, new Rows.Codec<>() {
            @Override
            public void write(DataOutputStream out, Run run) throws IOException {
                out.writeInt(run.step());
                out.writeDouble(run.readyAt());
                out.writeBoolean(run.event() != null);
                if (run.event() != null) {
                    Wire.uuid(out, run.event());
                }
            }

            @Override
            public Run read(String key, DataInputStream in) throws IOException {
                int step = in.readInt();
                double readyAt = in.readDouble();
                return new Run(Id.parse(key), step, readyAt, in.readBoolean() ? Wire.uuid(in) : null);
            }
        });
    }

    public List<String> problems() {
        return rows.problems();
    }

    public Optional<Run> get(Id scenario) {
        return rows.get(scenario.toString());
    }

    public List<Run> all() {
        return rows.values();
    }

    /** {@return faux si la progression enregistrée pour ce scénario est illisible : elle n'est pas écrasée} */
    public boolean put(Run run) {
        return rows.put(run.scenario().toString(), run);
    }

    public boolean remove(Id scenario) {
        return rows.remove(scenario.toString());
    }
}
