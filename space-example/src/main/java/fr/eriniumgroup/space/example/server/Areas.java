package fr.eriniumgroup.space.example.server;

import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.event.RegionProtectionEvent;
import fr.eriniumgroup.space.api.ownership.Actions;
import fr.eriniumgroup.space.api.regions.Access;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.example.ExampleConfig;
import fr.eriniumgroup.space.example.common.Air;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.content.AirlockBlock;
import fr.eriniumgroup.space.example.content.ExampleContent;
import fr.eriniumgroup.space.example.content.LaunchPadBlock;
import fr.eriniumgroup.space.example.content.NavConsoleBlock;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Les types de région de l'exemple. Tout ce qu'il bâtit en est une : c'est la région qui dit qui peut y toucher, et
 * le moteur qui le fait respecter.
 */
public final class Areas {
    static final String MEMBERS = "Members";
    static final String OPEN = "Open";
    /** Le demi-côté d'un quai, qu'on ne modifie pas, et sa hauteur au-dessus du plancher. */
    static final int DOCK_RADIUS = 3;
    private static final int DOCK_HEIGHT = 2;

    private Areas() {
    }

    /** Déplace un joueur exprès, juste avant de le faire : la région qu'il quitte ne le retient pas. */
    static void sent(ServerPlayer player) {
        SpaceApi.require(player.server).regions().release(player);
    }

    /** Retient qui sort de la parcelle sans qu'on l'y ait envoyé ; quitter la dimension reste permis. */
    private static boolean holds(ServerPlayer player, Region region) {
        return player.level().dimension().location().equals(Ids.location(region.dimension()));
    }

    public static List<RegionType> types() {
        return List.of(station(), site(), cabin(), deck(), landing());
    }

    private static boolean allows(ServerPlayer player, Region region, Id action) {
        return SpaceApi.require(player.server).ownership().allows(player, region.owner(), action);
    }

    static ListTag members(CompoundTag data) {
        return data.getList(MEMBERS, Tag.TAG_INT_ARRAY);
    }

    static boolean invited(Region region, UUID player) {
        return members(region.data()).stream().anyMatch(tag -> NbtUtils.loadUUID(tag).equals(player));
    }

    /** Le plancher du quai et les deux blocs d'air au-dessus : on n'y casse et n'y pose rien. */
    static boolean onDock(Region region, BlockPos pos) {
        BlockPos dock = Game.dock(region);
        return Math.abs(pos.getX() - dock.getX()) <= DOCK_RADIUS && Math.abs(pos.getZ() - dock.getZ()) <= DOCK_RADIUS
                && pos.getY() >= dock.getY() && pos.getY() <= dock.getY() + DOCK_HEIGHT;
    }

    /** Ce qu'un visiteur actionne : de quoi entrer, sortir et repartir. */
    private static boolean passage(Access access) {
        if (access.target().isPresent()) {
            return false;
        }
        Block block = access.state().map(state -> state.getBlock()).orElse(null);
        return block instanceof LaunchPadBlock || block instanceof NavConsoleBlock || block instanceof AirlockBlock
                || block instanceof DoorBlock || block instanceof TrapDoorBlock || block instanceof FenceGateBlock;
    }

    /** Ce qu'un mécanisme de la région même, ou une explosion, peut faire hors du quai. */
    private static boolean mechanism(Region region, Access access) {
        return access.action().equals(RegionType.EXPLOSION) || access.origin().filter(region::contains).isPresent();
    }

    /** On n'y construit que si on l'a fondée ou qu'on y est invité, jamais sur le quai. */
    private static RegionType station() {
        return new Housing(Ids.STATION) {
            @Override
            public boolean mayModify(ServerPlayer player, Region region, Access access) {
                return !onDock(region, access.pos())
                        && (allows(player, region, Actions.BUILD) || invited(region, player.getUUID()));
            }

            @Override
            public boolean mayInteract(ServerPlayer player, Region region, Access access) {
                return passage(access) || allows(player, region, Actions.INTERACT)
                        || invited(region, player.getUUID());
            }

            @Override
            public boolean mayAffect(Region region, Access access) {
                return !onDock(region, access.pos()) && mechanism(region, access);
            }

            @Override
            public boolean confines(ServerPlayer player, Region region) {
                return holds(player, region);
            }

            @Override
            public boolean visibleTo(ServerPlayer player, Region region) {
                return region.data().getBoolean(OPEN) || allows(player, region, Actions.BOARD)
                        || invited(region, player.getUUID());
            }

            /** Le moteur garde une copie des blocs : la silhouette vue de loin, et la restauration. */
            @Override
            public boolean mirrored() {
                return true;
            }
        };
    }

