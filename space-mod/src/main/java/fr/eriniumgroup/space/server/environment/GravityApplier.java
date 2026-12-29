package fr.eriniumgroup.space.server.environment;

import java.util.function.BiConsumer;
import java.util.function.ToDoubleFunction;
import fr.eriniumgroup.space.api.environment.EnvironmentTags;
import fr.eriniumgroup.space.config.SpaceConfig;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.entity.projectile.ThrownExperienceBottle;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;

/**
 * La pesanteur du lieu : un modificateur sur l'attribut de Forge des créatures, et une poussée donnée à chaque tick aux
 * choses qui tombent, dont Minecraft écrit la pesanteur en dur. Le modificateur n'est jamais sauvegardé.
 */
public final class GravityApplier {
    private static final UUID MODIFIER = UUID.fromString("7a0b1c54-2f0d-4c55-9c57-6f0d3b0f5e11");
    private static final String NAME = "eriniumspace:gravity";
    /** En dessous, la pesanteur est celle de Minecraft : rien n'est posé. */
    private static final double SAME = 1e-4;
    /** Les ticks d'une chose non balayée qu'un seul passage rattrape au plus. */
    private static final int CATCH_UP = 10;
    /** Les ticks entre deux positions envoyées aux clients, qui calculent la chute avec la pesanteur de la Terre. */
    private static final int SEND_EVERY = 5;

    /** Une chose qui tombe et le dernier de ses ticks qui a été corrigé. */
    private static final class Falling {
        private final Entity entity;
        private int seen = -1;
        /** Plantée à son dernier passage : elle ne pesait pas. */
        private boolean stuck;
        /** Le tick de sa vie où sa place a été redite aux clients. */
        private int told = -SEND_EVERY;
        /** Ce que Minecraft retire à sa vitesse verticale à chaque tick. */
        private final double pull;
        /** La part de la pesanteur terrestre dite aux clients, {@code NaN} quand rien ne s'applique. */
        private double sent = Double.NaN;

        private Falling(Entity entity, double pull) {
            this.entity = entity;
            this.pull = pull;
        }
    }

    private final Set<LivingEntity> weighed = Collections.newSetFromMap(new IdentityHashMap<>());
    /** Dans l'ordre du prochain balayage. */
    private final Map<Entity, Falling> falling = new LinkedHashMap<>();
    private final ToDoubleFunction<Entity> designated;
    private final BiConsumer<Entity, Double> ratioChanged;

    /** Les choses de Minecraft seulement, sans rien dire à personne. */
    public GravityApplier() {
        this(entity -> 0, (entity, ratio) -> {
        });
    }

    /**
     * @param designated   la traction des entités qu'un mod désigne, 0 pour les autres
     * @param ratioChanged reçoit la part de la pesanteur terrestre d'une chose quand elle change, {@code NaN} quand plus
     *                     rien ne s'applique
     */
    public GravityApplier(ToDoubleFunction<Entity> designated, BiConsumer<Entity, Double> ratioChanged) {
        this.designated = designated;
        this.ratioChanged = ratioChanged;
    }

    /**
     * Donne à cette créature la pesanteur du lieu.
     *
     * @param ratio la part de la pesanteur terrestre, vide si rien ne s'applique ici
     */
    public void weigh(LivingEntity entity, OptionalDouble ratio) {
        if (ratio.isEmpty() || Math.abs(ratio.getAsDouble() - 1) < SAME
                || entity.getType().is(EnvironmentTags.KEEPS_ITS_GRAVITY)) {
            lift(entity);
            return;
        }
        AttributeInstance gravity = entity.getAttribute(ForgeMod.ENTITY_GRAVITY.get());
        if (gravity == null) {
            return;
        }
        double amount = ratio.getAsDouble() - 1;
        AttributeModifier current = gravity.getModifier(MODIFIER);
        if (current == null || Math.abs(current.getAmount() - amount) > SAME) {
            gravity.removeModifier(MODIFIER);
            gravity.addTransientModifier(new AttributeModifier(MODIFIER, NAME, amount,
                    AttributeModifier.Operation.MULTIPLY_TOTAL));
        }
        weighed.add(entity);
    }

    /** Rend à cette créature sa pesanteur. */
    public void lift(LivingEntity entity) {
        weighed.remove(entity);
        AttributeInstance gravity = entity.getAttribute(ForgeMod.ENTITY_GRAVITY.get());
        if (gravity != null && gravity.getModifier(MODIFIER) != null) {
            gravity.removeModifier(MODIFIER);
        }
    }

