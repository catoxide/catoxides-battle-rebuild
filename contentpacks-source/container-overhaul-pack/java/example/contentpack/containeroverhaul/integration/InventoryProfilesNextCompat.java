package example.contentpack.containeroverhaul.integration;

import com.catoxide.catoxidesbattlerebuild.core.inventory.PlayerInventoryLayout;
import com.catoxide.catoxidesbattlerebuild.core.inventory.PlayerInventoryPolicies;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import example.contentpack.containeroverhaul.ui.SidePanel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;

/**
 * 物品栏排序 mod（Inventory Profiles Next）的软联动 —— 按
 * {@code design/PACK_DEPS_AND_LINKAGE.md} §4 的三件套做：
 *
 * <ol>
 *   <li><b>声明</b>：本包 MANIFEST 的 {@code Module-Mod-Optional: …, inventoryprofilesnext}；</li>
 *   <li><b>gate</b>：{@link #available()} 只查 {@code ModList}，不 import 任何 IPN 类型；</li>
 *   <li><b>桥接隔离</b>：真正碰 IPN 类的只有 {@link #apply}/{@link #sort}，而且走<b>反射</b> ——
 *       不编译依赖、不把它的 jar 打进/放进本仓库（IPN 是 AGPL-3，我们只调用它公开的 API）。</li>
 * </ol>
 *
 * <p>IPN 的“玩家物品栏”是硬编码的原版容器下标（{@code PlayerSlotIds(hotbar 0..8, storage 9..35,
 * offhand 40)}，靠 {@code Slot.container + Slot.getSlotIndex()} 匹配菜单槽）。我们是 45 格、
 * 第 4 行 36–44、锁行 9..未解锁-1、副手 49 —— 直接用它就会「第 4 行不参与排序、锁着的行被塞东西、
 * 副手指到第 4 行」。IPN 2.2.5 留了公开注入点 {@code AreaTypes.setPlayerSlotIds(...)}，且它的
 * {@code playerStorage/playerHotbar/playerMainhand} 区域是<b>惰性</b>读这个字段的（{@code AreaTypes}
 * 里的 lambda 每次现取），所以喂一份我们的模型就够了，不用碰它的排序算法。
 *
 * <p>「整理」按钮：IPN 自己的按钮只出现在它认得的屏类上，我们自建的生存屏 / 回退屏不在它的屏表里
 * （也没有加它的 {@code @IPNGuiHint} 注解 —— 那需要把 AGPL 的 jar 变成编译依赖），所以由
 * {@code AbstractSurvivalScreen} 自己加一个按钮，点击走 {@link #sort}。
 *
 * <p>两个已知边界（不阻塞排序本身）：
 * <ul>
 *   <li>{@code playerOffhand} 区域在 IPN 的 {@code <clinit>} 里用当时的 offhand 值<b>写死</b>了
 *       （int 数组参数），改不到 —— 副手的「手部」相关功能仍看 40；排序不经过它；</li>
 *   <li>槽位模型在容量变化（装备/卸下扩容件）后由客户端 tick 检测并重喂，不需要重开界面。</li>
 * </ul>
 */
public final class InventoryProfilesNextCompat {

    public static final String MOD_ID = "inventoryprofilesnext";
    private static final String TAG = "IpnCompat";

    private static boolean wired;
    private static boolean failed;
    private static boolean surfaceVerified;
    private static int appliedUnlocked = Integer.MIN_VALUE;

    private InventoryProfilesNextCompat() {
    }

    /** 客户端 init 调用一次；缺席时只留一条 info（R3：不装 = 无副作用）。 */
    public static void install() {
        if (wired) {
            return;
        }
        wired = true;
        if (!available()) {
            LogManager.clientInfo(TAG, "Inventory Profiles Next 未安装：不喂槽位模型（排序 mod 缺席不影响物品栏）");
            return;
        }
        // 反射面校验放到第一次客户端 tick：那时 IPN 自己的 Kotlin 初始化已经跑完，
        // 提前 Class.forName 会把它的 <clinit> 拽在 mod loading 中途执行。
        NeoForge.EVENT_BUS.addListener(InventoryProfilesNextCompat::onClientTick);
        LogManager.clientInfo(TAG, "Inventory Profiles Next 已接线：首个 tick 校验反射面后按解锁行数喂槽位模型");
    }

