package example.contentpack.tech.compat;

import com.catoxide.catoxidesbattlerebuild.core.contentpack.ContentPackContext;
import com.catoxide.catoxidesbattlerebuild.core.registry.ContentHolders;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import com.mojang.serialization.MapCodec;
import net.minecraft.Util;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Create 6.0 可选联动的唯一接触点：注册「应力 → 研究点」转换机 + 配套轴方块。
 * <p>本包其它类不 import 任何 Create 类；{@link example.contentpack.tech.TechTreePack} 只在
 * {@code ModList.get().isLoaded("create")} 为真时首次引用本类（软依赖三件套，
 * 见 {@code design/PACK_DEPS_AND_LINKAGE.md} §4）。Create 缺席 ⇒ 本类不加载。
 * <p>注册命名空间固定为 {@code tech_tree_pack}（不是 {@code context.getModId()}），
 * 以便方块/物品/模型/语言的资源路径落在本包自己的 assets 下。
 */
public final class CreateStressCompat {

    private static final String TAG = "TechTreeCreate";
    private static final String NAMESPACE = "tech_tree_pack";
    public static final String BLOCK_PATH = "stress_converter";
    public static final String SHAFT_BLOCK_PATH = "stress_converter_shaft";

    private static DeferredRegister<Block> BLOCKS;
    private static DeferredRegister<Item> ITEMS;
    private static DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES;

    public static DeferredHolder<Block, StressConverterBlock> BLOCK;
    public static DeferredHolder<Item, Item> ITEM;
    public static DeferredHolder<BlockEntityType<?>, BlockEntityType<StressConverterBlockEntity>> BLOCK_ENTITY;
    public static DeferredHolder<Block, Block> SHAFT_BLOCK;

    private CreateStressCompat() {
    }

    /** 只在 Create 已加载时调用；重复调用无副作用（注册器已存在则跳过）。 */
    public static void register(ContentPackContext context) {
        if (BLOCK != null) {
            return;
        }
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(NAMESPACE, BLOCK_PATH);

        BLOCKS = DeferredRegister.create(Registries.BLOCK, NAMESPACE);
        ITEMS = DeferredRegister.create(Registries.ITEM, NAMESPACE);
        BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, NAMESPACE);

        BLOCK = BLOCKS.register(BLOCK_PATH, () -> new StressConverterBlock(
                BlockBehaviour.Properties.of()
                        .mapColor(MapColor.TERRACOTTA_ORANGE)
                        .strength(3.0F, 6.0F)
                        .requiresCorrectToolForDrops()
                        .noOcclusion()
                        .sound(SoundType.METAL)));

        // 注册轴方块（仅渲染用，无方块实体，无物品形态）。
        // 用 HORIZONTAL_FACING 与转换器一一对应：轴从输出面背面接入，四个朝向各需不同的
        // 模型摆放（axis 属性表达不了「哪一端在外」）。
        SHAFT_BLOCK = BLOCKS.register(SHAFT_BLOCK_PATH, () -> new ShaftCarrier(
                BlockBehaviour.Properties.of()
                        .mapColor(MapColor.METAL)
                        .strength(5.0F, 6.0F)
                        .noOcclusion()
                        .sound(SoundType.METAL)
                        // 仅作为渲染模型载体：不掉落、不可采集、无碰撞箱（由主方块处理碰撞）
                        .noCollission()
                        .requiresCorrectToolForDrops()
                        .instabreak()
                        .noLootTable()));

        ITEM = ITEMS.register(BLOCK_PATH, () -> new BlockItem(BLOCK.get(), new Item.Properties()));

        BLOCK_ENTITY = BLOCK_ENTITIES.register(BLOCK_PATH, () -> BlockEntityType.Builder
                .of(StressConverterBlockEntity::new, BLOCK.get())
                .build(Util.fetchChoiceType(References.BLOCK_ENTITY, BLOCK_PATH)));

        BLOCKS.register(context.getModEventBus());
        ITEMS.register(context.getModEventBus());
        BLOCK_ENTITIES.register(context.getModEventBus());

        // 转换器界面（打开/快照请求）只在 Create 在场时注册
        StressConverterNetwork.register(context.getModEventBus());

        // 放进本包的创造栏（批量注册按 pack id 生成：tech_tree_pack:pack_tech_tree_pack）
        ResourceLocation packTabId = ResourceLocation.fromNamespaceAndPath(
                NAMESPACE, "pack_" + context.currentPackId().toLowerCase());
        context.getModEventBus().addListener((BuildCreativeModeTabContentsEvent event) -> {
            boolean inPackTab = ContentHolders.creativeTab(packTabId)
                    .map(tab -> tab.getKey().equals(event.getTabKey()))
                    .orElse(false);
            if (inPackTab) {
                event.accept(ITEM.get());
            }
        });

        LogManager.serverInfo(TAG, "Create detected: registered stress converter + shaft at %s", id);
    }

    /**
     * 获取用于渲染的轴方块状态：朝向与转换器一致，blockstate 变体据此把轴摆到背面。
     * <p>仅在 Create 已加载且注册完成后可用。
     */
    public static BlockState getShaftStateForRender(BlockState converterState) {
        if (SHAFT_BLOCK == null) {
            return converterState; // 回退（不应发生）
        }
        return SHAFT_BLOCK.get().defaultBlockState()
                .setValue(StressConverterBlock.HORIZONTAL_FACING,
                        converterState.getValue(StressConverterBlock.HORIZONTAL_FACING));
    }

    /** 轴模型载体：只参与模型查找，永不放入世界。 */
    private static final class ShaftCarrier extends HorizontalDirectionalBlock {
        private static final MapCodec<ShaftCarrier> CODEC = simpleCodec(ShaftCarrier::new);

        private ShaftCarrier(Properties properties) {
            super(properties);
        }

        @Override
        protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
            return CODEC;
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }
    }
}