    private static boolean holdsPad(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).is(ExampleContent.LAUNCH_PAD.get())
                || level.getBlockState(pos.above()).is(ExampleContent.LAUNCH_PAD.get());
    }

    /** Un astéroïde ou une épave : ouvert à tous ; seuls le pas de tir et son socle sont intouchables. */
    private static RegionType site() {
        return new Area(Ids.SITE) {
            @Override
            public boolean mayModify(ServerPlayer player, Region region, Access access) {
                return !holdsPad(access.level(), access.pos());
            }

            @Override
            public boolean mayInteract(ServerPlayer player, Region region, Access access) {
                return true;
            }

            @Override
            public boolean mayAffect(Region region, Access access) {
                return !holdsPad(access.level(), access.pos()) && mechanism(region, access);
            }

            @Override
            public boolean confines(ServerPlayer player, Region region) {
                return holds(player, region);
            }

            /** Miner ou bâtir sur un lieu le rend permanent. */
            @Override
            public void touched(ServerLevel level, Region region, BlockPos at) {
                if (!level.getBlockState(at).is(ExampleContent.LAUNCH_PAD.get())) {
                    Sites.keep(level.getServer(), region);
                }
            }
        };
    }

    /** La cabine d'une navette : personne n'en change un bloc. */
    private static RegionType cabin() {
        return new Housing(Ids.CABIN) {
            @Override
            public boolean mayInteract(ServerPlayer player, Region region, Access access) {
                return passage(access);
            }

            @Override
            public boolean confines(ServerPlayer player, Region region) {
                return holds(player, region);
            }
        };
    }

    /** Le pont d'observation, commun à tous. */
    private static RegionType deck() {
        return new Housing(Ids.DECK) {
            @Override
            public boolean mayInteract(ServerPlayer player, Region region, Access access) {
                return passage(access);
            }

            @Override
            public boolean confines(ServerPlayer player, Region region) {
                return holds(player, region);
            }
        };
    }

    /** L'aire d'atterrissage d'un astre : personne ne doit rester coincé sur place. */
    private static RegionType landing() {
        return new Area(Ids.LANDING) {
            @Override
            public boolean mayInteract(ServerPlayer player, Region region, Access access) {
                return true;
            }

            @Override
            public boolean visibleTo(ServerPlayer player, Region region) {
                return false;
            }
        };
    }

    /** Par défaut : rien n'y change, ni à la main ni par un mécanisme. */
    private abstract static class Area implements RegionType {
        private final Id id;

        private Area(Id id) {
            this.id = id;
        }

        @Override
        public Id id() {
            return id;
        }

        @Override
        public boolean mayModify(ServerPlayer player, Region region, Access access) {
            return false;
        }

        @Override
        public boolean mayAffect(Region region, Access access) {
            return false;
        }
    }

    /**
     * Ce qu'on habite : l'exemple y met de l'air et une pesanteur. Sans cela on y aurait le vide ou l'air raréfié de
     * l'orbite, et la faible pesanteur de l'astre autour duquel on tourne.
     */
    private abstract static class Housing extends Area {
        private Housing(Id id) {
            super(id);
        }

        @Override
        public Environment environment(Region region, ServerLevel level, BlockPos pos, Environment current) {
            return Air.indoors(current.toBuilder().gravity(ExampleConfig.STATION_GRAVITY.get())).build();
        }
    }

    /** Le moteur ne dit rien à un joueur refusé : c'est au mod qui protège de le faire. */
    public static final class Refusals {
        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void refused(RegionProtectionEvent event) {
            if (!event.allowed() && event.region().type().namespace().equals(Ids.SPACE.namespace())) {
                event.access().player().ifPresent(
                        player -> player.displayClientMessage(Game.message("protected"), true));
            }
        }
    }
}
