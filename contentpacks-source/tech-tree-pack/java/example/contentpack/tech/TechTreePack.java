package example.contentpack.tech;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import com.catoxide.catoxidesbattlerebuild.core.contentpack.ClientItemExtensionRegistrar;
import com.catoxide.catoxidesbattlerebuild.core.contentpack.ClientRenderRegistrar;
import com.catoxide.catoxidesbattlerebuild.core.contentpack.ContentPack;
import com.catoxide.catoxidesbattlerebuild.core.contentpack.ContentPackContext;
import com.catoxide.catoxidesbattlerebuild.core.inventory.PlayerInventoryPolicies;
import com.catoxide.catoxidesbattlerebuild.core.quest.QuestEvents;
import com.catoxide.catoxidesbattlerebuild.core.quest.QuestSystem;
import com.catoxide.catoxidesbattlerebuild.core.registry.BatchContentRegistrar;
import com.catoxide.catoxidesbattlerebuild.core.registry.ContentHolders;
import com.catoxide.catoxidesbattlerebuild.core.registry.DebugStickCompat;
import com.catoxide.catoxidesbattlerebuild.core.tech.TechHooks;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import example.contentpack.tech.client.ResearchTableItemRenderer;
import example.contentpack.tech.client.ResearchTableRenderer;
import example.contentpack.tech.client.StressConverterRenderer;
import example.contentpack.tech.client.TechClientScreens;
import example.contentpack.tech.client.TechTableTooltips;
import example.contentpack.tech.client.layout.TechLayoutSelfTest;
import example.contentpack.tech.command.TechCommand;
import example.contentpack.tech.compat.CreateStressCompat;
import example.contentpack.tech.network.TechNetwork;
import example.contentpack.tech.quest.TechQuestBridge;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.registries.DeferredHolder;

/**
 * 科技树包（v2）：研究台方块 + 任务书式分页 GUI + 数据驱动条件 + 按钮提交研究。
 *
 * <p>玩法入口是研究台的右键交互（不是按键）：交互时绑定「哪一张台子」，
 * 节点的条件（{@code requirements}）、可见性（{@code visibleWhen}）与可重置解锁
 * 全部由 {@code techs/tree.json} 声明，条件类型可通过 {@link TechHooks} 扩展。
 * 科技点与解锁进度归属于具体的研究台（维度 + 坐标），但整台状态会随掉落的物品组件移动
 * （{@code tech_tree_pack:table_state}）：拆台时写入物品并清掉旧坐标，放下时导入新坐标；
 * 空白台子放下不继承旧坐标的残留数据。玩家自身只保留触发器与任务完成记录。
 * 任务完成发研究点与节点任务自动注册由 {@link #QUEST_RESEARCH_LINE} 暂停。
 * <p>可选适配 Create：装了 Create 6.0 才注册应力 → 研究点转换机（接触点收敛在
 * {@code compat/CreateStressCompat}，缺失时本包其余功能不受影响）。
 */
public class TechTreePack implements ContentPack {

    private static final String TAG = "TechTreePack";
    /**
     * 研究点任务线（2026-11-22 起暂停）：节点任务自动注册 + 任务完成发研究点。
     *
     * <p>任务内容目前没有，先关掉；做任务时按任务系统的通用奖励接回来。
     */
    private static final boolean QUEST_RESEARCH_LINE = false;

    @Override
    public String getId() {
        return "tech_tree_pack";
    }

    @Override
    public String getDisplayName() {
        return "Tech Tree Pack";
    }

    @Override
    public String getVersion() {
        return "0.1.0";
    }

