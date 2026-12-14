package example.contentpack.tech;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * 研究台可移动的自检（开服后跑，不建真实方块）：
 * 整台状态导出/导入/移除的语义 + 物品组件在 ItemStack NBT 里能持久化 + 带状态台子不可堆叠。
 *
 * <p>失败打 {@code FAILURES=n}，{@code scripts/validate-game.ps1} 的数据阶段会直接判失败。
 */
public final class TechTableMoveSelfTest {

    private static final String TAG = "TechTableMoveSelfTest";

    private static int checks;
    private static int failures;

    private TechTableMoveSelfTest() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(TechTableMoveSelfTest::onServerStarted);
    }

    private static void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        ResourceLocation dim = server.overworld().dimension().location();
        TechTableKey from = new TechTableKey(dim, new BlockPos(11, 64, 11));
        TechTableKey to = new TechTableKey(dim, new BlockPos(22, 65, 22));

        TechSavedData data = TechSavedData.load(new CompoundTag(), server.registryAccess());
        data.unlock(from, "node_a");
        data.unlock(from, "node_b");
        data.recordUnlockTime(from, "node_a", 1234L);
        data.addPoints(from, 7);
        data.addManualProgress(from, "node_a", 3, 10);
        data.addAutoProgress(from, "node_a", 2, 10);
        data.recordResearchTime(from, "research_x", 5678L);
        data.setActiveNode(from, "node_a");

        CompoundTag state = data.exportTable(from);
        check("export returns a snapshot", state != null);
        check("export contains unlocked nodes",
                state != null && state.getList("nodes", Tag.TAG_STRING).size() == 2);

        data.removeTable(from);
        check("remove clears old key", !data.hasTable(from));

        data.unlock(to, "stale_node");
        data.importTable(to, state);
        check("import replaces target state", !data.isUnlocked(to, "stale_node"));
        check("import moves unlocked nodes",
                data.isUnlocked(to, "node_a") && data.isUnlocked(to, "node_b"));
        check("import moves unlock time", data.unlockTime(to, "node_a") == 1234L);
        check("import moves points", data.points(to) == 7);
        check("import moves manual progress", data.progress(to, "node_a").manual() == 3);
        check("import moves auto progress", data.progress(to, "node_a").auto() == 2);
        check("import moves research time", data.researchTime(to, "research_x") == 5678L);
        check("import moves active research", "node_a".equals(data.activeNode(to)));
        check("old key stays empty after import", !data.hasTable(from));

        data.importTable(from, null);
        check("importing null clears target key", !data.hasTable(from));

        Item table = BuiltInRegistries.ITEM.get(TechBlocks.RESEARCH_TABLE);
        check("research table item registered", table != Items.AIR);
        if (table != Items.AIR) {
            ItemStack stack = new ItemStack(table);
            stack.set(TechTableComponents.TABLE_STATE, state.copy());
            stack.set(DataComponents.MAX_STACK_SIZE, 1);
            check("stateful table max stack size is 1", stack.getMaxStackSize() == 1);
            CompoundTag itemTag = (CompoundTag) stack.save(server.registryAccess(), new CompoundTag());
            ItemStack restored = ItemStack.parse(server.registryAccess(), itemTag)
                    .orElse(ItemStack.EMPTY);
            check("component survives item NBT round-trip", TechTableComponents.hasState(restored));
            CompoundTag restoredState = restored.get(TechTableComponents.TABLE_STATE);
            check("restored state equals exported state",
                    state != null && state.equals(restoredState));
            check("restored max stack size is 1", restored.getMaxStackSize() == 1);
        }

        // 事件路径：BlockDropsEvent → 掉落物挂组件 + 旧键清掉（空手模拟，不动世界里真实方块）
        if (table != Items.AIR && TechBlocks.researchTable() != null) {
            ServerLevel level = server.overworld();
            TechSavedData live = TechSavedData.get(level);
            TechTableKey dropKey = new TechTableKey(dim, new BlockPos(31, 100, 31));
            live.unlock(dropKey, "drop_node");
            live.setActiveNode(dropKey, "drop_node");
            ItemEntity entity = new ItemEntity(level, 31.5, 100.0, 31.5, new ItemStack(table));
            List<ItemEntity> drops = new ArrayList<>();
            drops.add(entity);
            NeoForge.EVENT_BUS.post(new BlockDropsEvent(level, dropKey.pos(),
                    TechBlocks.researchTable().defaultBlockState(), null, drops, null, ItemStack.EMPTY));
            check("drop event attaches table state", TechTableComponents.hasState(entity.getItem()));
            CompoundTag droppedState = entity.getItem().get(TechTableComponents.TABLE_STATE);
            check("dropped state carries table node", droppedState != null
                    && droppedState.getList("nodes", Tag.TAG_STRING).contains(StringTag.valueOf("drop_node")));
            check("drop event sets max stack size 1", entity.getItem().getMaxStackSize() == 1);
            check("drop event clears old key", !live.hasTable(dropKey));

            TechTableKey placeKey = new TechTableKey(dim, new BlockPos(33, 100, 33));
            live.unlock(placeKey, "stale_node");
            ResearchTableMove.placeState(level, placeKey.pos(), entity.getItem());
            check("placement imports state to new key",
                    live.isUnlocked(placeKey, "drop_node") && !live.isUnlocked(placeKey, "stale_node"));
            check("placement leaves old key empty", !live.hasTable(dropKey));
            live.removeTable(placeKey);
        }
        report();
    }

    private static void check(String what, boolean ok) {
        checks++;
        if (!ok) {
            failures++;
            LogManager.serverError(TAG, "check failed: %s", what);
        }
    }

    private static void report() {
        if (failures == 0) {
            LogManager.serverInfo(TAG,
                    "pack self-test OK: %d checks (export/import/remove, component round-trip)",
                    checks);
        } else {
            LogManager.serverError(TAG, "FAILURES=%d / %d research-table move checks failed",
                    failures, checks);
        }
    }
}