    public void liftAll() {
        if (!weighed.isEmpty()) {
            List.copyOf(weighed).forEach(this::lift);
        }
    }

    /** {@return la part de la pesanteur terrestre posée sur cette créature, vide si aucune} */
    public OptionalDouble ratio(LivingEntity entity) {
        AttributeInstance gravity = entity.getAttribute(ForgeMod.ENTITY_GRAVITY.get());
        AttributeModifier current = gravity == null ? null : gravity.getModifier(MODIFIER);
        return current == null ? OptionalDouble.empty() : OptionalDouble.of(1 + current.getAmount());
    }

    /** {@return vrai si cette entité est suivie ou alourdie, pour les essais} */
    public boolean tracks(Entity entity) {
        return falling.containsKey(entity) || entity instanceof LivingEntity creature && weighed.contains(creature);
    }

    /** {@return combien d'entités de ce monde sont suivies ou alourdies, pour les essais} */
    public int tracked(Level level) {
        return (int) (falling.keySet().stream().filter(entity -> entity.level() == level).count()
                + weighed.stream().filter(entity -> entity.level() == level).count());
    }

    /** Une chose qui vient d'entrer dans un monde : suivie si sa pesanteur peut être corrigée. */
    public void track(Entity entity) {
        if (!falling.containsKey(entity)) {
            double pull = pullOf(entity);
            if (pull > 0) {
                falling.put(entity, new Falling(entity, pull));
            }
        }
    }

    /** {@return la part de la pesanteur terrestre dite pour cette chose, vide si aucune} */
    public OptionalDouble told(Entity entity) {
        Falling one = falling.get(entity);
        return one == null || Double.isNaN(one.sent) ? OptionalDouble.empty() : OptionalDouble.of(one.sent);
    }

    public void forget(Entity entity) {
        falling.remove(entity);
    }

    /** Un monde se ferme : rien de lui n'est gardé. */
    public void unload(Level level) {
        falling.keySet().removeIf(entity -> entity.level() == level);
        List.copyOf(weighed).stream().filter(entity -> entity.level() == level).forEach(this::lift);
    }

    /**
     * Corrige la chute des choses suivantes, chacune à son tour.
     *
     * @param budget combien en regarder au plus
     * @param ratio  la part de la pesanteur terrestre où est une chose, vide si rien ne s'applique
     * @return combien ont été regardées
     */
    public int sweep(int budget, Function<Entity, OptionalDouble> ratio) {
        return sweep(budget, ratio, entity -> SpaceConfig.GRAVITY_MAX_SPEED.get());
    }

    /**
     * La même, la vitesse bornée selon le lieu de chaque chose.
     *
     * @param budget   les choses regardées au plus
     * @param ratio    la part de la pesanteur terrestre où est une chose, vide si rien ne s'applique
     * @param maxSpeed la vitesse au-delà de laquelle la correction ne pousse plus, en blocs par tick
     * @return combien ont été regardées
     */
    public int sweep(int budget, Function<Entity, OptionalDouble> ratio, ToDoubleFunction<Entity> maxSpeed) {
        int visits = Math.min(budget, falling.size());
        Falling[] turn = new Falling[visits];
        Iterator<Falling> next = falling.values().iterator();
        for (int i = 0; i < visits; i++) {
            turn[i] = next.next();
            next.remove();
        }
        for (Falling one : turn) {
            if (!one.entity.isRemoved()) {
                falling.put(one.entity, one);
                correct(one, ratio, maxSpeed);
            }
        }
        return visits;
    }

