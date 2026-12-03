package example.contentpack.containeroverhaul.curios;

import com.catoxide.catoxidesbattlerebuild.core.inventory.PlayerInventoryLayout;
import example.contentpack.containeroverhaul.ContainerOverhaulPack;
import example.contentpack.containeroverhaul.ui.SidePanel;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;

/**
 * 物品栏格数的来源：装备中的 Curios 件（Q9：从 4 格升级板迁到饰品）。
 *
 * <p>每件属于 {@code #container-overhaul-pack:inventory_upgrade} 的<b>已装备</b>饰品 +1 行
 * （{@link #SLOTS_PER_ITEM} 格），基线 {@link SidePanel#BASE_UNLOCKED}（快捷栏），上限 45。
 * 数据在玩家实体的 Curios 存档里（{@code CurioInventory} 是 {@code INBTSerializable}）：
 * 关屏 / 退出即保存、客户端有同步副本 —— 不再依赖世界 {@code SavedData}，也不再需要
 * 「客户端读不到就先按 45 放行」。
 *
 * <p>两条闸门（{@link CuriosPolicy}）：
 * <ul>
 *   <li><b>卸下</b>：拔掉会把还没收走的行重新锁上时拒绝（{@link #wouldStrandItems}）——
 *       锁住的格取不出来，等于把物品藏进玩家打不开的地方；</li>
 *   <li><b>死亡</b>：这一标签注册成 {@code DropRule.DESTROY}（消失诅咒语义，死亡即销毁）。</li>
 * </ul>
 *
 * <p>具体是哪件物品 / 占哪个 Curios 槽由搓包决定（标签内容），代码只认标签。
 */
public final class InventoryUpgrades {

    /**
     * 扩容件标签。占位内容：`minecraft:compass`（进 {@code curios:ring} ×2 / {@code belt} /
     * {@code charm} 四个槽，见包内 {@code data/curios/tags/item/*.json}）——
     * 换正式物品时只改这几份 JSON 与这里，不用动 UI/容量代码。
     */
    public static final TagKey<Item> ROW_TAG = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath(ContainerOverhaulPack.ID, "inventory_upgrade"));

    /** 每件饰品解锁的格数（一行）。 */
    public static final int SLOTS_PER_ITEM = SidePanel.ROW_SLOTS;
    /** 最多几件（= 背包 4 行）。 */
    public static final int MAX_ITEMS = SidePanel.BACKPACK_ROWS;

    private InventoryUpgrades() {
    }

    /** 装备中、属于本标签的件数，夹到 0..{@link #MAX_ITEMS}；Curios 缺席时 0。 */
    public static int equippedItems(Player player) {
        if (player == null || !CuriosCompat.available()) {
            return 0;
        }
        int count = 0;
        for (CuriosCell cell : CuriosAccess.cells(player)) {
            if (!cell.stack().isEmpty() && cell.stack().is(ROW_TAG)) {
                count++;
            }
        }
        return Math.min(count, MAX_ITEMS);
    }

    /** 件数 → 可用物品格数：基线 + 每件一行，封顶 45。纯函数，自检直接查。 */
    public static int unlockedForItems(int items) {
        int clamped = Math.max(0, Math.min(items, MAX_ITEMS));
        return Math.min(SidePanel.BASE_UNLOCKED + clamped * SLOTS_PER_ITEM, SidePanel.MAX_ITEM_SLOTS);
    }

    public static int unlockedSlots(Player player) {
        return unlockedForItems(equippedItems(player));
    }

    /**
     * 只保留 {@code items} 件时，物品栏里会不会有东西被重新锁进取不出来的行。
     *
     * <p>纯函数（只读 {@link Inventory}），自检与服务端卸下闸门共用。
     */
    public static boolean wouldStrandItems(Inventory inventory, int items) {
        if (inventory == null) {
            return false;
        }
        int unlocked = unlockedForItems(items);
        for (int slot = unlocked; slot < PlayerInventoryLayout.ITEM_SLOTS; slot++) {
            if (!inventory.getItem(slot).isEmpty()) {
                return true;
            }
        }
        return false;
    }
}
