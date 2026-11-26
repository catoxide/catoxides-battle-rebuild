package example.contentpack.containeroverhaul.survival;

/**
 * 服务端「支持自定义生存菜单」的宣告。
 *
 * <p>E 键原版是纯客户端 {@code setScreen(new InventoryScreen(player))}，不经过服务端；
 * 我们的 3×3 需要真菜单（{@code SurvivalMenu} 只能服务端 {@code openMenu} 开），所以客户端
 * 必须先知道服务端装了这个包，才敢取消本地开屏、改发开屏意图。服务端登录时宣告一次，
 * 客户端按连接记住；没宣告（纯净服务端）就退回本地屏，不会发服务端不认识的包。
 *
 * <p>状态与屏无关，类本身两端都能加载（客户端分支只在客户端读它）。
 */
public final class SurvivalSupport {

    private static volatile boolean available;

    private SurvivalSupport() {
    }

    public static boolean available() {
        return available;
    }

    /** 收到服务端宣告。 */
    public static void mark() {
        available = true;
    }

    /** 换连接 / 断开时清掉，避免把上一个服务端的能力带到下一个。 */
    public static void reset() {
        available = false;
    }
}