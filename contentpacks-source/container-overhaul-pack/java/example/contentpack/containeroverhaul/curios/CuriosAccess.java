package example.contentpack.containeroverhaul.curios;

import com.catoxide.catoxidesbattlerebuild.core.ui.CuriosUiGate;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import example.contentpack.containeroverhaul.ContainerOverhaulPack;
import example.contentpack.containeroverhaul.survival.SurvivalMenu;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.capability.ICuriosItemHandler;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Curios 的唯一接触面：读可见槽、读图标、执行一次点击。
 *
 * <p>壳的自定义接入（Q6 / Q13-V2）：位置、外观、分组归我们；槽标识 / 数量 / 图标 / 校验 /
 * 装备副作用全部来自 Curios 数据。所有写操作都经 {@code IDynamicStackHandler}，因此
 * {@code isItemValid}（{@code CuriosApi.isStackValid} + {@code ICurio.canEquip} +
 * {@code CurioCanEquipEvent}）与 {@code extractItem} 里的 {@code CurioCanUnequipEvent}
 * 照常执行 —— 绑定不可卸下就是靠后者（见 {@link CuriosPolicy}）。
 *
 * <p>本类只在 {@link CuriosCompat#available()} 为真时被加载。
 */
public final class CuriosAccess {

    private CuriosAccess() {
    }

    static void install(IEventBus modBus) {
        CuriosNetwork.register(modBus);
        CuriosPolicy.install();
        CuriosUiGate.setEnabled(true);
        LogManager.serverInfo(ContainerOverhaulPack.ID,
                "Curios 已接入：功能区走自建壳（自带屏的按键与按钮已取消）");
    }

    /** 功能区要显示的格：所有可见槽，按 Curios 给的表顺序、标识内按序号。 */
    public static List<CuriosCell> cells(@Nullable Player player) {
        if (player == null) {
            return List.of();
        }
        Optional<ICuriosItemHandler> inventory = CuriosApi.getCuriosInventory(player);
        if (inventory.isEmpty()) {
            return List.of();
        }
        List<CuriosCell> cells = new ArrayList<>();
        for (Map.Entry<String, ICurioStacksHandler> entry : inventory.get().getCurios().entrySet()) {
            ICurioStacksHandler handler = entry.getValue();
            if (!handler.isVisible()) {
                continue;
            }
            IDynamicStackHandler stacks = handler.getStacks();
            for (int index = 0; index < stacks.getSlots(); index++) {
                cells.add(new CuriosCell(entry.getKey(), index, stacks.getStackInSlot(index)));
            }
        }
        return cells;
    }

    /** 槽位底图（空槽时画在格子里）；标识没注册时 Curios 会给默认空槽图。 */
    public static ResourceLocation icon(String identifier) {
        return CuriosApi.getSlotIcon(identifier);
    }

    /** 槽名（tooltip 用）。缺翻译时退回键名，不抛错。 */
    public static String nameKey(String identifier) {
        return "curios.identifier." + identifier;
    }

    /**
     * 服务端执行一次点击（左 / 右键语义按原版槽位习惯）。
     *
     * <p>只认「玩家当前开着物品栏类菜单」这一种情形：正常路径是服务端开的
     * {@link SurvivalMenu}，服务端没装本包时是本地回退屏的 {@code inventoryMenu}。
     *
     * @return 数据是否被改动过（false = 这次点击什么都没发生）
     */
    public static boolean click(ServerPlayer player, String identifier, int index, int button) {
        if (player.isSpectator()) {
            return false;
        }
        AbstractContainerMenu menu = player.containerMenu;
        if (menu != player.inventoryMenu && !(menu instanceof SurvivalMenu)) {
            return false;
        }
        Optional<ICuriosItemHandler> inventory = CuriosApi.getCuriosInventory(player);
        if (inventory.isEmpty()) {
            return false;
        }
        Optional<ICurioStacksHandler> handler = inventory.get().getStacksHandler(identifier);
        if (handler.isEmpty()) {
            return false;
        }
        IDynamicStackHandler stacks = handler.get().getStacks();
        if (index < 0 || index >= stacks.getSlots()) {
            return false;
        }

        boolean changed = button == 1
                ? rightClick(menu, stacks, index)
                : leftClick(menu, stacks, index);
        if (changed) {
            // 同格换件不一定触发 CurioChangeEvent（槽位「有/无」状态没变），这里直接重判一次；
            // 先改再广播，解锁状态与槽位变化走同一批同步。
            if (menu instanceof SurvivalMenu survivalMenu) {
                survivalMenu.setUnlocked(CraftingUnlock.unlocked(player));
            }
            menu.broadcastChanges();
        }
        return changed;
    }

    private static boolean leftClick(AbstractContainerMenu menu, IDynamicStackHandler stacks, int index) {
        ItemStack carried = menu.getCarried();
        ItemStack existing = stacks.getStackInSlot(index);

        if (carried.isEmpty()) {
            if (existing.isEmpty()) {
                return false;
            }
            ItemStack taken = stacks.extractItem(index, existing.getCount(), false);
            if (taken.isEmpty()) {
                return false;
            }
            menu.setCarried(taken);
            return true;
        }

        if (existing.isEmpty()) {
            return moveInto(menu, stacks, index, carried);
        }
        if (!ItemStack.isSameItemSameComponents(carried, existing)) {
            return swap(menu, stacks, index, carried, existing);
        }
        return moveInto(menu, stacks, index, carried);
    }

    private static boolean rightClick(AbstractContainerMenu menu, IDynamicStackHandler stacks, int index) {
        ItemStack carried = menu.getCarried();
        ItemStack existing = stacks.getStackInSlot(index);

        if (carried.isEmpty()) {
            if (existing.isEmpty()) {
                return false;
            }
            int amount = (existing.getCount() + 1) / 2;
            ItemStack taken = stacks.extractItem(index, amount, false);
            if (taken.isEmpty()) {
                return false;
            }
            menu.setCarried(taken);
            return true;
        }

        ItemStack one = carried.copyWithCount(1);
        ItemStack remainder = stacks.insertItem(index, one, false);
        if (remainder.getCount() == one.getCount()) {
            return false;
        }
        carried.shrink(one.getCount() - remainder.getCount());
        if (carried.isEmpty()) {
            menu.setCarried(ItemStack.EMPTY);
        }
        return true;
    }

    /** 手上物品整摞放进槽（含叠加）；放不进的部分留在手上。 */
    private static boolean moveInto(AbstractContainerMenu menu, IDynamicStackHandler stacks,
                                    int index, ItemStack carried) {
        ItemStack remainder = stacks.insertItem(index, carried.copy(), false);
        int moved = carried.getCount() - remainder.getCount();
        if (moved <= 0) {
            return false;
        }
        carried.shrink(moved);
        menu.setCarried(carried.isEmpty() ? ItemStack.EMPTY : carried);
        return true;
    }

    /** 手上与槽里都是不一样的东西：先试放，放得下才交换。 */
    private static boolean swap(AbstractContainerMenu menu, IDynamicStackHandler stacks,
                                int index, ItemStack carried, ItemStack existing) {
        if (!stacks.insertItem(index, carried.copy(), true).isEmpty()) {
            return false;
        }
        ItemStack taken = stacks.extractItem(index, existing.getCount(), false);
        if (taken.isEmpty()) {
            return false;
        }
        ItemStack remainder = stacks.insertItem(index, carried.copy(), false);
        if (!remainder.isEmpty()) {
            // 预演通过但实际放不下：把原来的放回去，什么都不改。
            stacks.setStackInSlot(index, taken);
            return false;
        }
        menu.setCarried(taken);
        return true;
    }
}