    private void correct(Falling one, Function<Entity, OptionalDouble> ratios,
            ToDoubleFunction<Entity> maxSpeed) {
        Entity entity = one.entity;
        int now = entity.tickCount;
        // La première fois avant son premier tick ; ensuite seulement pour les ticks qu'elle a vécus : une chose d'un
        // chunk qui ne tourne pas accumulerait de la vitesse et s'envolerait à son réveil.
        // Une flèche et un projectile sont déplacés avant de peser : avant leur premier tick il n'y a rien à leur
        // rendre, et le rendre quand même les ferait monter d'abord.
        boolean weighsAfterMoving = entity instanceof AbstractArrow || entity instanceof ThrowableProjectile;
        int elapsed = one.seen >= 0 ? Math.min(now - one.seen, CATCH_UP)
                : weighsAfterMoving ? Math.min(now, CATCH_UP) : 1;
        one.seen = now;
        boolean stuck = entity instanceof AbstractArrow arrow && (arrow.inGround || arrow.isNoPhysics());
        // Le tick qui libère une flèche ne la fait pas peser : il n'y a rien à lui rendre.
        boolean freed = one.stuck && !stuck;
        one.stuck = stuck;
        // Les flèches, les projectiles, les blocs et la TNT tombent dans l'eau ; le reste y flotte.
        boolean floats = !(weighsAfterMoving || entity instanceof AbstractArrow || entity instanceof FallingBlockEntity
                || entity instanceof PrimedTnt);
        if (elapsed <= 0 || stuck || freed || entity.isNoGravity() || entity.isPassenger()
                || floats && (entity.isInWater() || entity.isInLava())
                || entity.getType().is(EnvironmentTags.KEEPS_ITS_GRAVITY)) {
            return;
        }
        OptionalDouble ratio = ratios.apply(entity);
        boolean applies = ratio.isPresent() && Math.abs(ratio.getAsDouble() - 1) >= SAME;
        tell(one, applies ? ratio.getAsDouble() : Double.NaN);
        // Posée, une chose ne pèse plus sur rien, sauf si la pesanteur est tournée vers le haut : elle décolle.
        if (!applies || entity.onGround() && ratio.getAsDouble() >= 0) {
            return;
        }
        // Ce qu'un joueur conduit est calculé par son client : le pousser d'ailleurs troublerait la conduite.
        if (entity.getControllingPassenger() instanceof Player driver && !driver.isLocalPlayer()) {
            return;
        }
        push(entity, one.pull * (1 - ratio.getAsDouble()) * elapsed, maxSpeed.applyAsDouble(entity));
        // Depuis le dernier envoi, et non un tick rond : passée toutes les quelques ticks, elle n'en verrait jamais.
        if (now - one.told >= SEND_EVERY) {
            one.told = now;
            entity.hasImpulse = true;
        }
    }

    /**
     * Ajoute à la vitesse verticale, sans la pousser au-delà de la borne : une pesanteur énorme lancerait sinon la chose
     * à des millions de blocs par tick, et le serveur passerait sa vie à en calculer les collisions. Une vitesse déjà
     * plus grande, qui vient d'ailleurs, est laissée.
     */
    private static void push(Entity entity, double push, double bound) {
        Vec3 motion = entity.getDeltaMovement();
        double speed = push < 0 ? Math.max(motion.y + push, Math.min(motion.y, -bound))
                : Math.min(motion.y + push, Math.max(motion.y, bound));
        entity.setDeltaMovement(motion.x, speed, motion.z);
    }

    private void tell(Falling one, double ratio) {
        if (Double.isNaN(ratio) ? !Double.isNaN(one.sent) : !(Math.abs(ratio - one.sent) <= SAME)) {
            one.sent = ratio;
            ratioChanged.accept(one.entity, ratio);
        }
    }

    /** Ce que Minecraft retire à sa vitesse à chaque tick : d'abord ce qu'un mod en dit ; 0, elle n'est pas suivie. */
    private double pullOf(Entity entity) {
        double said = designated.applyAsDouble(entity);
        if (said > 0) {
            return said;
        }
        if (falls(entity)) {
            return pull(entity);
        }
        return entity.getType().is(EnvironmentTags.FALLS) ? 0.04 : 0;
    }

    /** Celles dont la pesanteur est connue. Une chose d'un mod qui n'en est pas s'en charge elle-même. */
    private static boolean falls(Entity entity) {
        return entity instanceof ItemEntity || entity instanceof ExperienceOrb || entity instanceof FallingBlockEntity
                || entity instanceof PrimedTnt || entity instanceof AbstractArrow
                // Un projectile lancé d'un mod peut peser autrement : le pousser le ferait monter.
                || entity instanceof ThrowableProjectile
                        && BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getNamespace().equals("minecraft");
    }

    /** Ce que Minecraft retire à sa vitesse verticale à chaque tick. */
    private static double pull(Entity entity) {
        if (entity instanceof AbstractArrow || entity instanceof ThrownPotion) {
            return 0.05;
        }
        if (entity instanceof ThrownExperienceBottle) {
            return 0.07;
        }
        return entity instanceof ThrowableProjectile || entity instanceof ExperienceOrb ? 0.03 : 0.04;
    }
}
