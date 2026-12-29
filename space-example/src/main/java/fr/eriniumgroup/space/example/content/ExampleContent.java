package fr.eriniumgroup.space.example.content;

import fr.eriniumgroup.space.example.EriniumSpaceExample;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterials;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** Les blocs et objets du mod. */
public final class ExampleContent {
    private static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, EriniumSpaceExample.ID);
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, EriniumSpaceExample.ID);
    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, EriniumSpaceExample.ID);

    public static final RegistryObject<Block> LAUNCH_PAD = BLOCKS.register("launch_pad",
            () -> new LaunchPadBlock(BlockBehaviour.Properties.of().strength(3, 1200).sound(SoundType.METAL)
                    .lightLevel(state -> 7).pushReaction(PushReaction.BLOCK).requiresCorrectToolForDrops()));
    public static final RegistryObject<Block> NAV_CONSOLE = BLOCKS.register("nav_console",
            () -> new NavConsoleBlock(BlockBehaviour.Properties.of().strength(3, 1200).sound(SoundType.METAL)
                    .lightLevel(state -> 7).requiresCorrectToolForDrops()));
    public static final RegistryObject<Block> AIRLOCK = BLOCKS.register("airlock",
            () -> new AirlockBlock(BlockBehaviour.Properties.of().strength(3, 1200).sound(SoundType.METAL)
                    .requiresCorrectToolForDrops()));

    public static final RegistryObject<Item> LAUNCH_PAD_ITEM = blockItem("launch_pad", LAUNCH_PAD);
    public static final RegistryObject<Item> NAV_CONSOLE_ITEM = blockItem("nav_console", NAV_CONSOLE);
    public static final RegistryObject<Item> AIRLOCK_ITEM = blockItem("airlock", AIRLOCK);
    public static final RegistryObject<Item> STATION_CORE = ITEMS.register("station_core",
            () -> new StationCoreItem(new Item.Properties().stacksTo(16)));
    /** Le casque étanche : porté, il protège du vide, du froid, de la chaleur et des rayonnements, et fait respirer. */
    public static final RegistryObject<Item> SPACE_HELMET = ITEMS.register("space_helmet",
            () -> new ArmorItem(ArmorMaterials.IRON, ArmorItem.Type.HELMET, new Item.Properties()));

    static {
        TABS.register("main", () -> CreativeModeTab.builder()
                .title(Component.translatable("itemGroup." + EriniumSpaceExample.ID))
                .icon(() -> new ItemStack(LAUNCH_PAD_ITEM.get()))
                .displayItems((parameters, output) -> {
                    output.accept(LAUNCH_PAD_ITEM.get());
                    output.accept(STATION_CORE.get());
                    output.accept(NAV_CONSOLE_ITEM.get());
                    output.accept(AIRLOCK_ITEM.get());
                    output.accept(SPACE_HELMET.get());
                }).build());
    }

    private ExampleContent() {
    }

    private static RegistryObject<Item> blockItem(String name, RegistryObject<Block> block) {
        return ITEMS.register(name, () -> new BlockItem(block.get(), new Item.Properties()));
    }

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        TABS.register(bus);
    }
}
