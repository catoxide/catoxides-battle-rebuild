package example.contentpack.tech;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 研究台可移动：拆台时把整台状态写进掉落的物品组件并清掉旧坐标，放下时把组件里的状态导入新坐标。
 *
 * <p>规则：
 * <ul>
 *   <li>生存模式拆台：{@link BlockDropsEvent} 里把 {@link TechSavedData#exportTable} 的快照挂到
 *       掉落的 {@code tech_tree_pack:research_table} 上，然后 {@link TechSavedData#removeTable} 清旧键；
 *       物品带状态时 {@code max_stack_size = 1}（防两张相同台子叠放复制进度）。</li>
 *   <li>创造模式拆台没有掉落物：{@link BlockEvent.BreakEvent} 里直接丢掉旧坐标的状态。</li>
 *   <li>放下：{@link BlockEvent.EntityPlaceEvent} 里先清掉新坐标的残留数据（空白台子不继承），
 *       再从玩家手里的物品组件导入状态。</li>
 *   <li>台子被搬走/清掉时，同时解除玩家对旧坐标的绑定（{@link TechService#forgetTable}）。</li>
 * </ul>
 *
 * <p>爆炸等不走 {@code Block.dropResources} 的破坏不会触发 {@link BlockDropsEvent}：物品若掉落会是
 * 空白台子，旧坐标残留数据也只在原坐标复活/放下空白台子时被清掉，不会再被继承。
 */
public final class ResearchTableMove {

    private static final String TAG = "ResearchTableMove";
    /** 玩家最近一次右键的交互手，用于放置事件里确定是哪只手的台子。 */
    private static final Map<UUID, InteractionHand> LAST_HAND = new HashMap<>();

    private ResearchTableMove() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(ResearchTableMove::onRightClick);
        NeoForge.EVENT_BUS.addListener(ResearchTableMove::onBreak);
        NeoForge.EVENT_BUS.addListener(ResearchTableMove::onDrops);
        NeoForge.EVENT_BUS.addListener(ResearchTableMove::onPlace);
        NeoForge.EVENT_BUS.addListener(ResearchTableMove::onLogout);
    }

    private static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel() instanceof ServerLevel && event.getEntity() != null) {
            LAST_HAND.put(event.getEntity().getUUID(), event.getHand());
        }
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        LAST_HAND.remove(event.getEntity().getUUID());
    }

    private static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (event.isCanceled() || !TechBlocks.isResearchTable(event.getState())) {
            return;
        }
        // 创造模式拆台没有掉落物：进度不进物品，直接随旧坐标清掉。
        if (event.getPlayer().isCreative()) {
            discard(level, event.getPos());
        }
    }

    private static void onDrops(BlockDropsEvent event) {
        ServerLevel level = event.getLevel();
        if (!TechBlocks.isResearchTable(event.getState())) {
            return;
        }
        TechSavedData data = TechSavedData.get(level.getServer().overworld());
        TechTableKey key = TechTableKey.of(level, event.getPos());
        CompoundTag state = data.exportTable(key);
        if (state != null) {
            attachToDrop(level, event.getDrops(), state, event.getPos());
        }
        data.removeTable(key);
        TechService.forgetTable(key);
    }

    private static void attachToDrop(ServerLevel level, List<ItemEntity> drops, CompoundTag state,
                                     BlockPos pos) {
        Item tableItem = researchTableItem();
        if (tableItem == null) {
            return;
        }
        for (ItemEntity drop : drops) {
            ItemStack stack = drop.getItem();
            if (stack.isEmpty() || !stack.is(tableItem)) {
                continue;
            }
            ItemStack stateful = stack.copyWithCount(1);
            stateful.set(TechTableComponents.TABLE_STATE, state.copy());
            stateful.set(DataComponents.MAX_STACK_SIZE, 1);
            if (stack.getCount() <= 1) {
                drop.setItem(stateful);
            } else {
                // 防御：loot 表/其它 mod 让一次掉多张时，只有一张带状态，其余保持空白。
                ItemStack rest = stack.copyWithCount(stack.getCount() - 1);
                drop.setItem(rest);
                ItemEntity extra = new ItemEntity(level, drop.getX(), drop.getY(), drop.getZ(), stateful);
                level.addFreshEntity(extra);
            }
            return;
        }
        LogManager.serverWarn(TAG,
                "research table broken at %s dropped no table item; state discarded", pos.toShortString());
    }

    private static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!TechBlocks.isResearchTable(event.getPlacedBlock())) {
            return;
        }
        placeState(level, event.getPos(), placedStack(event.getEntity()));
    }

    /**
     * 把一张研究台放到 {@code pos} 时的状态恢复：先清掉目标坐标可能残留的旧数据（空白台子
     * 落地永远是新的，不继承旧坐标进度），再从物品组件导入状态。包内自检也直接调这里。
     */
    static void placeState(ServerLevel level, BlockPos pos, @Nullable ItemStack stack) {
        TechSavedData data = TechSavedData.get(level.getServer().overworld());
        TechTableKey key = TechTableKey.of(level, pos);
        data.removeTable(key);
        TechService.forgetTable(key);
        if (stack != null && TechTableComponents.hasState(stack)) {
            CompoundTag state = stack.get(TechTableComponents.TABLE_STATE);
            if (state != null) {
                data.importTable(key, state.copy());
                LogManager.serverInfo(TAG, "research table moved to %s (state imported)",
                        pos.toShortString());
            }
        }
    }

    private static void discard(ServerLevel level, BlockPos pos) {
        TechSavedData data = TechSavedData.get(level.getServer().overworld());
        TechTableKey key = TechTableKey.of(level, pos);
        data.removeTable(key);
        TechService.forgetTable(key);
    }

    /** 放置事件里取玩家手里正在放的台子物品（优先最近一次右键的交互手）。 */
    private static @Nullable ItemStack placedStack(@Nullable Entity entity) {
        if (!(entity instanceof Player player)) {
            return null;
        }
        Item tableItem = researchTableItem();
        if (tableItem == null) {
            return null;
        }
        InteractionHand recorded = LAST_HAND.remove(player.getUUID());
        if (recorded != null) {
            ItemStack stack = player.getItemInHand(recorded);
            if (stack.is(tableItem)) {
                return stack;
            }
        }
        InteractionHand main = InteractionHand.MAIN_HAND;
        ItemStack mainStack = player.getItemInHand(main);
        if (mainStack.is(tableItem) && TechTableComponents.hasState(mainStack)) {
            return mainStack;
        }
        ItemStack offStack = player.getItemInHand(InteractionHand.OFF_HAND);
        if (offStack.is(tableItem) && TechTableComponents.hasState(offStack)) {
            return offStack;
        }
        if (mainStack.is(tableItem)) {
            return mainStack;
        }
        return offStack.is(tableItem) ? offStack : null;
    }

    private static @Nullable Item researchTableItem() {
        Item item = BuiltInRegistries.ITEM.get(TechBlocks.RESEARCH_TABLE);
        return item == net.minecraft.world.item.Items.AIR ? null : item;
    }
}
