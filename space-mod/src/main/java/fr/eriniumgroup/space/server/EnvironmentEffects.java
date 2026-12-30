package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.core.Notice;
import java.util.LinkedHashMap;
import java.util.function.Predicate;
import fr.eriniumgroup.space.api.client.LocalEnvironment;
import fr.eriniumgroup.space.api.environment.EnvironmentTags;
import fr.eriniumgroup.space.config.SettingPlace;
import fr.eriniumgroup.space.config.Setting;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.environment.BreathRule;
import fr.eriniumgroup.space.api.environment.Contribution;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.environment.EnvironmentExposureEvent;
import fr.eriniumgroup.space.api.environment.EnvironmentProtection;
import fr.eriniumgroup.space.api.environment.EnvironmentRule;
import fr.eriniumgroup.space.api.environment.Exposure;
import fr.eriniumgroup.space.api.environment.Hazard;
import fr.eriniumgroup.space.api.environment.Respiration;
import fr.eriniumgroup.space.api.environment.Subject;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.zones.SubjectKind;
import fr.eriniumgroup.space.config.ApplyMode;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.network.SpaceNetwork;
import fr.eriniumgroup.space.server.environment.BreathApplier;
import fr.eriniumgroup.space.server.environment.ExposureSampler;
import fr.eriniumgroup.space.server.environment.GravityApplier;
import fr.eriniumgroup.space.server.environment.Protections;
import fr.eriniumgroup.space.server.environment.RadiationApplier;
import fr.eriniumgroup.space.server.environment.Reading;
import fr.eriniumgroup.space.server.environment.ThermalApplier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingBreatheEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;

/**
 * Ce que l'environnement fait aux êtres et aux objets : pesanteur, souffle, expositions et doses. Rien n'est blessé ici
 * sauf par le souffle de Minecraft ; tout s'arrête dès que la grandeur n'est plus déclarée ou que son réglage est coupé.
 * Les joueurs factices des machines ne sont pas traités.
 */
final class EnvironmentEffects {
    private static final double EARTH_GRAVITY = 9.81;
    private static final int DECAY_TICKS = 200;

    private record Target(SubjectKind kind, UUID id) {
    }

    /** Les dernières conditions dites à un client qui les demande, {@code null} tant qu'aucune ne l'a été. */
    private static final class Watcher {
        private LocalEnvironment told;
    }

    /** La dernière pression dite à un client, {@code null} tant qu'aucune ne l'a été. */
    private static final class Listener {
        private Float told;
        private boolean vacuum;
    }

    private final SpaceServer space;
    private final GravityApplier gravity = new GravityApplier(entity -> EriniumSpace.registrations().pull(entity),
            (entity, ratio) -> SpaceNetwork.sendEntityGravity(entity, ratio.floatValue()));
    private final BreathApplier breath = new BreathApplier();
    private final RadiationApplier radiation;
    private final ExposureSampler<Target> subjects = new ExposureSampler<>();
    private final ExposureSampler<LivingEntity> creatures = new ExposureSampler<>();
    /** Les créatures qui ne sont pas des joueurs. */
    private final Set<LivingEntity> living = new LinkedHashSet<>();
    /** Les créatures que l'étiquette ou un mod expose, telles qu'au dernier tour des sujets. */
    private final Map<UUID, LivingEntity> exposed = new LinkedHashMap<>();
    /** Le tick du dernier relevé de chaque sujet : la durée que couvre le suivant. */
    private final Map<UUID, Long> sampled = new HashMap<>();
    private final Map<UUID, Listener> listeners = new HashMap<>();
    private final Map<UUID, Watcher> watchers = new HashMap<>();
    private final Map<Id, Integer> reports = new HashMap<>();
    private ApplyMode radiationBefore = ApplyMode.OFF;
    private int swept;

    EnvironmentEffects(SpaceServer space) {
        this.space = space;
        this.radiation = new RadiationApplier(space.simulation().store());
        radiation.problems().forEach(problem -> EriniumSpace.LOGGER.warn("Space data: {}", problem));
        // Ce qui était déjà là avant que le moteur n'écoute (chunks du point d'apparition, redémarrage simulé).
        for (ServerLevel level : space.server().getAllLevels()) {
            level.getAllEntities().forEach(this::joined);
        }
    }

