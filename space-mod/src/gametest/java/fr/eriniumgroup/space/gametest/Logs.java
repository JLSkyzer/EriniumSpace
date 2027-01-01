package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;

/**
 * Les erreurs et les avertissements que le moteur écrit dans le journal pendant un essai.
 *
 * <p>Écoute la configuration dont dépend déjà ce journal. {@code Logger.addAppender} lui en ferait une à lui, qui ne
 * remonte pas à celle de Forge et qui reste : plus rien du moteur ne s'écrirait jusqu'à la fin de la passe.
 */
public final class Logs extends AbstractAppender implements AutoCloseable {
    private static final String NAME = EriniumSpace.LOGGER.getName();
    private final LoggerConfig journal = ((Logger) LogManager.getLogger(NAME)).get();
    private final List<String> causes = new ArrayList<>();
    private final List<String> messages = new ArrayList<>();

    public Logs() {
        super("eriniumspace_test_" + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY);
        start();
        journal.addAppender(this, Level.WARN, null);
    }

    @Override
    public void append(LogEvent event) {
        if (!event.getLoggerName().equals(NAME)) {
            return;
        }
        synchronized (causes) {
            messages.add(event.getMessage().getFormattedMessage());
            if (event.getThrown() != null && event.getLevel().isMoreSpecificThan(Level.ERROR)) {
                causes.add(String.valueOf(event.getThrown().getMessage()));
            }
        }
    }

    /** Combien de messages, erreurs ou avertissements, contiennent ces mots. */
    public int said(String words) {
        synchronized (causes) {
            return (int) messages.stream().filter(message -> message.contains(words)).count();
        }
    }

    /** Combien d'erreurs ont été dites avec cette cause. */
    int count(String cause) {
        synchronized (causes) {
            return (int) causes.stream().filter(cause::equals).count();
        }
    }

    @Override
    public void close() {
        journal.removeAppender(getName());
        stop();
    }
}
