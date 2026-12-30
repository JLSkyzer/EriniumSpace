package fr.eriniumgroup.space.example.server;

import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.meteors.Meteor;
import fr.eriniumgroup.space.api.meteors.MeteorEndEvent;
import fr.eriniumgroup.space.api.meteors.MeteorSpec;
import fr.eriniumgroup.space.api.spaceevents.EventCondition;
import fr.eriniumgroup.space.api.spaceevents.EventConditions;
import fr.eriniumgroup.space.api.spaceevents.EventContext;
import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import fr.eriniumgroup.space.api.spaceevents.SpaceEventType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.example.ExampleConfig;
import fr.eriniumgroup.space.example.common.Ids;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * La pluie de météorites : des pierres qui tombent autour d'un joueur, sur Luna ou Cinder, et creusent. Le moteur les
 * fait voler, frappe et creuse, en respectant les protections ; l'exemple dit où, combien et de quoi elles sont faites.
 */
final class Showers {
    /** Les mondes où il pleut des pierres : ceux sans rien pour les arrêter. */
    private static final List<String> EXPOSED = List.of("eriniumspace_example:moon", "eriniumspace_example:cinder");
    private static final String DIMENSION = "Dimension";
    private static final String X = "X";
    private static final String Z = "Z";
    private static final String DROPPED = "Dropped";

    static final EventCondition SOMEONE_EXPOSED = context -> exposed(context.server()).isPresent();

    private Showers() {
    }

    private static Optional<ServerPlayer> exposed(MinecraftServer server) {
        return server.getPlayerList().getPlayers().stream()
                .filter(player -> EXPOSED.contains(player.level().dimension().location().toString())).findFirst();
    }

    static SpaceEventType type() {
        return new SpaceEventType() {
            @Override
            public Id id() {
                return Ids.METEOR_SHOWER;
            }

            /** Jamais d'elle-même : une alerte la précède, ou on la demande. */
            @Override
            public double interval() {
                return 0;
            }

            @Override
            public double duration() {
                return 30;
            }

            @Override
            public List<EventCondition> conditions() {
                return List.of(EventConditions.playersOnline(1));
            }

            /** Autour du premier joueur exposé : on le dit à la naissance de la pluie, elle ne le suit pas. */
            @Override
            public CompoundTag data(EventContext context) {
                CompoundTag data = new CompoundTag();
                exposed(context.server()).ifPresent(player -> {
                    data.putString(DIMENSION, player.level().dimension().location().toString());
                    data.putInt(X, player.getBlockX());
                    data.putInt(Z, player.getBlockZ());
                });
                return data;
            }

            @Override
            public void onTick(EventContext context, SpaceEvent event) {
                drop(context, event);
            }
        };
    }

    /** Une météorite de plus, à une place libre de la zone visée ; un refus du moteur se retente au tour suivant. */
    private static void drop(EventContext context, SpaceEvent event) {
        CompoundTag data = event.data();
        int dropped = data.getInt(DROPPED);
        SpaceService space = Game.running().orElse(null);
        if (space == null || !data.contains(DIMENSION) || dropped >= ExampleConfig.SHOWER_METEORS.get()) {
            return;
        }
        ServerLevel level = context.server().getLevel(Ids.level(Id.parse(data.getString(DIMENSION))));
        if (level == null) {
            return;
        }
        Random random = context.random();
        int x = data.getInt(X) + away(random);
        int z = data.getInt(Z) + away(random);
        // Une météorite ne tombe que sur des chunks chargés : sinon on attend.
        if (!level.isLoaded(new BlockPos(x, level.getSeaLevel(), z))) {
            return;
        }
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        double height = Math.min(ground + 90, level.getMaxBuildHeight() - 4);
        Vec3d velocity = new Vec3d(random.nextDouble() * 16 - 8, -45, random.nextDouble() * 16 - 8);
        double falls = Math.max(0, height - ground) / -velocity.y();
        Vec3d entry = new Vec3d(x + 0.5 - velocity.x() * falls, height, z + 0.5 - velocity.z() * falls);
        try {
            space.meteors().spawn(level, MeteorSpec.builder(Ids.METEOR, entry, velocity, 400 + random.nextInt(600), 0.7)
                    .block("minecraft:magma_block").particle("minecraft:flame", 8)
                    .resource("minecraft:iron_ore", 3).seed(random.nextLong()).build());
            data.putInt(DROPPED, dropped + 1);
            space.events().setData(event.id(), data);
        } catch (SpaceRefusedException | IllegalArgumentException refused) {
            // Trop de météorites à la fois, ou place refusée : on retentera.
        }
    }

    /** Une météorite consumée en l'air laisse un éclat, visible même si elle n'a volé qu'un instant. */
    static void burnedOut(MeteorEndEvent event) {
        if (event.meteor().state() != Meteor.State.BURNED) {
            return;
        }
        Vec3d at = event.meteor().position();
        for (ServerPlayer player : event.level().players()) {
            event.level().sendParticles(player, ParticleTypes.FLASH, true, at.x(), at.y(), at.z(), 1, 0, 0, 0, 0);
            event.level().sendParticles(player, ParticleTypes.FIREWORK, true, at.x(), at.y(), at.z(), 40, 0.5, 0.5,
                    0.5, 0.25);
        }
    }

    /** De 10 à 24 blocs d'un côté ou de l'autre : jamais sur la tête de celui qu'on vise. */
    private static int away(Random random) {
        int distance = 10 + random.nextInt(15);
        return random.nextBoolean() ? distance : -distance;
    }
}