    void tick() {
        MinecraftServer server = space.server();
        long now = server.getTickCount();
        // Un réglage coupé pour le serveur peut être mis pour un monde ou un astre : il faut alors regarder.
        boolean weight = applied(SpaceConfig.APPLY_GRAVITY);
        boolean air = applied(SpaceConfig.APPLY_BREATHING);
        boolean heat = applied(SpaceConfig.APPLY_TEMPERATURE);
        ApplyMode rays = SpaceConfig.APPLY_RADIATION.get();
        if (rays != radiationBefore) {
            // Le temps où rien n'était compté ne se compte pas après coup.
            sampled.clear();
            radiationBefore = rays;
        }
        if (!weight) {
            gravity.liftAll();
        }
        int interval = SpaceConfig.ENVIRONMENT_SAMPLE_TICKS.get();
        int budget = SpaceConfig.MAX_SUBJECTS_PER_TICK.get();
        int used = 0;
        if (weight || air || heat || applied(SpaceConfig.APPLY_RADIATION) || !listeners.isEmpty() || !watchers.isEmpty()
                || !EriniumSpace.registrations().hazards.all().isEmpty()) {
            used = subjects.run(now, interval, budget, this::everyone, this::sample);
        }
        swept = 0;
        if (weight) {
            // Au moins une par tick : un serveur plein de joueurs ne les oublie pas pour toujours.
            creatures.run(now, interval, Math.max(1, budget - used), () -> List.copyOf(living), this::weigh);
            swept = gravity.sweep(SpaceConfig.MAX_ENTITIES_PER_TICK.get(), this::ratio,
                    entity -> SpaceConfig.GRAVITY_MAX_SPEED.at(place(entity)));
        }
        double decay = SpaceConfig.DOSE_DECAY_PER_HOUR.get();
        if (decay > 0 && now % DECAY_TICKS == 0) {
            radiation.decay(decay, DECAY_TICKS / 20);
        }
    }

    private Collection<Target> everyone() {
        List<Target> everyone = new ArrayList<>();
        for (ServerPlayer player : space.server().getPlayerList().getPlayers()) {
            everyone.add(new Target(SubjectKind.PLAYER, player.getUUID()));
        }
        for (Vessel vessel : space.vessels().all()) {
            everyone.add(new Target(SubjectKind.VESSEL, vessel.id()));
        }
        exposed.clear();
        for (LivingEntity creature : living) {
            if (isExposed(creature)) {
                exposed.put(creature.getUUID(), creature);
                everyone.add(new Target(SubjectKind.ENTITY, creature.getUUID()));
            }
        }
        return everyone;
    }

    private void weigh(LivingEntity entity) {
        if (!entity.isRemoved()) {
            gravity.weigh(entity, ratio(entity));
        }
    }

    private void sample(Target target) {
        switch (target.kind()) {
            case PLAYER -> player(target.id());
            case VESSEL -> vessel(target.id());
            case ENTITY -> creature(target.id());
        }
    }

    /** Désignée par l'étiquette {@code eriniumspace:exposed} ou par un mod. */
    private boolean isExposed(LivingEntity creature) {
        if (creature.getType().is(EnvironmentTags.EXPOSED)) {
            return true;
        }
        for (Predicate<LivingEntity> designation : EriniumSpace.registrations().exposedEntities.all()) {
            try {
                if (designation.test(creature)) {
                    return true;
                }
            } catch (RuntimeException | LinkageError error) {
                report(Id.parse("eriniumspace:exposed_entities"), error);
            }
        }
        return false;
    }

    private void creature(UUID id) {
        LivingEntity creature = exposed.get(id);
        if (creature == null || creature.isRemoved() || !creature.isAlive()
                || !(creature.level() instanceof ServerLevel level)) {
            sampled.remove(id);
            return;
        }
        if (creature.isInvulnerable()) {
            sampled.put(id, (long) space.server().getTickCount());
            return;
        }
        expose(new Subject(SubjectKind.ENTITY, id, Optional.empty(), Optional.of(creature)),
                reading(level, creature.blockPosition()), place(creature), creature::isAlive);
    }