    /** 只查 ModList，不加载任何 IPN 类型。 */
    public static boolean available() {
        ModList mods = ModList.get();
        return mods != null && mods.isLoaded(MOD_ID);
    }

    /** 已成功喂进去的解锁数；{@code Integer.MIN_VALUE} 表示还没成功过（自检/日志用）。 */
    public static int appliedUnlocked() {
        return appliedUnlocked;
    }

    /**
     * IPN 是否已经给<b>当前屏</b>建好了它自己的按钮（整理 / 一键导入）。
     *
     * <p>它把按钮建在自己的渲染管线里（不进原版 {@code children()}），但
     * {@code ContainerScreenEventHandler.currentWidgets} 是它的公开状态，每次屏 init 时整体替换。
     * 用这个判断来决定要不要加我们的回退按钮，避免同一个屏出现两个入口。
     */
    public static boolean hasNativeButtons() {
        if (!available() || failed) {
            return false;
        }
        try {
            Class<?> handler = Class.forName("org.anti_ad.mc.ipnext.gui.inject.ContainerScreenEventHandler");
            Object instance = handler.getField("INSTANCE").get(null);
            Object widgets = handler.getMethod("getCurrentWidgets").invoke(instance);
            return widgets instanceof java.util.Collection<?> collection && !collection.isEmpty();
        } catch (Throwable error) {
            return false;
        }
    }

