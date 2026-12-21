package example.contentpack.containeroverhaul;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import com.catoxide.catoxidesbattlerebuild.core.container.ContainerPolicies;
import com.catoxide.catoxidesbattlerebuild.core.contentpack.ContentPack;
import com.catoxide.catoxidesbattlerebuild.core.contentpack.ContentPackContext;
import com.catoxide.catoxidesbattlerebuild.core.recipe.RecipeJsonRewrites;
import com.catoxide.catoxidesbattlerebuild.core.script.ContentPackScripting;
import com.catoxide.catoxidesbattlerebuild.core.ui.ScreenPanels;
import com.catoxide.catoxidesbattlerebuild.core.ui.UiEditTargets;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import example.contentpack.containeroverhaul.chest.UpgradableChests;
import com.catoxide.catoxidesbattlerebuild.core.registry.attach.ContentAttachments;
import example.contentpack.containeroverhaul.probe.AttachProbeBlock;
import example.contentpack.containeroverhaul.chest.UpgradableChestBlock;
import example.contentpack.containeroverhaul.client.ContainerCut;
import example.contentpack.containeroverhaul.client.ContainerScreenGate;
import example.contentpack.containeroverhaul.client.ContainerUiRenderer;
import example.contentpack.containeroverhaul.client.CraftingBlockPanel;
import example.contentpack.containeroverhaul.client.CreativeInventorySlots;
import example.contentpack.containeroverhaul.client.CuriosAreaPanel;
import example.contentpack.containeroverhaul.client.CuriosAreaRenderer;
import example.contentpack.containeroverhaul.client.EffectColumnShift;
import example.contentpack.containeroverhaul.client.RecipeBookPanel;
import example.contentpack.containeroverhaul.client.SidePanelLayout;
import example.contentpack.containeroverhaul.client.SmithingKeepHintRenderer;
import example.contentpack.containeroverhaul.client.SurvivalInventoryScreen;
import example.contentpack.containeroverhaul.client.SurvivalMenuScreen;
import example.contentpack.containeroverhaul.client.SurvivalMenuScreens;
import example.contentpack.containeroverhaul.client.SurvivalScreenSwap;
import example.contentpack.containeroverhaul.client.UpgradableChestClient;
import example.contentpack.containeroverhaul.curios.CuriosCompat;
import example.contentpack.containeroverhaul.integration.InventoryProfilesNextCompat;
import example.contentpack.containeroverhaul.survival.SurvivalMenuNetwork;
import example.contentpack.containeroverhaul.survival.SurvivalMenus;
import example.contentpack.containeroverhaul.ui.CraftingBlockSelfTest;
import example.contentpack.containeroverhaul.ui.CuriosAreaSelfTest;
import example.contentpack.containeroverhaul.ui.InventoryCapacityPolicy;
import example.contentpack.containeroverhaul.ui.InventoryMigration;
import example.contentpack.containeroverhaul.ui.RecipeBookSelfTest;
import example.contentpack.containeroverhaul.ui.SidePanelCommands;
import example.contentpack.containeroverhaul.ui.SidePanelMounts;
import example.contentpack.containeroverhaul.ui.SidePanelSelfTest;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.NeoForge;

/**
 * 容器大改。
 *
 * <p>当前切片：
 * <ul>
 *   <li>战利品箱不可拆卸/不可置入 + 掉落物 45s 消失；</li>
 *   <li>「保留」附魔（灵魂绑定）：带附魔的物品死亡不掉落，保留时清掉其它附魔
 *       （{@link Soulbound}）；附魔不可直接获取，只能拿「保留升级锻造模板」在锻造台
 *       按物品价值消耗材料打上去（{@link KeepSmithing}）；</li>
 *   <li>可升级箱子（{@code sagittarius:chest}，HUD 二期容器层）：
 *       产出原版箱子的配方删除、以原版箱子为原料的配方改指它
 *       （{@link RecipeJsonRewrites}）；</li>
 *   <li>玩家物品栏扩到 45 格（快捷栏 9 + 背包 4 行），用装备中的 Curios 扩容件逐行解锁；锁住的格
 *       不可见、不可放入/取出，所有自动放置都跳过；</li>
 *   <li>物品栏屏与箱子屏截掉原版下半块，物品格全部挪到右侧悬浮板：快捷栏在底、背包行往上长，
 *       底板按解锁行数运行时现画；</li>
 *   <li>原侧面板的储物取消，4 格升级浮板也随 Q9 迁到 Curios；旧储物由登录迁移 +
 *       {@code /containeroverhaul sidepanel recover} 搬进物品栏。</li>
 * </ul>
 *
 * <p>其余 15 个容器菜单的悬浮物品栏不在本切片内。创造模式物品栏只做「不重叠」：
 * 物品栏页里附属槽的包装由 {@code CreativeInventorySlots} 摘掉，不承诺创造屏的布局改造。
 */
public final class ContainerOverhaulPack implements ContentPack {

    public static final String ID = "container-overhaul-pack";

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public String getDisplayName() {
        return "Container Overhaul";
    }

    @Override
    public String getVersion() {
        return "0.4.0";
    }