    private void player(UUID id) {
        ServerPlayer player = space.server().getPlayerList().getPlayer(id);
        if (player == null || !player.isAlive()) {
            sampled.remove(id);
            return;
        }
        Reading here = reading(player.serverLevel(), player.blockPosition());
        SettingPlace place = place(player);
        if (applied(SpaceConfig.APPLY_GRAVITY)) {
            gravity.weigh(player, ratio(here, SpaceConfig.APPLY_GRAVITY.at(place)));
        }
        tellPressure(player, here, place);
        tellSurroundings(player, here);
        if (player.getAbilities().invulnerable) {
            sampled.put(id, (long) space.server().getTickCount());
            return;
        }
        expose(new Subject(SubjectKind.PLAYER, id, Optional.of(player)), here, place, player::isAlive);
    }

    private void vessel(UUID id) {
        Vessel vessel = space.vessels().get(id).orElse(null);
        Reading here = vessel == null ? null : reading(vessel).orElse(null);
        if (here == null) {
            sampled.remove(id);
            return;
        }
        expose(new Subject(SubjectKind.VESSEL, id, Optional.empty()), here, place(vessel), () -> true);
    }

    private boolean applied(Setting<ApplyMode> setting) {
        return setting.anywhere(space.universe().universe(), mode -> mode != ApplyMode.OFF);
    }

    /** Le lieu d'une entité, pour les réglages. */
    private SettingPlace place(Entity entity) {
        return entity.level() instanceof ServerLevel level ? space.environment().place(level, entity.blockPosition())
                : SettingPlace.NOWHERE;
    }

    /** Le lieu d'un véhicule, pour les réglages : celui que lit {@link #reading(Vessel)}. */
    private SettingPlace place(Vessel vessel) {
        WorldPos at = vessel.state() instanceof VesselState.Landed landed ? landed.at()
                : vessel.state() instanceof VesselState.Flying flying ? flying.at() : null;
        if (at != null) {
            ServerLevel level = space.server().getLevel(Convert.levelKey(at.dimension()));
            return level == null ? SettingPlace.NOWHERE : space.environment().place(level,
                    BlockPos.containing(at.position().x(), at.position().y(), at.position().z()));
        }
        return space.places().context(space.simulation().clock().time()).poseOf(Ref.vessel(vessel.id()))
                .map(pose -> space.environment().place(pose)).orElse(SettingPlace.NOWHERE);
    }

    /** Dans le monde où il est posé ou en vol, sinon à sa place dans l'espace. */
    private Optional<Reading> reading(Vessel vessel) {
        WorldPos at = vessel.state() instanceof VesselState.Landed landed ? landed.at()
                : vessel.state() instanceof VesselState.Flying flying ? flying.at() : null;
        if (at != null) {
            ServerLevel level = space.server().getLevel(Convert.levelKey(at.dimension()));
            return level == null ? Optional.empty() : Optional.of(reading(level,
                    BlockPos.containing(at.position().x(), at.position().y(), at.position().z())));
        }
        return space.places().context(space.simulation().clock().time()).poseOf(Ref.vessel(vessel.id()))
                .map(pose -> space.environment().reading(pose));
    }

    private Reading reading(ServerLevel level, BlockPos pos) {
        return space.environment().reading(level, pos);
    }

    private OptionalDouble ratio(Entity entity) {
        return entity.level() instanceof ServerLevel level ? ratio(reading(level, entity.blockPosition()),
                SpaceConfig.APPLY_GRAVITY.at(place(entity))) : OptionalDouble.empty();
    }

    private static OptionalDouble ratio(Reading here, ApplyMode mode) {
        return here.applies(mode, Contribution.GRAVITY)
                ? OptionalDouble.of(here.environment().gravity() / EARTH_GRAVITY) : OptionalDouble.empty();
    }