    @Override
    public void register(ContentPackContext context) {
        // 0. 物品组件（研究台搬台状态）先登记；方块/物品注册紧随其后
        TechTableComponents.register(context.getModEventBus());

        // 1. 物品与方块（研究点 / 研究台）
        BatchContentRegistrar.Result items = context.registerItemsAndBlocksFromJar();
        LogManager.serverInfo(TAG, "items/blocks registered: items={}, blocks={}",
                items.items(), items.blocks());
        if (!items.problems().isEmpty()) {
            LogManager.serverError(TAG, "item/block registration problems: {}", items.problems());
        }

        // 2. 树数据：解析 + 自检（重复 id / 缺前置 / 成环 / 非法成本均打 ERROR）
        TechTree tree = TechTreeLoader.load();
        TechService.install(tree);
        // 研究台可移动：拆台写组件、放下导入、旧坐标清理
        ResearchTableMove.install();
        TechTableMoveSelfTest.install();
        LogManager.serverInfo(TAG, "tech tree loaded: {} node(s), {} research item(s), "
                        + "{} page(s)",
                tree.nodes().size(), tree.research().size(), tree.pages().size());

        // 2.1 条件扩展：其它包消费该 capability 注册自定义条件类型
        context.provide(TechHooks.REQUIREMENTS, TechRequirementEngine::registerExtension);
        NeoForge.EVENT_BUS.addListener((TechHooks.TriggerEvent event) ->
                TechService.fireTrigger(event.player, event.trigger));

        // 3. 个人任务：条件满足即发放，解锁节点即完成（可重复提交走界面按钮，不再生成任务）
        QuestSystem questSystem = QuestSystem.getInstance();
        TechQuestBridge.registerFactories(questSystem);
        if (QUEST_RESEARCH_LINE) {
            TechQuestBridge.registerQuests(context, tree);
        }
        QuestSystem.installDefaultDriver();

        // 3.1 完成任务 → 研究点计入当前研究目标（没有目标时丢弃，不设通用余额）
        NeoForge.EVENT_BUS.addListener(TechTreePack::onQuestCompleted);

        // 4. 网络（S2C 状态；C2S 请求/解锁/提交）
        TechNetwork.register(context.getModEventBus());

        // 4.1 容器菜单（开屏走 MenuType；交付槽在菜单里）+ 屏注册与布局自检只走客户端
        TechMenus.register(context.getModEventBus());
        if (CatoxidesBattleRebuildConstants.CLIENT) {
            TechClientScreens.register(context.getModEventBus());
            TechTableTooltips.install();
            TechLayoutSelfTest.run();
        }

        // 5. 右键研究台打开界面（双端拦截，服务端校验后下发 open）
        NeoForge.EVENT_BUS.addListener(TechTreePack::onRightClickResearchTable);

        // 6. 存档：进入世界时确保 SavedData 已加载（overworld 承载）
        NeoForge.EVENT_BUS.addListener((LevelEvent.Load event) -> {
            if (event.getLevel() instanceof ServerLevel level
                    && level.dimension().equals(Level.OVERWORLD)) {
                TechSavedData.get(level);
            }
        });

        // 7. 登录即同步一次进度（界面晚开也能拿到最新状态）
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                TechService.sync(player);
            }
        });

        // 8. /techtree 调试命令（包内自定义，暂无全局命令规范）
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) ->
                TechCommand.register(event.getDispatcher()));

        // 9. 可选联动：Create 应力 → 研究点。桥接类只在 gate 通过后首次引用
        //    （design/PACK_DEPS_AND_LINKAGE.md §4 软依赖三件套）。
        if (ModList.get().isLoaded("create")) {
            CreateStressCompat.register(context);
        } else {
            LogManager.serverInfo(TAG,
                    "Create not installed: stress converter disabled");
        }

        LogManager.serverInfo(TAG, "TechTreePack registered");
    }

    /**
     * 研究台外观：BER 画 TaCZ 弹药工作台（方块本体模型是空壳，见 blockstates）。
     * 未装 TaCZ 时渲染器内部退回原版制图台，不会隐形。
     */
    @Override
    public void registerClientRenderers(ClientRenderRegistrar registrar) {
        ContentHolders.blockEntityType(BatchContentRegistrar.beTypeLocation(TechBlocks.RESEARCH_TABLE))
                .ifPresentOrElse(holder -> registrar.registerBlockEntity(holder, ResearchTableRenderer::new),
                        () -> LogManager.clientWarn(TAG,
                                "research table BE type missing; block entity renderer not registered"));

        // 注册压力转换器方块实体渲染器（仅在 Create 加载时可用）
        if (CreateStressCompat.BLOCK_ENTITY != null) {
            registrar.registerBlockEntity(CreateStressCompat.BLOCK_ENTITY, StressConverterRenderer::new);
            LogManager.clientStartup(TAG, "Registered StressConverterRenderer via ContentPack interface");
        }
    }

    /** 研究台物品图标：builtin/entity 模型 + TaCZ 弹药台的 display transforms（渲染器里兜底）。 */
    @Override
    public void registerClientItemExtensions(ClientItemExtensionRegistrar registrar) {
        ContentHolders.blockItem(TechBlocks.RESEARCH_TABLE).ifPresent(holder ->
                registrar.register(holder.get(), new IClientItemExtensions() {
                    private final ResearchTableItemRenderer renderer = new ResearchTableItemRenderer();

                    @Override
                    public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                        return renderer;
                    }
                }));
    }

    private static void onQuestCompleted(QuestEvents.QuestCompletedEvent event) {
        // 记录已完成任务：quest 条件据此判定（任务实例可能被清理/重建）
        TechService.addCompletedQuest(event.player, event.quest.getDefinition().id());
        if (!QUEST_RESEARCH_LINE) {
            return;
        }
        int points = TechService.questPointReward(event.quest.getDefinition().id());
        if (points > 0) {
            TechService.creditQuestPoints(event.player, points);
        }
    }

    private static void onRightClickResearchTable(PlayerInteractEvent.RightClickBlock event) {
        BlockState state = event.getLevel().getBlockState(event.getPos());
        if (!TechBlocks.isResearchTable(state)) {
            return;
        }
        // 调试棒右键交给原版改状态：这里一旦取消事件，调试棒的 useOn 就轮不到。
        if (DebugStickCompat.isDebugSticking(event.getEntity(), event.getItemStack())) {
            return;
        }
        event.setUseBlock(TriState.FALSE);
        event.setUseItem(TriState.FALSE);
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);

        if (event.getLevel() instanceof ServerLevel level
                && event.getEntity() instanceof ServerPlayer player) {
            TechRequirementEngine.Context context =
                    new TechRequirementEngine.Context(event.getPos(), level.dimension().location());
            TechService.bindTable(player, event.getPos());
            TechService.sync(player, context);
            // 解锁数在服务端读取：客户端的策略表在非侧栏菜单里拿不到服务端升级档。
            int unlockedSlots = PlayerInventoryPolicies.unlockedItemSlots(player);
            player.openMenu(new SimpleMenuProvider(
                            (id, inventory, p) -> new TechTreeMenu(id, inventory, event.getPos(),
                                    unlockedSlots),
                            net.minecraft.network.chat.Component.translatable("tech_tree_pack.ui.title")),
                    buf -> {
                        buf.writeBlockPos(event.getPos());
                        buf.writeVarInt(unlockedSlots);
                    });
        }
    }
}
