package example.contentpack.tech;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 科技树存档（存档级）。
 *
 * <p>进度按<b>研究台</b>存储（{@link TechTableKey} = 维度 + 坐标）：已解锁节点、研究点余额、
 * 解锁时刻（可重置解锁）、研究项上次提交时刻。触发器与已完成任务属于玩家知识而非台子进度，
 * 仍按玩家 UUID 存储。台子被拆下时整台状态可导出写进物品组件、在新坐标导入（{@link #exportTable} /
 * {@link #importTable} / {@link #removeTable}）。
 */
public final class TechSavedData extends SavedData {

    private static final String DATA_NAME = "tech_tree_pack";

    private final Map<TechTableKey, Set<String>> unlocked = new HashMap<>();
    private final Map<TechTableKey, Integer> points = new HashMap<>();
    private final Map<TechTableKey, Map<String, Long>> unlockTimes = new HashMap<>();
    private final Map<TechTableKey, Map<String, Long>> researchTimes = new HashMap<>();
    /** 每个节点自己的研究点进度（自动 / 手动），不与其他节点通用。 */
    private final Map<TechTableKey, Map<String, NodeProgress>> progress = new HashMap<>();
    /** 每张台子当前选中的研究目标（节点 id）；没有进行中的研究时为空。 */
    private final Map<TechTableKey, String> activeNodes = new HashMap<>();

    private final Map<UUID, Set<String>> triggers = new HashMap<>();
    private final Map<UUID, Set<String>> completedQuests = new HashMap<>();

    private TechSavedData() {
    }

    public static TechSavedData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(
                        TechSavedData::new,
                        TechSavedData::load,
                        DataFixTypes.SAVED_DATA_MAP_DATA),
                DATA_NAME);
    }

    // ==================== 已解锁节点 ====================

    public Set<String> unlocked(TechTableKey table) {
        return unlocked.getOrDefault(table, Set.of());
    }

    public boolean isUnlocked(TechTableKey table, String nodeId) {
        return unlocked(table).contains(nodeId);
    }

    public boolean unlock(TechTableKey table, String nodeId) {
        boolean added = unlocked
                .computeIfAbsent(table, key -> new LinkedHashSet<>())
                .add(nodeId);
        if (added) {
            setDirty();
        }
        return added;
    }

    /** 强制回退为未解锁（可重置解锁 / 指令）。 */
    public boolean lock(TechTableKey table, String nodeId) {
        Set<String> set = unlocked.get(table);
        if (set != null && set.remove(nodeId)) {
            if (set.isEmpty()) {
                unlocked.remove(table);
            }
            setDirty();
            return true;
        }
        return false;
    }

    public long unlockTime(TechTableKey table, String nodeId) {
        Map<String, Long> times = unlockTimes.get(table);
        return times == null ? 0L : times.getOrDefault(nodeId, 0L);
    }

    public void recordUnlockTime(TechTableKey table, String nodeId, long millis) {
        unlockTimes.computeIfAbsent(table, key -> new HashMap<>()).put(nodeId, millis);
        setDirty();
    }

    // ==================== 节点研究进度 ====================

    /** 单个节点的研究进度；{@code auto + manual} 即已累计点数。 */
    public record NodeProgress(int auto, int manual) {
        public static final NodeProgress EMPTY = new NodeProgress(0, 0);

        public NodeProgress {
            auto = Math.max(0, auto);
            manual = Math.max(0, manual);
        }

        public int total() {
            return auto + manual;
        }

        public boolean isEmpty() {
            return auto == 0 && manual == 0;
        }
    }

    public NodeProgress progress(TechTableKey table, String nodeId) {
        Map<String, NodeProgress> map = progress.get(table);
        return map == null ? NodeProgress.EMPTY : map.getOrDefault(nodeId, NodeProgress.EMPTY);
    }

    /** 自动研究加点；超出 autoCap 的部分直接丢弃（无溢出）。返回实际入账点数。 */
    public int addAutoProgress(TechTableKey table, String nodeId, int amount, int autoCap) {
        if (amount <= 0) {
            return 0;
        }
        NodeProgress current = progress(table, nodeId);
        int accepted = Math.min(amount, Math.max(0, autoCap - current.auto()));
        if (accepted <= 0) {
            return 0;
        }
        putProgress(table, nodeId, new NodeProgress(current.auto() + accepted, current.manual()));
        return accepted;
    }

    /** 手动提交加点；最多补满 cost，超出部分直接丢弃（无溢出）。返回实际入账点数。 */
    public int addManualProgress(TechTableKey table, String nodeId, int amount, int cost) {
        if (amount <= 0) {
            return 0;
        }
        NodeProgress current = progress(table, nodeId);
        int effective = TechTiers.effectiveCost(cost, current.auto());
        int accepted = Math.min(amount, Math.max(0, effective - current.total()));
        if (accepted <= 0) {
            return 0;
        }
        putProgress(table, nodeId, new NodeProgress(current.auto(), current.manual() + accepted));
        return accepted;
    }

    public void clearProgress(TechTableKey table, String nodeId) {
        Map<String, NodeProgress> map = progress.get(table);
        if (map != null && map.remove(nodeId) != null) {
            if (map.isEmpty()) {
                progress.remove(table);
            }
            setDirty();
        }
    }

    /** 同步用：该台子的全部非零节点进度。 */
    public Map<String, NodeProgress> progressOf(TechTableKey table) {
        return progress.getOrDefault(table, Map.of());
    }

    public String activeNode(TechTableKey table) {
        return activeNodes.getOrDefault(table, "");
    }

    /** 设置当前研究目标；空串表示停止研究。 */
    public void setActiveNode(TechTableKey table, String nodeId) {
        String value = nodeId == null ? "" : nodeId;
        String previous = activeNodes.get(table);
        if (value.isEmpty()) {
            if (previous != null) {
                activeNodes.remove(table);
                setDirty();
            }
            return;
        }
        if (!value.equals(previous)) {
            activeNodes.put(table, value);
            setDirty();
        }
    }

    private void putProgress(TechTableKey table, String nodeId, NodeProgress value) {
        if (value.isEmpty()) {
            return;
        }
        progress.computeIfAbsent(table, key -> new HashMap<>()).put(nodeId, value);
        setDirty();
    }

    // ==================== 科技点（旧版通用余额，仅调试/兼容保留） ====================

    public int points(TechTableKey table) {
        return points.getOrDefault(table, 0);
    }

    public int addPoints(TechTableKey table, int amount) {
        if (amount == 0) {
            return points(table);
        }
        return setPoints(table, Math.max(0, points(table) + amount));
    }

    public int setPoints(TechTableKey table, int value) {
        int updated = Math.max(0, value);
        if (updated == 0) {
            points.remove(table);
        } else {
            points.put(table, updated);
        }
        setDirty();
        return updated;
    }

    /** 扣点；余额不足时不扣并返回 false。 */
    public boolean spendPoints(TechTableKey table, int amount) {
        int current = points(table);
        if (amount <= 0) {
            return true;
        }
        if (current < amount) {
            return false;
        }
        setPoints(table, current - amount);
        return true;
    }

    // ==================== 触发器 / 任务完成（玩家知识） ====================

    public Set<String> triggers(UUID playerId) {
        return triggers.getOrDefault(playerId, Set.of());
    }

    public boolean hasTrigger(UUID playerId, String trigger) {
        return triggers(playerId).contains(trigger);
    }

    public void setTrigger(UUID playerId, String trigger, boolean value) {
        Set<String> set = triggers.computeIfAbsent(playerId, key -> new LinkedHashSet<>());
        boolean changed = value ? set.add(trigger) : set.remove(trigger);
        if (set.isEmpty()) {
            triggers.remove(playerId);
        }
        if (changed) {
            setDirty();
        }
    }

    public Set<String> completedQuests(UUID playerId) {
        return completedQuests.getOrDefault(playerId, Set.of());
    }

    public void addCompletedQuest(UUID playerId, String questId) {
        if (completedQuests.computeIfAbsent(playerId, key -> new LinkedHashSet<>()).add(questId)) {
            setDirty();
        }
    }

    // ==================== 研究项提交时刻 ====================

    public long researchTime(TechTableKey table, String researchId) {
        Map<String, Long> times = researchTimes.get(table);
        return times == null ? 0L : times.getOrDefault(researchId, 0L);
    }

    public void recordResearchTime(TechTableKey table, String researchId, long millis) {
        researchTimes.computeIfAbsent(table, key -> new HashMap<>()).put(researchId, millis);
        setDirty();
    }

    // ==================== 整台状态导出 / 导入 / 移除（物品组件搬台用） ====================

    /** 这张台子有没有任何状态（解锁/点数/时间/进度/当前研究）。 */
    public boolean hasTable(TechTableKey table) {
        return table != null && (!unlocked(table).isEmpty()
                || points(table) != 0
                || !unlockTimes.getOrDefault(table, Map.of()).isEmpty()
                || !researchTimes.getOrDefault(table, Map.of()).isEmpty()
                || !progressOf(table).isEmpty()
                || !activeNode(table).isEmpty());
    }

    /**
     * 导出整张台子的状态（与存档里单条 table 同格式，不含维度/坐标键）。
     * 空台子返回 {@code null}；返回的是独立副本，之后改动台子不会影响它。
     */
    public @Nullable CompoundTag exportTable(TechTableKey table) {
        if (!hasTable(table)) {
            return null;
        }
        CompoundTag state = new CompoundTag();
        writeState(table, state);
        return state;
    }

    /** 把导出的状态写进目标键（目标原有状态全部替换；{@code state == null} 等于清空）。 */
    public void importTable(TechTableKey table, @Nullable CompoundTag state) {
        if (table == null) {
            return;
        }
        removeTable(table);
        if (state != null) {
            readState(table, state);
        }
        setDirty();
    }

    /** 清掉这张台子的全部状态（拆台/空白台子落地时用）。返回是否真的有东西被清掉。 */
    public boolean removeTable(TechTableKey table) {
        if (table == null) {
            return false;
        }
        boolean removed = unlocked.remove(table) != null;
        removed |= points.remove(table) != null;
        removed |= unlockTimes.remove(table) != null;
        removed |= researchTimes.remove(table) != null;
        removed |= progress.remove(table) != null;
        removed |= activeNodes.remove(table) != null;
        if (removed) {
            setDirty();
        }
        return removed;
    }

    // ==================== 序列化 ====================

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag tables = new ListTag();
        Set<TechTableKey> tableKeys = new LinkedHashSet<>(unlocked.keySet());
        tableKeys.addAll(points.keySet());
        tableKeys.addAll(unlockTimes.keySet());
        tableKeys.addAll(researchTimes.keySet());
        tableKeys.addAll(progress.keySet());
        tableKeys.addAll(activeNodes.keySet());
        for (TechTableKey table : tableKeys) {
            if (!hasTable(table)) {
                continue;
            }
            CompoundTag tableTag = writeTableKey(table);
            writeState(table, tableTag);
            tables.add(tableTag);
        }
        tag.put("tables", tables);

        ListTag players = new ListTag();
        Set<UUID> playerIds = new LinkedHashSet<>(triggers.keySet());
        playerIds.addAll(completedQuests.keySet());
        for (UUID playerId : playerIds) {
            CompoundTag playerTag = new CompoundTag();
            playerTag.putUUID("player", playerId);
            if (!triggers(playerId).isEmpty()) {
                playerTag.put("triggers", stringList(triggers(playerId)));
            }
            if (!completedQuests(playerId).isEmpty()) {
                playerTag.put("quests", stringList(completedQuests(playerId)));
            }
            players.add(playerTag);
        }
        tag.put("players", players);
        return tag;
    }

    public static TechSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        TechSavedData data = new TechSavedData();

        ListTag tables = tag.getList("tables", Tag.TAG_COMPOUND);
        for (int i = 0; i < tables.size(); i++) {
            CompoundTag tableTag = tables.getCompound(i);
            TechTableKey table = readTableKey(tableTag);
            if (table == null) {
                continue;
            }
            data.readState(table, tableTag);
        }

        ListTag players = tag.getList("players", Tag.TAG_COMPOUND);
        for (int i = 0; i < players.size(); i++) {
            CompoundTag playerTag = players.getCompound(i);
            UUID playerId = playerTag.getUUID("player");
            Set<String> triggerSet = readStrings(playerTag, "triggers");
            if (!triggerSet.isEmpty()) {
                data.triggers.put(playerId, triggerSet);
            }
            Set<String> questSet = readStrings(playerTag, "quests");
            if (!questSet.isEmpty()) {
                data.completedQuests.put(playerId, questSet);
            }
        }
        return data;
    }

    /** 状态字段（nodes/points/unlock_times/research_times/research_progress/active_research）写入 tag。 */
    private void writeState(TechTableKey table, CompoundTag tag) {
        if (!unlocked(table).isEmpty()) {
            tag.put("nodes", stringList(unlocked(table)));
        }
        if (points(table) != 0) {
            tag.putInt("points", points(table));
        }
        CompoundTag unlockTag = new CompoundTag();
        for (Map.Entry<String, Long> entry : unlockTimes.getOrDefault(table, Map.of()).entrySet()) {
            unlockTag.putLong(entry.getKey(), entry.getValue());
        }
        if (!unlockTag.isEmpty()) {
            tag.put("unlock_times", unlockTag);
        }
        CompoundTag researchTag = new CompoundTag();
        for (Map.Entry<String, Long> entry : researchTimes.getOrDefault(table, Map.of()).entrySet()) {
            researchTag.putLong(entry.getKey(), entry.getValue());
        }
        if (!researchTag.isEmpty()) {
            tag.put("research_times", researchTag);
        }
        CompoundTag progressTag = new CompoundTag();
        for (Map.Entry<String, NodeProgress> entry : progressOf(table).entrySet()) {
            CompoundTag nodeTag = new CompoundTag();
            nodeTag.putInt("auto", entry.getValue().auto());
            nodeTag.putInt("manual", entry.getValue().manual());
            progressTag.put(entry.getKey(), nodeTag);
        }
        if (!progressTag.isEmpty()) {
            tag.put("research_progress", progressTag);
        }
        if (!activeNode(table).isEmpty()) {
            tag.putString("active_research", activeNode(table));
        }
    }

    /** 从 tag 读取状态字段写进 table（不先清旧值；调用方负责清/新建数据）。 */
    private void readState(TechTableKey table, CompoundTag tag) {
        Set<String> nodes = readStrings(tag, "nodes");
        if (!nodes.isEmpty()) {
            unlocked.put(table, nodes);
        }
        int balance = tag.getInt("points");
        if (balance != 0) {
            points.put(table, balance);
        }
        CompoundTag unlockTag = tag.getCompound("unlock_times");
        if (!unlockTag.isEmpty()) {
            Map<String, Long> times = new HashMap<>();
            for (String key : unlockTag.getAllKeys()) {
                times.put(key, unlockTag.getLong(key));
            }
            unlockTimes.put(table, times);
        }
        CompoundTag researchTag = tag.getCompound("research_times");
        if (!researchTag.isEmpty()) {
            Map<String, Long> times = new HashMap<>();
            for (String key : researchTag.getAllKeys()) {
                times.put(key, researchTag.getLong(key));
            }
            researchTimes.put(table, times);
        }
        CompoundTag progressTag = tag.getCompound("research_progress");
        if (!progressTag.isEmpty()) {
            Map<String, NodeProgress> values = new HashMap<>();
            for (String key : progressTag.getAllKeys()) {
                CompoundTag nodeTag = progressTag.getCompound(key);
                values.put(key, new NodeProgress(
                        nodeTag.getInt("auto"), nodeTag.getInt("manual")));
            }
            if (!values.isEmpty()) {
                progress.put(table, values);
            }
        }
        String active = tag.getString("active_research");
        if (!active.isEmpty()) {
            activeNodes.put(table, active);
        }
    }

    private static CompoundTag writeTableKey(TechTableKey table) {
        CompoundTag tag = new CompoundTag();
        tag.putString("dim", table.dimension().toString());
        tag.putInt("x", table.pos().getX());
        tag.putInt("y", table.pos().getY());
        tag.putInt("z", table.pos().getZ());
        return tag;
    }

    private static TechTableKey readTableKey(CompoundTag tag) {
        ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("dim"));
        if (dimension == null) {
            return null;
        }
        return new TechTableKey(dimension,
                new BlockPos(tag.getInt("x"), tag.getInt("y"), tag.getInt("z")));
    }

    private static ListTag stringList(Set<String> values) {
        ListTag list = new ListTag();
        for (String value : values) {
            list.add(StringTag.valueOf(value));
        }
        return list;
    }

    private static Set<String> readStrings(CompoundTag tag, String key) {
        Set<String> out = new LinkedHashSet<>();
        ListTag list = tag.getList(key, Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            out.add(list.getString(i));
        }
        return out;
    }
}
