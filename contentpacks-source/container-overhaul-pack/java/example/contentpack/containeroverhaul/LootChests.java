package example.contentpack.containeroverhaul;

import com.catoxide.catoxidesbattlerebuild.core.container.ICompoundContainerAccess;
import com.catoxide.catoxidesbattlerebuild.core.container.IContainerPolicy;
import com.catoxide.catoxidesbattlerebuild.core.item.StackingNeutralComponents;
import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.Container;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.player.Inventory;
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
 *       取出始终允许（战利品可被取走）。排序 mod 如 IPN 因此能正常整理；</li>
 *   <li><b>木桶 = 完全版奖励箱</b>（2026-12-17 用户定案）：锁规则与奖励箱完全一致——
 *       自动化路径（漏斗/管道）对木桶全拦；GUI 上只有<b>带来源标记</b>的物品能放入
 *       （且放进木桶的瞬间标记即被摘掉，此后放不回奖励箱）；取出始终允许。</li>
 * </ul>
 *
 * <p><b>标记的生死（2026-12-17 语义）</b>：标记在战利品生成时打上，在物品
 * <b>脱离战利品箱生态</b>时摘掉，两个消亡点：① 写进玩家物品栏（core mixin 通知
 * {@link #onItemEnteredPlayerInventory}，菜单/拾取/护甲/副手都经过）；② 写进
 * <b>狭义容器白名单</b>（只有原版箱子 + 木桶）里不是战利品箱的那个
 * （{@link #onItemEnteredWorldContainer}）——堵住「借道普通箱子把战利品洗回来」。
 * 存活状态只有两个：手上/光标上（搬运中）、战利品箱里。漏斗等自动化方块与
 * mod 容器（Create 机械等）不参与判定——不需要知道它们的语义，白名单不认就忽略。
 * 于是：没进过背包、没进过普通箱子的物品可以在战利品箱之间搬来搬去/放回
 * （IPN 在战利品箱生态内整理不受影响）；一旦进过玩家背包或普通箱子，标记消亡，
 * 就永远放不回战利品箱了。旧方案（2026-12-15 v2）标记常驻、拿出来的永远能放回，
 * 结果背包里的旧战利品也能随便塞回去，锁失效——即本次修复的失灵。
 *
 * <p><b>堆叠中性（2026-12-17）</b>：标记组件登记进 core 的
 * {@code StackingNeutralComponents}——「两堆能否合并」的原版谓词
 * （{@code ItemStack#isSameItemSameComponents}，GUI 与掉落物合并的唯一入口）
 * 不再把有无标记视为差异：拿在手上的标记堆可以与无标记的同名堆直接合并。
 * 合并结果最终落在哪，标记的生死仍按上面的规则判（落进背包/普通箱子即摘）。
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
     * 来源标记：「这一物品堆还没进过玩家物品栏，仍属于战利品箱」。
     * 带标记的 stack 才能被放回战利品箱（{@link #permitsBlockedInsertion}）；
     * 不带标记 = 进过背包（或从来就不是战利品）= 拦。
     * 标记随物品持久化并进网络同步（客户端 mayPlace 预测与服务端一致），
     * 同组件才能堆叠合并，来源信息不会在合并中丢失。
     * 进玩家背包时被 {@link #onItemEnteredPlayerInventory} 摘掉。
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
        NeoForge.EVENT_BUS.addListener(LootChests::onPlayerLoggedIn);
    }

    /**
     * 旧存档迁移（2026-12-17 语义变更配套）：旧语义下标记常驻，玩家物品栏里
     * 可能残留着带来源标记的旧堆（世界加载的 {@code Inventory#load} 直写
     * NonNullList、不经 setItem，进包时摘标记的 mixin 钩不到它们）。登录时统一
     * 摘掉，让「进过玩家物品栏的就不带标记」 universally 成立。
     */
    private static void onPlayerLoggedIn(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity().level().isClientSide()) {
            return;
        }
        Inventory inv = event.getEntity().getInventory();
        boolean stripped = false;
        for (ItemStack stack : inv.items) {
            stripped |= stripOrigin(stack);
        }
        for (ItemStack stack : inv.armor) {
            stripped |= stripOrigin(stack);
        }
        for (ItemStack stack : inv.offhand) {
            stripped |= stripOrigin(stack);
        }
        if (stripped) {
            inv.setChanged();
        }
    }

    private static boolean stripOrigin(ItemStack stack) {
        if (!stack.isEmpty() && stack.has(LOOT_ORIGIN.get())) {
            stack.remove(LOOT_ORIGIN.get());
            return true;
        }
        return false;
    }

    @Override
    public boolean blocksInsertion(Container container, int slot, ItemStack stack) {
        // GUI（手动）路径：战利品箱 + 一切木桶（2026-12-17 用户定案「木桶也要插入锁」——
        // 无来源标记的手动物品拒收，与奖励箱同规矩）。木桶里的带标记堆会被放行，
        // 但放进木桶的瞬间标记即被摘掉（onItemEnteredWorldContainer），洗不回来。
        return isLootChest(container) || container instanceof BarrelBlockEntity;
    }

    @Override
    public boolean blocksAutomationInsertion(Container container, int slot, ItemStack stack) {
        // 自动化（漏斗/管道）路径：战利品箱 + 木桶全锁（2026-12-17 用户定案「木桶也要
        // 变成完全版奖励箱」——木桶与奖励箱锁规则完全一致：自动化全拦、GUI 只收带
        // 来源标记的、取出始终允许）。
        return isLootChest(container) || container instanceof BarrelBlockEntity;
    }

    @Override
    public boolean permitsBlockedInsertion(Container container, int slot, ItemStack stack) {
        ensureStackingNeutral();
        // 只放行「从战利品箱里出来的」物品（带来源标记）；背包拿来的新物品仍然拦。
        // 木桶与奖励箱同规矩：带标记的能手动放进去（放进去即摘标记）。
        return (isLootChest(container) || container instanceof BarrelBlockEntity)
                && stack != null && !stack.isEmpty() && stack.has(LOOT_ORIGIN.get());
    }

    /**
     * 把来源标记登记为「堆叠中性」组件（幂等）。懒注册在打标记与消费标记的两条
     * 路径上：任何带标记的堆出现之前必然先走过 {@link #tagLootContents}（服务端），
     * 客户端则在首次对奖励箱做 mayPlace 预测时走过 {@link #permitsBlockedInsertion}
     * ——两侧都赶在带标记的堆被合并判定看到之前完成登记。此时必已进入世界，
     * {@code LOOT_ORIGIN.get()} 不会碰到未绑定的组件类型。
     */
    private static void ensureStackingNeutral() {
        StackingNeutralComponents.register(LOOT_ORIGIN.get());
    }

    @Override
    public void onLootGenerated(Container container) {
        // 本钩子只由随机战利品容器基类触发（core mixin），容器身份无需再查；
        // 来源标记只在战利品箱的插入门槛处被消费，打在其它随机容器上无副作用。
        tagLootContents(container);
    }

    @Override
    public void onItemEnteredPlayerInventory(int slot, ItemStack stack) {
        // 物品写进玩家物品栏（含护甲/副手槽）= 它不再「属于战利品箱」：
        // 摘掉来源标记，此后它（以及由它合并/复制出的堆）放不回战利品箱。
        // 只摘不判容器身份——标记本来就只可能是本策略打的。
        stripOrigin(stack);
    }

    /**
     * 狭义容器白名单（2026-12-17 用户定案：只有原版箱子 + 木桶，就这俩）：
     * 参与「进非战利品箱即摘标记」。潜影盒、漏斗（重写了 setItem，不经基类注入点）、
     * 发射器、mod 容器（Create 机械等）一律不碰——不需要知道它们的语义，
     * instanceof 不认就忽略。（用 instanceof 而非精确类判定：陷阱箱等箱子家族
     * 变体与 mod 继承 ChestBlockEntity 的容器都按「箱子」对待，行为一致。）
     */
    private static boolean isNarrowBox(Container container) {
        return container instanceof ChestBlockEntity
                || container instanceof BarrelBlockEntity;
    }

    @Override
    public void onItemEnteredWorldContainer(Container container, int slot, ItemStack stack) {
        // 写进「不是战利品箱的狭义容器」（原版普通箱子/木桶）= 这件物品已经
        // 离开战利品箱生态：摘掉来源标记，堵住「借道普通箱子把战利品洗回来」
        // （2026-12-17 用户定案：仅限狭义容器且只有箱子+木桶，mod 容器/潜影盒/
        // 自动化不算）。光标/手上的标记、战利品箱里的标记、漏斗等中转容器里的
        // 标记都不受影响。
        if (isNarrowBox(container) && !isLootChest(container)) {
            stripOrigin(stack);
        }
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
        ensureStackingNeutral();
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