    @Override
    public void register(ContentPackContext context) {
        // attach 类型先注册；数据扫描本身是「延迟」的（core 在所有包 register() 之后统一跑），
        // 所以跨包的 attach 引用也不再受加载顺序影响。
        ContentAttachments.register("coh:probe", (props, ctx) -> new AttachProbeBlock(props));
        // 可升级箱子：数据定义在 blocks/chest.json，行为（Block/BE/菜单/渲染）由这个 attach 提供
        ContentAttachments.register("coh:upgradable_chest",
                (props, ctx) -> new UpgradableChestBlock(props, ctx.blockEntityType()));
        // 数据驱动内容（本包 jar 里的 items/*.json + blocks/*.json）：两阶段注册的延迟阶段执行。
        context.registerItemsAndBlocksDeferred();
        LootChests.registerRegistries(context.getModEventBus());
        Soulbound.register(context.getModEventBus());
        // 「保留」附魔的获取途径：锻造模板 + 运行时材料规则（配方在 data/.../recipe/keep_upgrade_smithing.json；
        // 材料 = base 物品第一层配方里价值最高的锭/通用材料/兜底，规则与价值表见 KeepMaterialRules + config）
        KeepMaterialRules.bind(context.config("keep_materials"));
        KeepSmithing.register(context.getModEventBus());
        // 可升级箱子（命名空间 sagittarius）：方块 / 物品 / 方块实体 / 自定义菜单（0 格起 + 升级槽）
        UpgradableChests.register(context.getModEventBus());
        // 合成接管：产出原版箱子的配方全删，用原版箱子作原料的配方全换成我们的箱子。
        // 临时运行时（Rhino）下由本包 jar 的 scripts/chest.js 注册同样的规则；
        // 脚本缺席（没装 Rhino / 本包没脚本）时才在这里走 native 兜底。
        if (!ContentPackScripting.ran(getId())) {
            RecipeJsonRewrites.removeOutput(ResourceLocation.withDefaultNamespace("chest"));
            RecipeJsonRewrites.replaceIngredient(ResourceLocation.withDefaultNamespace("chest"),
                    UpgradableChests.CHEST_ID);
        }
        InventoryCapacityPolicy.register();
        SidePanelMounts.register();
        // 生存菜单（原位 3×3）：菜单类型 + 开屏协议，与 Curios 无关；解锁判定缺席时恒 false
        SurvivalMenus.register(context.getModEventBus());
        SurvivalMenuNetwork.register(context.getModEventBus());
        // Curios 是外部 mod：缺席时整块功能区禁用，主块与合成块照常（Q10）
        CuriosCompat.install(context.getModEventBus());
        if (CatoxidesBattleRebuildConstants.CLIENT) {
            ContainerScreenGate.install();
            CreativeInventorySlots.install();
            UpgradableChestClient.register(context.getModEventBus());
            ContainerUiRenderer.init();
            // 锻造台「保留材料」提示：base 有资格时屏上画「保留材料：X」（动态材料规则的配套）
            SmithingKeepHintRenderer.init();
            SidePanelLayout.register();
            ContainerCut.register();
            // 合成块与 Curios 无关：生存菜单上一直在（Q2 拆块），F8 可拖
            UiEditTargets.register(CraftingBlockPanel.INSTANCE);
            // 配方书位置也归玩家（Q4/Q5）：小绿书默认贴主面板左侧，打开不再平移面板
            UiEditTargets.register(RecipeBookPanel.INSTANCE);
            // 两种生存屏都按原版 inventory 面板走布局（截底 / F8 偏移 / 效果列锚点）
            ScreenPanels.register(SurvivalMenuScreen.class, ResourceLocation.withDefaultNamespace("inventory"));
            ScreenPanels.register(SurvivalInventoryScreen.class,
                    ResourceLocation.withDefaultNamespace("inventory"));
            // 服务端开的生存菜单 → 我们的屏；同时接「服务端支持」的宣告
            SurvivalMenuScreens.register(context.getModEventBus());
            // E 键换屏（Q1-A1）：与 Curios 无关，装不装都换
            SurvivalScreenSwap.install();
            // 悬浮板占着右侧：药水效果列挪到主面板左边（M2 效果列）
            EffectColumnShift.install();
            // 排序 mod（IPN）软联动：缺席无副作用；在场按解锁行数喂它的玩家槽位模型
            InventoryProfilesNextCompat.install();
            CraftingBlockSelfTest.run();
            if (CuriosCompat.available()) {
                CuriosAreaRenderer.init();
                UiEditTargets.register(CuriosAreaPanel.INSTANCE);
            }
        }
        LogManager.serverInfo(ID, "Loot-chest marker + floating inventory registered");
    }

    @Override
    public void init() {
        ContainerPolicies.register(LootChests.POLICY);
        LootChests.installEventListeners();
        DroppedItemLifetime.install();
        Soulbound.install();
        KeepSmithingSelfTest.install();
        InventoryMigration.install();
        SidePanelCommands.install();
        SidePanelSelfTest.run();
        CuriosAreaSelfTest.run();
        RecipeBookSelfTest.run();
        // 合成块的几何自检在客户端跑（要读贴图常量）；配方判定口径要真实 RecipeManager，
        // 只能在服务端起服后跑 —— 2×2 四格必须落在容器连续的 2×2 上，光看槽位坐标查不出来。
        NeoForge.EVENT_BUS.addListener(CraftingBlockSelfTest::onServerStarted);
        LogManager.serverInfo(ID, "Loot chests locked; dropped items live %d ticks", DroppedItemLifetime.DESPAWN_TICKS);
    }
}
