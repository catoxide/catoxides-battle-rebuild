package example.contentpack.containeroverhaul.ui;

import com.catoxide.catoxidesbattlerebuild.core.inventory.IPlayerInventoryPolicy;
import com.catoxide.catoxidesbattlerebuild.core.inventory.PlayerInventoryPolicies;
import example.contentpack.containeroverhaul.curios.CuriosCompat;
import example.contentpack.containeroverhaul.curios.InventoryUpgrades;
import net.minecraft.world.entity.player.Player;

/**
 * 解锁策略：装备中的扩容饰品件数决定可用的物品格数（Q9：从 4 格升级板迁过来）。
 *
 * <p>数据源 {@link InventoryUpgrades}：Curios 存档挂在玩家实体上，服务端与客户端读到的是
 * 同一份（客户端有同步副本），所以这里**不再分侧**——之前「客户端只能读当前菜单挂载的升级容器、
 * 没开屏就按 45 放行」的两套状态随这次迁移一起消失。
 *
 * <p>Curios 缺席 / 拿不到玩家时按全解锁（{@link SidePanel#MAX_ITEM_SLOTS}）：
 * 没有饰品来源就没有解锁手段，这时再设门槛只会把物品永久锁在第 2–4 行（R3：没策略等于不限制）。
 */
public final class InventoryCapacityPolicy implements IPlayerInventoryPolicy {

    private static final InventoryCapacityPolicy INSTANCE = new InventoryCapacityPolicy();

    private InventoryCapacityPolicy() {}

    public static void register() {
        PlayerInventoryPolicies.register(INSTANCE);
    }

    @Override
    public int unlockedItemSlots(Player player) {
        if (player == null || !CuriosCompat.available()) {
            return SidePanel.MAX_ITEM_SLOTS;
        }
        return InventoryUpgrades.unlockedSlots(player);
    }
}