    private void expose(Subject subject, Reading here, SettingPlace place, BooleanSupplier alive) {
        long now = space.server().getTickCount();
        Long before = sampled.put(subject.id(), now);
        double seconds = before == null ? 0 : (now - before) / 20.0;
        Environment environment = here.environment();
        double most = SpaceConfig.MAX_DOSE.at(place);
        if (here.applies(SpaceConfig.APPLY_RADIATION.at(place), Contribution.RADIATION)) {
            expose(subject, environment, Hazard.RADIATION, environment.radiation(), seconds, most, alive);
        }
        ThermalApplier.expose(here, SpaceConfig.APPLY_TEMPERATURE.at(place), SpaceConfig.COLD_BELOW_KELVIN.at(place),
                SpaceConfig.HEAT_ABOVE_KELVIN.at(place),
                (hazard, raw) -> expose(subject, environment, hazard, raw, seconds, most, alive));
        if (here.applies(SpaceConfig.APPLY_BREATHING.at(place), Contribution.PRESSURE)) {
            expose(subject, environment, Hazard.VACUUM,
                    SpaceConfig.VACUUM_BELOW_KPA.at(place) - environment.pressure(), seconds, most, alive);
        }
        // Ceux des mods : à eux de dire où et quand.
        for (Registrations.DeclaredHazard declared : EriniumSpace.registrations().hazards.all()) {
            try {
                expose(subject, environment, declared.hazard(), declared.source().intensity(subject, environment),
                        seconds, most, alive);
            } catch (RuntimeException | LinkageError error) {
                report(declared.hazard().id(), error);
            }
        }
    }

    private void expose(Subject subject, Environment environment, Hazard hazard, double raw, double seconds,
            double maxDose, BooleanSupplier alive) {
        if (!(raw > 0) || !alive.getAsBoolean()) {
            return;
        }
        List<EnvironmentProtection> protections = EriniumSpace.registrations().environmentProtections.all();
        double value = raw * Protections.factor(protections, subject, hazard, this::report);
        if (!(value > 0)) {
            return;
        }
        double added = 0;
        double dose = 0;
        if (hazard == Hazard.RADIATION) {
            added = radiation.increment(subject.id(), value, seconds, maxDose);
            dose = radiation.dose(subject.id()) + added;
        }
        Exposure exposure = new Exposure(hazard, value, dose, seconds);
        if (!accepted(new EnvironmentExposureEvent(subject, environment, exposure))) {
            return;
        }
        if (added > 0) {
            radiation.add(subject.id(), added);
        }
        for (EnvironmentRule rule : EriniumSpace.registrations().environmentRules.all()) {
            try {
                rule.apply(subject, environment, exposure);
            } catch (RuntimeException | LinkageError error) {
                report(rule.id(), error);
            }
        }
    }

    /** Un auditeur qui lève n'annule pas : une exposition n'est pas une permission à refuser. */
    private boolean accepted(EnvironmentExposureEvent event) {
        try {
            MinecraftForge.EVENT_BUS.post(event);
        } catch (RuntimeException | LinkageError error) {
            report(Id.parse("eriniumspace:exposure_listener"), error);
        }
        return !event.isCanceled();
    }

    private void report(Id who, Throwable error) {
        if (reports.putIfAbsent(who, 1) == null) {
            EriniumSpace.LOGGER.error("The environment ignores what {} failed to do; said once", who, error);
        }
    }

    // Le souffle

    void breathe(LivingBreatheEvent event) {
        if (applied(SpaceConfig.APPLY_BREATHING)) {
            // Avec une règle de mod, n'importe qui peut avoir besoin d'air.
            boolean ruled = !EriniumSpace.registrations().breathRules.all().isEmpty();
            breath.apply(event, space.server().getTickCount(), SpaceConfig.ENVIRONMENT_SAMPLE_TICKS.get(),
                    SpaceConfig.MAX_SUBJECTS_PER_TICK.get(), entity -> ruled || BreathApplier.needsAir(entity),
                    this::suffocates);
        }
    }

