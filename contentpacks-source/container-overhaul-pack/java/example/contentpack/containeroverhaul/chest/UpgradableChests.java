package example.contentpack.containeroverhaul.chest;

import com.catoxide.catoxidesbattlerebuild.core.registry.ContentHolders;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.EnumMap;
import java.util.Map;

/**
 * 可升级箱子（HUD 二期 / 容器层的第一块新容器）。
 *
 * <p><b>命名空间是 {@code sagittarius}</b>（用户指定），但实现全部住在 container-overhaul-pack。
 *
 * <p>方块、方块物品、升级物品都已经<b>数据驱动</b>：
 * <ul>
 *   <li>方块 = {@code blocks/chest.json} + attach {@code coh:upgradable_chest}；</li>
 *   <li>升级物品 = {@code items/chest_upgrade_*.json}（CPE 可编辑堆叠/稀有度/创造栏）；</li>
 *   <li>本类只剩「菜单类型」这一个必须 Java 注册的东西（Screen 绑定在客户端）。</li>
 * </ul>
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

    /** 数据驱动方块实体的 id（{@code <blockId>_be}，由 BatchContentRegistrar 命名）。 */
    public static final ResourceLocation CHEST_BE_ID =
            ResourceLocation.fromNamespaceAndPath(NAMESPACE, PATH + "_be");

    public static final DeferredRegister<MenuType<?>> MENU_TYPES =
            DeferredRegister.create(Registries.MENU, NAMESPACE);

    /**
     * 升级物品的 id（物品本体由 {@code items/<id>.json} 注册）。键 = 该材料“升到”的档位。
     */
    private static final Map<ChestTier, ResourceLocation> UPGRADE_ITEM_IDS =
            new EnumMap<>(ChestTier.class);

    static {
        upgrade(ChestTier.TWO_BY_THREE, "chest_upgrade_2x3");
        upgrade(ChestTier.THREE_BY_THREE, "chest_upgrade_3x3");
        upgrade(ChestTier.TWO_BY_NINE, "chest_upgrade_2x9");
        upgrade(ChestTier.THREE_BY_NINE, "chest_upgrade_3x9");
        upgrade(ChestTier.FIVE_BY_NINE, "chest_upgrade_5x9");
    }

    private static void upgrade(ChestTier tier, String path) {
        UPGRADE_ITEM_IDS.put(tier, ResourceLocation.fromNamespaceAndPath(NAMESPACE, path));
    }

    /** 工作台升级物品 id（物品本体在 items/crafting_upgrade_3x3.json，判据是标签）。 */
    public static final ResourceLocation CRAFTING_UPGRADE_3X3_ID =
            ResourceLocation.fromNamespaceAndPath(NAMESPACE, "crafting_upgrade_3x3");

    /** 背包升级物品 id（物品本体在 items/inventory_upgrade_9x1.json，判据是标签）。 */
    public static final ResourceLocation INVENTORY_UPGRADE_9X1_ID =
            ResourceLocation.fromNamespaceAndPath(NAMESPACE, "inventory_upgrade_9x1");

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
        ResourceLocation id = UPGRADE_ITEM_IDS.get(tier);
        return id == null ? ItemStack.EMPTY
                : ContentHolders.item(id).map(holder -> new ItemStack(holder.get())).orElse(ItemStack.EMPTY);
    }

    /** 材料对应的目标档位；不是升级材料时返回 {@code null}。 */
    public static ChestTier tierOf(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        for (Map.Entry<ChestTier, ResourceLocation> entry : UPGRADE_ITEM_IDS.entrySet()) {
            Item item = ContentHolders.item(entry.getValue()).map(DeferredHolder::get).orElse(null);
            if (item != null && stack.is(item)) {
                return entry.getKey();
            }
        }
        return null;
    }

    public static void register(IEventBus modBus) {
        MENU_TYPES.register(modBus);
        LogManager.serverInfo("UpgradableChest",
                "Registered %s: data-driven block/item + Java menu (0 slots base, 5 upgrade tiers)",
                CHEST_ID);
    }
}
