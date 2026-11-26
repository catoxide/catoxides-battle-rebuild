package example.contentpack.containeroverhaul.client;

import example.contentpack.containeroverhaul.survival.SurvivalSupport;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;

/**
 * 生存物品栏屏的本地回退版：服务端没装本包时用，仍是 {@code player.inventoryMenu}（2×2）。
 *
 * <p>正常路径不经过这里：服务端登录时宣告支持（{@link SurvivalSupport}），E 键改发开屏意图，
 * 由 {@link SurvivalMenuScreen} 显示真正的 3×3 菜单。本类只在「客户端装了包、服务端没有」
 * 时出场，保证那种情况下界面与原版数据仍然自洽（不加槽、不开菜单、不发包）。
 *
 * <p>屏 id 由本包登记到 hud-layout 的 {@code minecraft:inventory} 面板（见包初始化），
 * F8 布局与截底照旧。
 */
public final class SurvivalInventoryScreen extends AbstractSurvivalScreen<InventoryMenu> {

    public SurvivalInventoryScreen(Player player) {
        super(player.inventoryMenu, player.getInventory(), Component.translatable("container.crafting"));
    }

    @Override
    public boolean crafting3x3() {
        return false;
    }
}