    /**
     * Vrai seulement quand c'est certain : la pression est dite, et le gaz respirable n'y atteint pas le minimum. Sans
     * gaz connu ou sans composition dite, la pression totale est le plus qu'il puisse y en avoir.
     */
    private boolean suffocates(LivingEntity entity) {
        if (!(entity.level() instanceof ServerLevel level)) {
            return false;
        }
        BlockPos eyes = BlockPos.containing(entity.getEyePosition());
        SettingPlace place = space.environment().place(level, eyes);
        ApplyMode mode = SpaceConfig.APPLY_BREATHING.at(place);
        if (mode == ApplyMode.OFF) {
            return false;
        }
        Reading here = reading(level, eyes);
        if (!here.applies(mode, Contribution.PRESSURE)) {
            return false;
        }
        Respiration needs = respiration(entity, here.environment(), place);
        if (!needs.needsAir()) {
            return false;
        }
        double available = here.environment().pressure();
        Set<Id> gases = needs.gases();
        if (!gases.isEmpty() && here.applies(mode, Contribution.COMPOSITION)) {
            double share = 0;
            for (Map.Entry<Id, Double> gas : here.environment().composition().entrySet()) {
                if (gases.contains(gas.getKey())) {
                    share += gas.getValue();
                }
            }
            available *= share;
        }
        return available < needs.minimumKpa();
    }

    /** Ce qu'il faut à cette créature : le défaut du lieu, puis les règles des mods dans leur ordre. */
    private Respiration respiration(LivingEntity entity, Environment environment, SettingPlace place) {
        Respiration needs = new Respiration(BreathApplier.needsAir(entity), breathable(place),
                SpaceConfig.MIN_OXYGEN_KPA.at(place));
        for (BreathRule rule : EriniumSpace.registrations().breathRules.all()) {
            try {
                needs = Objects.requireNonNull(rule.breath(entity, environment, needs), "no respiration");
            } catch (RuntimeException | LinkageError error) {
                report(rule.id(), error);
            }
        }
        return needs;
    }

    private static Set<Id> breathable(SettingPlace place) {
        Set<Id> gases = new HashSet<>(EriniumSpace.registrations().breathableGases.all());
        for (String named : SpaceConfig.BREATH_GASES.at(place)) {
            int colon = named.indexOf(':');
            if (colon > 0) {
                try {
                    gases.add(Id.parse(named));
                } catch (IllegalArgumentException e) {
                    // Un réglage mal écrit ne nomme aucun gaz.
                }
            }
        }
        return gases;
    }

    // La chute

    void fall(LivingFallEvent event) {
        if (SpaceConfig.GRAVITY_FALL_DAMAGE.at(place(event.getEntity()))) {
            gravity.ratio(event.getEntity())
                    .ifPresent(ratio -> event.setDistance((float) (event.getDistance() * Math.max(0, ratio))));
        }
    }

    // La vie des entités

    void joined(Entity entity) {
        // Un identifiant déjà pris : le monde refusera cette entité, et il ne dira jamais qu'elle en sort.
        if (entity.level() instanceof ServerLevel level) {
            Entity known = level.getEntity(entity.getUUID());
            if (known != null && known != entity && !known.isRemoved()) {
                return;
            }
        }
        if (entity instanceof LivingEntity creature) {
            if (!(creature instanceof Player)) {
                living.add(creature);
            }
        } else {
            gravity.track(entity);
        }
    }

    /** Elle quitte son monde : déchargée, détruite, déconnectée ou partie dans un autre. */
    void left(Entity entity) {
        if (entity instanceof LivingEntity creature) {
            release(creature);
            living.remove(creature);
            // Morte ou détruite, sa dose part avec elle ; déchargée ou partie ailleurs, elle la garde.
            Entity.RemovalReason reason = creature.getRemovalReason();
            if (!(creature instanceof Player) && reason != null && reason.shouldDestroy()
                    && exposed.remove(creature.getUUID()) != null && radiation.dose(creature.getUUID()) > 0) {
                setDose(creature.getUUID(), 0);
            }
        } else {
            gravity.forget(entity);
        }
    }

    /**
     * Un monde se ferme. Minecraft ne dit pas que ses entités en sortent : sans cela elles le gardaient en mémoire et
     * prenaient leur part du budget.
     */
    void unloaded(ServerLevel level) {
        List.copyOf(living).stream().filter(creature -> creature.level() == level).forEach(this::left);
        creatures.removeIf(creature -> creature.level() == level);
        gravity.unload(level);
    }

    /** Il revient de la mort : sa dose repart de zéro si le réglage le veut. */
    void returned(ServerPlayer player) {
        if (SpaceConfig.RADIATION_RESET_ON_RESPAWN.at(place(player))) {
            setDose(player.getUUID(), 0);
        }
    }

