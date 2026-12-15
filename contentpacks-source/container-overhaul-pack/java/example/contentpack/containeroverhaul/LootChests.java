package example.contentpack.containeroverhaul;

import com.catoxide.catoxidesbattlerebuild.core.container.ICompoundContainerAccess;
import com.catoxide.catoxidesbattlerebuild.core.container.IContainerPolicy;
import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.Container;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import javax.annotation.Nullable;
import java.util.function.Supplier;

/**
 * 战利品箱（箱子/木桶）的锁定规则。
 *
 * <p>「战利品箱」= 生成时带 {@code LootTable} 的箱子/木桶。原版在第一次打开时
 * 会把战利品表清空（{@code RandomizableContainer#unpackLootTable}），之后就无法再从
 * 战利品表判断身份；所以玩家右键时给方块实体打一个持久标记，标记随方块实体存档。
 *
 * <p>锁定内容：
 * <ul>
 *   <li>玩家/爆炸不能拆掉；</li>
 *   <li>自动化路径（漏斗/管道）任何物品都不能放入；GUI 上只有<b>带来源标记</b>的
 *       物品能放回（见 {@link #LOOT_ORIGIN}），背包拿来的新物品不能放入；
 *       取出始终允许（战利品可被取走）。排序 mod 如 IPN 因此能正常整理——
 *       「拿出来的能放回去，背包的放不进去」，2026-12-15 起由来源标记法实现，
 *       替代早先的「同类物品豁免」方案；</li>
 * </ul>
 *
 * <p>来源标记的落点：① 战利品生成完毕时（core mixin 通知 {@link #onLootGenerated}）；
 * ② 玩家首次右键既有容器时（旧存档迁移，双箱连另一半一起）。标记是持久 + 网络同步的
 * 数据组件，客户端守卫预测与服务端一致。
 *
 * <p>标记只落在箱子/木桶上；结构里的漏斗/发射器等带战利品表的容器不受影响。
 */
public final class LootChests implements IContainerPolicy {

