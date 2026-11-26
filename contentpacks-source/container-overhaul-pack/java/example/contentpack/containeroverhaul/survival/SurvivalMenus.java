package example.contentpack.containeroverhaul.survival;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 生存菜单的类型登记（两侧都注册；客户端按类型找屏，见 {@code SurvivalMenuScreens}）。
 *
 * <p>解锁状态随开屏数据下发：服务端写一个 boolean，客户端工厂读同一个 boolean，
 * 于是两侧的 {@link SurvivalMenu} 对「网格是 3×3 还是 2×2」看法一致。
 * 2 参回落（没有数据）按未解锁处理 —— 那种路径只可能来自别的 mod 直接 {@code create}。
 */
public final class SurvivalMenus {

    private static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, CatoxidesBattleRebuildConstants.MODID);

    public static final DeferredHolder<MenuType<?>, MenuType<SurvivalMenu>> SURVIVAL =
            MENUS.register("survival_inventory", () -> IMenuTypeExtension.create(
                    (containerId, inventory, data) -> new SurvivalMenu(containerId, inventory,
                            data != null && data.readableBytes() > 0 && data.readBoolean())));

    private SurvivalMenus() {
    }

    public static void register(IEventBus modBus) {
        MENUS.register(modBus);
    }

    public static MenuType<SurvivalMenu> type() {
        return SURVIVAL.get();
    }
}