    /** Ce qui lui a été posé est retiré ; le prochain relevé le repose s'il le faut. */
    void release(LivingEntity entity) {
        gravity.lift(entity);
        breath.forget(entity);
    }

    /** Un joueur se met à voir une entité : ce qu'il faut pour qu'elle tombe comme ici. */
    void seen(ServerPlayer player, Entity entity) {
        gravity.told(entity).ifPresent(ratio -> SpaceNetwork.sendEntityGravity(player, entity, (float) ratio));
    }

    void changedWorld(ServerPlayer player) {
        release(player);
        Listener listener = listeners.get(player.getUUID());
        if (listener != null) {
            listener.told = null;
        }
        Watcher watcher = watchers.get(player.getUUID());
        if (watcher != null) {
            watcher.told = null;
        }
    }

    void forget(ServerPlayer player) {
        release(player);
        listeners.remove(player.getUUID());
        watchers.remove(player.getUUID());
        sampled.remove(player.getUUID());
    }

    void stop() {
        gravity.liftAll();
        listeners.clear();
        watchers.clear();
    }

    // Le son du vide

    void listen(ServerPlayer player, boolean pressure) {
        if (pressure) {
            listeners.put(player.getUUID(), new Listener());
        } else {
            listeners.remove(player.getUUID());
        }
    }

    void listenToEnvironment(ServerPlayer player, boolean environment) {
        if (environment) {
            watchers.putIfAbsent(player.getUUID(), new Watcher());
        } else {
            watchers.remove(player.getUUID());
        }
    }

    /** Ce qui est là, appliqué ou non aux êtres ; ce que personne ne dit vaut {@code NaN}. */
    private void tellSurroundings(ServerPlayer player, Reading reading) {
        Watcher watcher = watchers.get(player.getUUID());
        if (watcher == null) {
            return;
        }
        Environment here = reading.environment();
        Map<Id, Double> values = new LinkedHashMap<>();
        here.valueKeys().forEach(key -> here.value(key).ifPresent(value -> values.put(key, value)));
        LocalEnvironment now = new LocalEnvironment(said(here, Contribution.GRAVITY, here.gravity()),
                said(here, Contribution.PRESSURE, here.pressure()),
                said(here, Contribution.TEMPERATURE, here.temperature()),
                said(here, Contribution.RADIATION, here.radiation()), radiation.dose(player.getUUID()),
                here.says(Contribution.COMPOSITION) ? here.composition() : Map.of(), values);
        if (!now.equals(watcher.told)) {
            watcher.told = now;
            SpaceNetwork.sendSurroundings(player, now);
        }
    }

    private static double said(Environment here, Id quantity, double value) {
        return here.says(quantity) ? value : Double.NaN;
    }

    private void tellPressure(ServerPlayer player, Reading here, SettingPlace place) {
        Listener listener = listeners.get(player.getUUID());
        if (listener == null) {
            return;
        }
        boolean said = here.applies(ApplyMode.AUTO, Contribution.PRESSURE);
        float kpa = said ? Math.round(here.environment().pressure() * 10) / 10f : Float.NaN;
        boolean vacuum = said && here.environment().pressure() < SpaceConfig.VACUUM_BELOW_KPA.at(place);
        if (listener.told == null || Float.compare(listener.told, kpa) != 0 || listener.vacuum != vacuum) {
            listener.told = kpa;
            listener.vacuum = vacuum;
            SpaceNetwork.sendPressure(player, kpa, vacuum);
        }
    }

    // Les doses

    double dose(UUID subject) {
        return radiation.dose(subject);
    }

    boolean setDose(UUID subject, double sieverts) {
        return radiation.set(subject, sieverts, SpaceConfig.MAX_DOSE.get());
    }

    List<Notice> problems() {
        return radiation.problems();
    }

    int sweepVisits() {
        return swept;
    }

    int reports(Id who) {
        return reports.getOrDefault(who, 0);
    }

    boolean tracks(Entity entity) {
        return living.contains(entity) || gravity.tracks(entity);
    }

    int tracked(ServerLevel level) {
        return (int) (living.stream().filter(creature -> creature.level() == level).count()
                + creatures.count(creature -> creature.level() == level)) + gravity.tracked(level);
    }
}
