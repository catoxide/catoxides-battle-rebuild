package example.contentpack.containeroverhaul.chest;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 可升级箱子（HUD 二期 / 容器层的第一块新容器）。
 *
 * <p><b>命名空间是 {@code sagittarius}</b>（用户指定），但实现全部住在 container-overhaul-pack：
 * 方块 id / 物品 id / 方块实体 / 界面都注册在 {@code sagittarius:chest} 下，
 * 资源（assets/sagittarius、data/sagittarius）也由本包 jar 提供。
 *
 * <p>首版只做「原版箱子 27 格」：方块 → 方块实体（{@link UpgradableChestBlockEntity}）→
 * 原版 {@code ChestMenu}（3 行）→ 原版 {@code ChestScreen}。因为菜单类型仍是
 * {@code minecraft:generic_9x3}，container-overhaul 的悬浮物品栏 / 截底 / 布局层
 * （{@code SidePanelMounts} 白名单里有 {@code ChestMenu}）会自动接管这一屏 —— 这就是
 * 「基于 HUD 二期」的直接收益，不需要另写屏。
 *
 * <p>升级槽 / 扩容 / 锁格是下一步：{@link UpgradableChestBlockEntity#SLOT_COUNT} 与
 * {@code createMenu} 是唯一入口。
 */
public final class UpgradableChests {

    /** 用户指定的命名空间（射手座）——不是本包的 id。 */
    public static final String NAMESPACE = "sagittarius";
    public static final String PATH = "chest";

    public static final ResourceLocation CHEST_ID =
            ResourceLocation.fromNamespaceAndPath(NAMESPACE, PATH);

    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(Registries.BLOCK, NAMESPACE);
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(Registries.ITEM, NAMESPACE);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, NAMESPACE);

    public static final DeferredHolder<Block, UpgradableChestBlock> CHEST =
            BLOCKS.register(PATH, () -> new UpgradableChestBlock(BlockBehaviour.Properties.of()
                    .strength(2.5F)
                    .sound(SoundType.WOOD)));

    public static final DeferredHolder<Item, BlockItem> CHEST_ITEM =
            ITEMS.register(PATH, () -> new BlockItem(CHEST.get(), new Item.Properties()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<UpgradableChestBlockEntity>> CHEST_ENTITY =
            BLOCK_ENTITIES.register(PATH, () -> BlockEntityType.Builder
                    .of(UpgradableChestBlockEntity::new, CHEST.get())
                    .build(null));

    private UpgradableChests() {
    }

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        modBus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
                event.accept(new ItemStack(CHEST_ITEM.get()));
            }
        });
        // 注册期日志：客户端/服务端启动时一眼确认「箱子到底有没有进注册表」
        LogManager.serverInfo("UpgradableChest",
                "Registered %s: block + item + block entity, %d slots (creative: functional blocks)",
                CHEST_ID, UpgradableChestBlockEntity.SLOT_COUNT);
    }
}
