package example.contentpack.gunsmith.server;

import com.catoxide.catoxidesbattlerebuild.core.inventory.ItemReturns;
import com.catoxide.catoxidesbattlerebuild.core.inventory.PlayerInventoryPolicies;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import com.tacz.guns.api.item.IGun;
import example.contentpack.gunsmith.GunsmithMode;
import example.contentpack.gunsmith.GunsmithSource;
import example.contentpack.gunsmith.menu.GunsmithMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/**
 * 服务端入口：判断目标枪（主手或指定背包槽）是否 TaCZ 枪，然后开图纸菜单。
 *
 * <p>菜单是容器屏的骨架：玩家背包槽 + 装填槽都在 {@link GunsmithMenu} 里。
 * 枪的挂点/配件不进网络包 —— 两端都从目标枪栈现读，配件自带的 DataComponents
 * 因此不会被剥掉（图标不再是紫黑块），装/拆后也能立刻反映。
 *
 * <p>组装/拆解后用 {@code shouldTriggerClientSideContainerClosingOnOpen=false} 重开：
 * 服务端不先发关闭包，客户端直接换成新屏，看起来是同一张界面切换视图而不是关掉再开。
 */
public final class GunsmithService {

    private static final String TAG = "Gunsmith";

    private GunsmithService() {
    }

    public static void open(ServerPlayer player, GunsmithSource source) {
        open(player, source, GunsmithMenu.GUN_IN_HAND);
    }

    /**
     * 打开图纸菜单，改装目标固定在 {@code gunSlot}（-1 = 主手）。
     * 目标不是枪时落到组装模式。
     */
    public static void open(ServerPlayer player, GunsmithSource source, int gunSlot) {
        if (source != GunsmithSource.KEY) {
            LogManager.serverWarn(TAG, "gunsmith source %s not available yet", source);
            return;
        }

        // 光标上的东西在换菜单时不会被自动收回，先放回背包免得丢
        returnCarried(player);

        ItemStack target = gunSlot >= 0 && gunSlot < player.getInventory().getContainerSize()
                ? player.getInventory().getItem(gunSlot)
                : player.getMainHandItem();
        GunsmithMode mode = IGun.getIGunOrNull(target) == null ? GunsmithMode.ASSEMBLE : GunsmithMode.MODIFY;
        // 解锁格数在服务端读：客户端策略表拿不到服务端升级档（与科技树屏同一条口径）
        int unlockedSlots = PlayerInventoryPolicies.unlockedItemSlots(player);

        player.openMenu(new Provider(mode, unlockedSlots, gunSlot));
    }

    /** 光标栈不属于任何槽位，重开菜单前主动退回背包，背包满时由原版丢在脚下。 */
    private static void returnCarried(ServerPlayer player) {
        if (!(player.containerMenu instanceof GunsmithMenu menu)) {
            return;
        }
        ItemStack carried = menu.getCarried();
        if (carried.isEmpty()) {
            return;
        }
        menu.setCarried(ItemStack.EMPTY);
        ItemReturns.give(player, carried);
    }

    private record Provider(GunsmithMode mode, int unlockedSlots, int gunSlot) implements MenuProvider {

        @Override
        public Component getDisplayName() {
            return Component.translatable("gunsmith_pack.ui.title");
        }

        @Override
        public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
            return new GunsmithMenu(containerId, inventory, mode.ordinal(), unlockedSlots, gunSlot);
        }

        /** 不先发关闭包：客户端在收到打开包时直接换屏，避免组装/拆解后闪一下世界。 */
        @Override
        public boolean shouldTriggerClientSideContainerClosingOnOpen() {
            return false;
        }

        @Override
        public void writeClientSideData(AbstractContainerMenu menu, RegistryFriendlyByteBuf buffer) {
            buffer.writeByte(mode.ordinal());
            buffer.writeVarInt(unlockedSlots);
            buffer.writeVarInt(gunSlot);
        }
    }
}