    /**
     * 用 IPN 的排序动作整理当前菜单（回退按钮调这个；IPN 自己的按钮在场时不会用到）。
     *
     * <p>IPN 对<b>不认识的菜单</b>默认按 {@code {SORTABLE_STORAGE, RECTANGULAR, WIDTH_9}} 处理，
     * 正好是我们的悬浮板形状；排序区仍受上面喂的 {@code PlayerSlotIds} 约束，只动解锁的行。
     *
     * @return 是否真的调到了 IPN（缺席 / 版本不匹配返回 false）
     */
    public static boolean sort(AbstractContainerMenu menu) {
        if (menu == null || !available() || failed) {
            return false;
        }
        try {
            Class<?> actions = Class.forName("org.anti_ad.mc.ipnext.inventory.GeneralInventoryActions");
            Object instance = actions.getField("INSTANCE").get(null);
            actions.getMethod("doSort", AbstractContainerMenu.class, boolean.class, boolean.class)
                    .invoke(instance, menu, false, false);
            return true;
        } catch (Throwable error) {
            failed = true;
            LogManager.clientWarn(TAG, "IPN 排序调用失败（版本不匹配？），本次会话不再重试：%s", error);
            return false;
        }
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        if (failed) {
            return;
        }
        if (!surfaceVerified) {
            try {
                verifyReflectionSurface();
                surfaceVerified = true;
                LogManager.clientInfo(TAG, "反射面校验通过（AreaTypes / PlayerSlotIds / doSort）");
            } catch (Throwable error) {
                failed = true;
                LogManager.clientWarn(TAG, "IPN 反射面不匹配（版本不同？），本次会话不接入排序：%s", error);
                return;
            }
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        int unlocked = PlayerInventoryPolicies.unlockedItemSlots(player);
        if (unlocked == appliedUnlocked) {
            return;
        }
        try {
            apply(player, unlocked);
            appliedUnlocked = unlocked;
            LogManager.clientInfo(TAG, "槽位模型已同步：热键栏 0–%d / 存储 %s / 副手 %d",
                    SidePanel.ROW_SLOTS - 1, java.util.Arrays.toString(SidePanel.storageRange(unlocked)),
                    PlayerInventoryLayout.OFFHAND_SLOT);
        } catch (Throwable error) {
            // 版本不匹配（IPN 改了类名/签名）→ 永久关闭，别每 tick 刷日志。
            failed = true;
            LogManager.clientWarn(TAG, "IPN 槽位模型注入失败（版本不匹配？），本次会话不再重试：%s", error);
        }
    }

    /**
     * 把所有反射签名解析一遍（不执行）——接入时就确认 IPN 版本对得上，别等第一次 tick 才炸。
     */
    private static void verifyReflectionSurface() throws ReflectiveOperationException {
        Class<?> areaTypesClass = Class.forName("org.anti_ad.mc.ipnext.inventory.AreaTypes");
        areaTypesClass.getField("INSTANCE");
        areaTypesClass.getMethod("setPlayerSlotIds",
                Class.forName("org.anti_ad.mc.ipnext.inventory.PlayerSlotIds"));

        Class<?> rangeClass = Class.forName("kotlin.ranges.IntRange");
        rangeClass.getConstructor(int.class, int.class);

        Class<?> function0 = Class.forName("kotlin.jvm.functions.Function0");
        Class<?> slotIdsClass = Class.forName("org.anti_ad.mc.ipnext.inventory.PlayerSlotIds");
        slotIdsClass.getConstructor(rangeClass, rangeClass, int.class, function0);

        Class<?> actions = Class.forName("org.anti_ad.mc.ipnext.inventory.GeneralInventoryActions");
        actions.getField("INSTANCE");
        actions.getMethod("doSort", AbstractContainerMenu.class, boolean.class, boolean.class);

        // 屏级按钮状态（判断 IPN 有没有给当前屏建原生按钮）
        Class<?> screenHandler =
                Class.forName("org.anti_ad.mc.ipnext.gui.inject.ContainerScreenEventHandler");
        screenHandler.getField("INSTANCE");
        screenHandler.getMethod("getCurrentWidgets");
    }

    /**
     * 只在这里碰 IPN：构造 {@code PlayerSlotIds} 并 {@code AreaTypes.setPlayerSlotIds(...)}。
     *
     * <p>反射签名对齐 IPN 2.2.5（已用字节码核对）：{@code PlayerSlotIds(IntRange, IntRange, int,
     * Function0<Int>)}；{@code AreaTypes.INSTANCE} 是 Kotlin object 的静态字段。
     */
    private static void apply(LocalPlayer player, int unlocked) throws ReflectiveOperationException {
        Class<?> areaTypesClass = Class.forName("org.anti_ad.mc.ipnext.inventory.AreaTypes");
        Object areaTypes = areaTypesClass.getField("INSTANCE").get(null);

        Class<?> rangeClass = Class.forName("kotlin.ranges.IntRange");
        Constructor<?> range = rangeClass.getConstructor(int.class, int.class);
        Object hotbar = range.newInstance(0, SidePanel.ROW_SLOTS - 1);
        int[] storage = SidePanel.storageRange(unlocked);
        Object storageRange = range.newInstance(storage[0], storage[1]);

        Class<?> function0 = Class.forName("kotlin.jvm.functions.Function0");
        Object mainhand = Proxy.newProxyInstance(function0.getClassLoader(), new Class<?>[]{function0},
                (proxy, method, args) -> switch (method.getName()) {
                    case "invoke" -> player.getInventory().selected;
                    case "toString" -> "container-overhaul/mainhand";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> null;
                });

        Class<?> slotIdsClass = Class.forName("org.anti_ad.mc.ipnext.inventory.PlayerSlotIds");
        Constructor<?> slotIdsCtor =
                slotIdsClass.getConstructor(rangeClass, rangeClass, int.class, function0);
        Object slotIds = slotIdsCtor.newInstance(
                hotbar, storageRange, PlayerInventoryLayout.OFFHAND_SLOT, mainhand);
        areaTypesClass.getMethod("setPlayerSlotIds", slotIdsClass).invoke(areaTypes, slotIds);
    }
}