    public static final IContainerPolicy POLICY = new LootChests();

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, ContainerOverhaulPack.ID);

    public static final DeferredRegister<DataComponentType<?>> COMPONENT_TYPES =
            DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, ContainerOverhaulPack.ID);

    private static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> LOOT_CHEST =
            ATTACHMENTS.register("loot_chest", LootChests::createMarkerType);

    /**
     * 来源标记：「这一物品堆是从战利品箱里出来的」。带标记的 stack 才能被放回
     * 战利品箱（{@link #permitsBlockedInsertion}）；不带标记 = 背包新物品 = 拦。
     * 标记随物品持久化并进网络同步（客户端 mayPlace 预测与服务端一致），
     * 同组件才能堆叠合并，来源信息不会在合并中丢失。
     */
    public static final Supplier<DataComponentType<Boolean>> LOOT_ORIGIN =
            COMPONENT_TYPES.register("loot_chest_origin",
                    () -> new DataComponentType.Builder<Boolean>()
                            .persistent(Codec.BOOL)
                            .networkSynchronized(ByteBufCodecs.BOOL)
                            .build());

    private LootChests() {}

    private static AttachmentType<Boolean> createMarkerType() {
        return AttachmentType.<Boolean>builder(() -> Boolean.FALSE)
                .serialize(Codec.BOOL)
                .sync(ByteBufCodecs.BOOL)
                .build();
    }

    public static void registerRegistries(IEventBus modBus) {
        ATTACHMENTS.register(modBus);
        COMPONENT_TYPES.register(modBus);
    }

    public static void installEventListeners() {
        NeoForge.EVENT_BUS.addListener(LootChests::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(LootChests::onBreak);
        NeoForge.EVENT_BUS.addListener(LootChests::onExplode);
    }

    @Override
    public boolean blocksInsertion(Container container, int slot, ItemStack stack) {
        return isLootChest(container);
    }

    @Override
    public boolean permitsBlockedInsertion(Container container, int slot, ItemStack stack) {
        // 只放行「从战利品箱里出来的」物品（带来源标记）；背包拿来的新物品仍然拦。
        return isLootChest(container)
                && stack != null && !stack.isEmpty() && stack.has(LOOT_ORIGIN.get());
    }

    @Override
    public void onLootGenerated(Container container) {
        // 本钩子只由随机战利品容器基类触发（core mixin），容器身份无需再查；
        // 来源标记只在战利品箱的插入门槛处被消费，打在其它随机容器上无副作用。
        tagLootContents(container);
    }

    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Level level = event.getLevel();
        if (level.isClientSide) {
            return;
        }
        BlockPos pos = event.getPos();
        BlockEntity be = level.getBlockEntity(pos);
        markIfStillLootChest(be);
        // 旧存档迁移：容器里已有的物品（标记组件引入前生成的、或数据包直写的）
        // 在首次打开时补上来源标记，之后排序 mod 才能把它们搬回去。双箱连另一半。
        if (isLootChestBlock(be)) {
            // isLootChestBlock 已保证是 Chest/Barrel 方块实体（都实现 Container）
            tagLootContents((Container) be);
            if (be instanceof ChestBlockEntity) {
                tagAdjacentLootChests(level, pos);
            }
        }
    }

    private static void onBreak(BlockEvent.BreakEvent event) {
        if (isLootChestBlock(event.getLevel().getBlockEntity(event.getPos()))) {
            event.setCanceled(true);
        }
    }

    private static void onExplode(ExplosionEvent.Detonate event) {
        event.getAffectedBlocks().removeIf(pos -> isLootChestBlock(event.getLevel().getBlockEntity(pos)));
    }

    private static void markIfStillLootChest(@Nullable BlockEntity be) {
        if (!isLootChestBlock(be)) {
            return;
        }
        if (((RandomizableContainer) be).getLootTable() == null) {
            return;
        }
        be.setData(LOOT_CHEST.get(), Boolean.TRUE);
        be.setChanged();
    }

    /** 给容器内所有非空物品补来源标记（双箱两半都要覆盖时由调用方分别传入）。 */
    private static void tagLootContents(Container container) {
        if (container instanceof ICompoundContainerAccess compound) {
            tagLootContents(compound.catoxides$firstHalf());
            tagLootContents(compound.catoxides$secondHalf());
            return;
        }
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (!stack.isEmpty() && !stack.has(LOOT_ORIGIN.get())) {
                stack.set(LOOT_ORIGIN.get(), Boolean.TRUE);
                container.setItem(i, stack);
            }
        }
    }

    /**
     * 把被打开箱子四周（水平四向）相邻的战利品箱也打上标记。
     *
     * <p>双箱的菜单是两半的复合容器，但右键事件只报被点的那一半；另一半的物品
     * 不补标记的话，排序 mod 把它们搬回去会被拦。这里不做「是否同一对」的精确判定
     * （{@code ChestBlock.HALF} 属性在本版本不可直接引用）——相邻的战利品箱内容
     * 本来就是战利品，多打标记无副作用；非战利品箱由 isLootChestBlock 挡住。
     */
    private static void tagAdjacentLootChests(Level level, BlockPos pos) {
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockEntity other = level.getBlockEntity(pos.relative(direction));
            if (isLootChestBlock(other)) {
                tagLootContents((Container) other);
            }
        }
    }

    private static boolean isLootChest(@Nullable Container container) {
        if (container instanceof ICompoundContainerAccess compound) {
            return isLootChestContainer(compound.catoxides$firstHalf())
                    || isLootChestContainer(compound.catoxides$secondHalf());
        }
        return isLootChestContainer(container);
    }

    private static boolean isLootChestContainer(@Nullable Container container) {
        return container instanceof BlockEntity be && isLootChestBlock(be);
    }

    private static boolean isLootChestBlock(@Nullable BlockEntity be) {
        if (!(be instanceof ChestBlockEntity) && !(be instanceof BarrelBlockEntity)) {
            return false;
        }
        if (Boolean.TRUE.equals(be.getExistingDataOrNull(LOOT_CHEST.get()))) {
            return true;
        }
        return be instanceof RandomizableContainer randomizable && randomizable.getLootTable() != null;
    }
}
