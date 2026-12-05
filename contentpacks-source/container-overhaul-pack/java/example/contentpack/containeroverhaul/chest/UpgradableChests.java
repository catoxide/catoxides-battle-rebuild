package example.contentpack.containeroverhaul.chest;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.EnumMap;
import java.util.Map;

/**
 * 可升级箱子（HUD 二期 / 容器层的第一块新容器）。
 *
 * <p><b>命名空间是 {@code sagittarius}</b>（用户指定），但实现全部住在 container-overhaul-pack：
 * 方块 / 物品 / 方块实体 / 菜单都注册在 {@code sagittarius} 下，资源由本包 jar 提供。
 *
 * <p>容量由「升级材料」决定：初始 {@link ChestTier#EMPTY}（0 格），依次插
 * 2×3 → 3×3 → 2×9 → 3×9 → 5×9 的升级材料；材料放进升级槽就被消耗，箱子记住档位。
 * 升级槽只接受「下一档」的材料，不能跳级。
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
    public static final DeferredRegister<MenuType<?>> MENU_TYPES =
            DeferredRegister.create(Registries.MENU, NAMESPACE);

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

    /**
     * 升级物品：每个非空档位一件，占位贴图（先用原版铁锭，之后换）。
     * 键 = 该材料“升到”的档位。
     */
    public static final Map<ChestTier, DeferredHolder<Item, Item>> UPGRADE_ITEMS =
            new EnumMap<>(ChestTier.class);

    static {
        upgrade(ChestTier.TWO_BY_THREE, "chest_upgrade_2x3");
        upgrade(ChestTier.THREE_BY_THREE, "chest_upgrade_3x3");
        upgrade(ChestTier.TWO_BY_NINE, "chest_upgrade_2x9");
        upgrade(ChestTier.THREE_BY_NINE, "chest_upgrade_3x9");
        upgrade(ChestTier.FIVE_BY_NINE, "chest_upgrade_5x9");
    }

    private static void upgrade(ChestTier tier, String path) {
        UPGRADE_ITEMS.put(tier, ITEMS.register(path,
                () -> new Item(new Item.Properties().stacksTo(1))));
    }

    /** 工作台升级：装备后解锁 3×3 合成（判据见 {@code CraftingUnlock}，标签 {@code #crafting_3x3}）。 */
    public static final DeferredHolder<Item, Item> CRAFTING_UPGRADE_3X3 =
            ITEMS.register("crafting_upgrade_3x3", () -> new Item(new Item.Properties().stacksTo(1)));

    /** 背包升级：装备后物品栏 +1 行（判据见 {@code InventoryUpgrades}，标签 {@code #inventory_upgrade}）。 */
    public static final DeferredHolder<Item, Item> INVENTORY_UPGRADE_9X1 =
            ITEMS.register("inventory_upgrade_9x1", () -> new Item(new Item.Properties().stacksTo(1)));

    /**
     * 单菜单类型 + 服务端写入档位序号（{@code player.openMenu(..., buf -> buf.writeVarInt(tier))}）。
     * 客户端按同一序号造同尺寸的空容器，槽位内容由原版菜单同步。
     */
    public static final DeferredHolder<MenuType<?>, MenuType<UpgradableChestMenu>> CHEST_MENU =
            MENU_TYPES.register("chest", () -> IMenuTypeExtension.create(
                    (id, inv, buf) -> new UpgradableChestMenu(id, inv, buf.readVarInt())));

    private UpgradableChests() {
    }

    /** 升到 {@code tier} 所需的材料；{@link ChestTier#EMPTY} 没有材料。 */
    public static ItemStack materialFor(ChestTier tier) {
        DeferredHolder<Item, Item> item = UPGRADE_ITEMS.get(tier);
        return item == null ? ItemStack.EMPTY : new ItemStack(item.get());
    }

    /** 材料对应的目标档位；不是升级材料时返回 {@code null}。 */
    public static ChestTier tierOf(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        for (Map.Entry<ChestTier, DeferredHolder<Item, Item>> entry : UPGRADE_ITEMS.entrySet()) {
            if (stack.is(entry.getValue().get())) {
                return entry.getKey();
            }
        }
        return null;
    }

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        MENU_TYPES.register(modBus);
        modBus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
                event.accept(new ItemStack(CHEST_ITEM.get()));
            }
            if (event.getTabKey() == CreativeModeTabs.INGREDIENTS) {
                for (DeferredHolder<Item, Item> item : UPGRADE_ITEMS.values()) {
                    event.accept(new ItemStack(item.get()));
                }
                event.accept(new ItemStack(CRAFTING_UPGRADE_3X3.get()));
                event.accept(new ItemStack(INVENTORY_UPGRADE_9X1.get()));
            }
        });
        LogManager.serverInfo("UpgradableChest",
                "Registered %s: block + item + block entity + menu (0 slots base, 5 upgrade tiers)",
                CHEST_ID);
    }
}
