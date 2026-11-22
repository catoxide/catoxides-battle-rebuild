package example.contentpack.tech;

import com.catoxide.catoxidesbattlerebuild.core.inventory.PlayerInventoryLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * 研究界面的容器菜单：1 个交付槽 + 玩家 45 物品格 + 护甲 4 + 副手 1。
 *
 * <p>研究台是纯数据方块（没有 BlockEntity），菜单不挂容器，台子身份靠 {@link #tablePos()} /
 * {@link #tier()} 随开屏口令带过来。交付槽内容只活在这份菜单里：关屏时退回玩家，
 * 不写存档、也不跨屏保留。
 *
 * <p>槽位坐标由屏按分栏引擎逐帧写（布局会变），这里只保证槽序与下标稳定：
 * 0 = 交付槽，1–45 = 物品格，46–49 = 护甲，50 = 副手。
 */
public final class TechTreeMenu extends AbstractContainerMenu {

    public static final int DELIVERY_SLOT = 0;
    public static final int ITEM_SLOT_START = DELIVERY_SLOT + 1;
    public static final int ARMOR_SLOT_START = ITEM_SLOT_START + PlayerInventoryLayout.ITEM_SLOTS;
    public static final int OFFHAND_SLOT = ARMOR_SLOT_START + PlayerInventoryLayout.ARMOR_SLOTS;
    public static final int SLOT_COUNT = OFFHAND_SLOT + 1;

    private static final double MAX_DISTANCE_SQR = 8.0 * 8.0;
    /** 屏在分栏求解前先藏起槽位，避免构造与首帧之间误点（屏每帧写真实坐标）。 */
    private static final int HIDDEN_SLOT = -9999;

    private final SimpleContainer delivery = new SimpleContainer(1);
    private final Player player;
    private final BlockPos tablePos;
    private final int tier;
    /** 开屏时服务端读到的解锁格数：客户端的策略表不一定与服务端一致，按这里显示。 */
    private final int unlockedSlots;

    public TechTreeMenu(int containerId, Inventory inventory, BlockPos tablePos, int tier,
                        int unlockedSlots) {
        super(TechMenus.type(), containerId);
        this.player = inventory.player;
        this.tablePos = tablePos;
        this.tier = tier;
        this.unlockedSlots = unlockedSlots;

        addSlot(new DeliverySlot(delivery, 0, HIDDEN_SLOT, HIDDEN_SLOT));
        for (int i = 0; i < PlayerInventoryLayout.ITEM_SLOTS; i++) {
            addSlot(new Slot(inventory, i, HIDDEN_SLOT, HIDDEN_SLOT));
        }
        for (int i = 0; i < PlayerInventoryLayout.ARMOR_SLOTS; i++) {
            addSlot(new Slot(inventory, PlayerInventoryLayout.ARMOR_START + i, HIDDEN_SLOT, HIDDEN_SLOT));
        }
        addSlot(new Slot(inventory, PlayerInventoryLayout.OFFHAND_SLOT, HIDDEN_SLOT, HIDDEN_SLOT));
    }

    public BlockPos tablePos() {
        return tablePos;
    }

    public int tier() {
        return tier;
    }

    /** 屏据此决定物品栏显示几行；锁住的格不摆出来，避免玩家往格子上放东西才被拒。 */
    public int unlockedSlots() {
        return unlockedSlots;
    }

    /** 交付槽的服务端读取口：提交时只从这里扣物品。 */
    public Container deliveryContainer() {
        return delivery;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        if (index == DELIVERY_SLOT) {
            // 只退回「屏上摆出来的」物品格：护甲/副手格与未解锁格不可见，Shift 进去等于藏物品。
            int end = ITEM_SLOT_START + Math.min(unlockedSlots, PlayerInventoryLayout.ITEM_SLOTS);
            if (!moveItemStackTo(stack, ITEM_SLOT_START, end, true)) {
                return ItemStack.EMPTY;
            }
        } else if (!moveItemStackTo(stack, DELIVERY_SLOT, DELIVERY_SLOT + 1, false)) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        if (stack.getCount() == original.getCount()) {
            return ItemStack.EMPTY;
        }
        slot.onTake(player, stack);
        return original;
    }

    @Override
    public boolean stillValid(Player player) {
        return player != null
                && TechBlocks.isResearchTable(player.level().getBlockState(tablePos))
                && player.distanceToSqr(Vec3.atCenterOf(tablePos)) <= MAX_DISTANCE_SQR;
    }

    /**
     * 临时测试（2026-11-22）：交付槽里的铁锭 1:1 换成当前研究目标的点数。
     *
     * <p>只在服务端扣（客户端点完等同步）；没有目标或目标已满时 {@code credited == 0}，
     * 物品原样留在槽里。
     */
    @Override
    public void slotsChanged(Container container) {
        if (container == delivery) {
            exchangeIronIngots();
        }
        super.slotsChanged(container);
    }

    /**
     * 服务端每 tick 都会调到这里，兑换跟着目标走：先放铁锭再开始研究、目标解锁后换下一个，
     * 都不用重新动一下槽。{@code creditIronIngots} 没目标/已满时返回 0，天然幂等。
     */
    @Override
    public void broadcastChanges() {
        exchangeIronIngots();
        super.broadcastChanges();
    }

    private void exchangeIronIngots() {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        ItemStack stack = delivery.getItem(0);
        if (stack.isEmpty() || !stack.is(Items.IRON_INGOT)) {
            return;
        }
        int credited = TechService.creditIronIngots(serverPlayer, tablePos, stack.getCount());
        if (credited > 0) {
            stack.shrink(credited);
            delivery.setItem(0, stack.isEmpty() ? ItemStack.EMPTY : stack);
        }
    }

    /** 关屏（或换开别的容器）时把交付槽剩货退回玩家；服务端执行，客户端只清本地。 */
    @Override
    public void removed(Player player) {
        super.removed(player);
        if (player.level().isClientSide) {
            return;
        }
        ItemStack remaining = delivery.removeItemNoUpdate(0);
        if (!remaining.isEmpty()) {
            player.getInventory().placeItemBackInInventory(remaining);
        }
    }

    /**
     * SimpleContainer 变化不通知菜单，交付槽自己补一次 {@link #slotsChanged}：
     * 兑换与广播都在这里发生，槽内物品的增删改只有这一条路径。
     */
    private final class DeliverySlot extends Slot {
        DeliverySlot(Container container, int index, int x, int y) {
            super(container, index, x, y);
        }

        @Override
        public void setChanged() {
            super.setChanged();
            TechTreeMenu.this.slotsChanged(container);
        }
    }
}
