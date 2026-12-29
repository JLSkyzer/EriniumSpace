package fr.eriniumgroup.space.api.spaceevents;

import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.core.Id;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Les conditions courantes, et la façon dont le moteur les juge. */
public final class EventConditions {

    private EventConditions() {
    }

    /**
     * {@return toutes, dans l'ordre, jusqu'à la première fausse ; vraie pour aucune}
     *
     * @param conditions les conditions
     */
    public static EventCondition allOf(EventCondition... conditions) {
        List<EventCondition> all = List.of(conditions);
        return context -> all.stream().allMatch(condition -> condition.test(context));
    }

    /**
     * {@return au moins une, dans l'ordre, jusqu'à la première vraie ; fausse pour aucune}
     *
     * @param conditions les conditions
     */
    public static EventCondition anyOf(EventCondition... conditions) {
        List<EventCondition> any = List.of(conditions);
        return context -> any.stream().anyMatch(condition -> condition.test(context));
    }

    /**
     * {@return le contraire} Une condition qui lève reste fausse, même sous {@code not}.
     *
     * @param condition la condition
     */
    public static EventCondition not(EventCondition condition) {
        Objects.requireNonNull(condition, "condition");
        return context -> !condition.test(context);
    }

    /**
     * {@return au moins tant de joueurs connectés}
     *
     * @param atLeast le nombre
     */
    public static EventCondition playersOnline(int atLeast) {
        return context -> context.server().getPlayerList().getPlayerCount() >= atLeast;
    }

    /**
     * {@return l'astre est dans l'univers}
     *
     * @param body l'astre
     */
    public static EventCondition bodyExists(Id body) {
        Objects.requireNonNull(body, "body");
        return context -> context.universe().body(body).isPresent();
    }

    /**
     * {@return l'activité de cette étoile, orages ajoutés compris, est au moins celle-ci} Voir
     * {@link fr.eriniumgroup.space.api.weather.SpaceWeatherService#solarActivity}.
     *
     * @param star    l'étoile
     * @param atLeast l'activité, 1 étant le plus fort orage des lois du moteur
     */
    public static EventCondition solarActivityAtLeast(Id star, double atLeast) {
        Objects.requireNonNull(star, "star");
        return context -> SpaceApi.require(context.server()).weather().solarActivity(star) >= atLeast;
    }

    /**
     * {@return au moins un joueur est dans ce monde}
     *
     * @param dimension le monde
     */
    public static EventCondition inDimension(Id dimension) {
        Objects.requireNonNull(dimension, "dimension");
        String wanted = dimension.toString();
        return context -> context.server().getPlayerList().getPlayers().stream()
                .anyMatch(player -> player.level().dimension().location().toString().equals(wanted));
    }

    /**
     * {@return aucun événement de ce type n'est en cours}
     *
     * @param type le type
     */
    public static EventCondition notWhileActive(Id type) {
        Objects.requireNonNull(type, "type");
        return context -> SpaceApi.require(context.server()).events().active().stream()
                .noneMatch(event -> event.type().equals(type));
    }

    /**
     * {@return un événement de ce type s'est terminé, il y a au moins tant de secondes d'univers} Fausse tant qu'aucun
     * ne s'est terminé.
     *
     * @param type    le type
     * @param seconds les secondes d'univers depuis la dernière fin
     */
    public static EventCondition afterEvent(Id type, long seconds) {
        Objects.requireNonNull(type, "type");
        return context -> {
            OptionalDouble end = SpaceApi.require(context.server()).events().lastEnd(type);
            return end.isPresent() && context.time() - end.getAsDouble() >= seconds;
        };
    }

    /**
     * {@return l'environnement à la place de l'événement passe le test} Fausse pour un événement sans place, ou dont la
     * place n'existe plus.
     *
     * @param test le test
     */
    public static EventCondition environmentAt(Predicate<Environment> test) {
        Objects.requireNonNull(test, "test");
        return context -> context.anchor().flatMap(anchor -> {
            SpaceService space = SpaceApi.require(context.server());
            return space.poseOf(anchor, context.time()).map(pose -> test.test(space.environment().at(pose)));
        }).orElse(false);
    }

    /**
     * {@return {@code true} si toutes tiennent} Celle qui lève est fausse et donnée à {@code failed}. C'est ainsi que
     * le moteur juge les conditions d'un type, d'un enchaînement et d'une étape de scénario.
     *
     * @param conditions les conditions, toutes exigées
     * @param context    ce qu'elles reçoivent
     * @param failed     ce qu'on fait de l'exception d'une condition qui lève
     */
    public static boolean holds(Collection<? extends EventCondition> conditions, EventContext context,
            Consumer<RuntimeException> failed) {
        try {
            for (EventCondition condition : conditions) {
                if (!condition.test(context)) {
                    return false;
                }
            }
            return true;
        } catch (RuntimeException e) {
            failed.accept(e);
            return false;
        }
    }
}
