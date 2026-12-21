package example.contentpack.devfeature.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import example.contentpack.devfeature.HighlightStore;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * {@code /lt} —— 容器 LootTable 查看/扫描/搜索/传送。
 *
 * <p>{@code /lt}：准星对着容器（箱子/木桶/潜影盒）查看其 LootTable。
 *
 * <p>{@code /lt scan [radius]}：扫描玩家周围已加载区块里的全部容器，按 loot table
 * 分组列出，并用 {@code Registries.LOOT_TABLE} 注册表检查每张表是否真的存在
 * （找不到 = 红色 MISSING，即「写了会生成但游戏里加载不到」的那类问题）。
 *
 * <p>{@code /lt find <pattern> [radius]}：掉落表模糊搜索（不区分大小写）。
 * pattern 用 greedyString 接收（ Brigadier 的 string() 未加引号时不允许 ':' '/'，
 * 会报「输入不合法」），所以 {@code minecraft:chests/stronghold_corridor} 这种整名
 * 可以直接输入；radius 写在 pattern 尾部（空格分隔的数字，如 {@code /lt find taiga 128}）。
 * 匹配规则：不带 {@code :} 时对命名空间或路径任一做子串匹配（taiga_house / minecraft 都能中）；
 * 带 {@code :} 时拆成 [命名空间]:[路径片段] 分别匹配（minecraft:taiga 能中）。
 * 列出注册表里匹配的表 + 已加载区块内引用它们的箱子（扁平编号），命中箱子画橙色高亮。
 *
 * <p>{@code /lt goto [n]}：传送到最近一次高亮的第 n 个箱子（默认 1）——
 * 优先找一格水平的相邻站立位并面向箱子，没有就站箱子上面。
 *
 * <p>扫描按区块枚举 {@link LevelChunk#getBlockEntities()}（O(已加载区块数 × 每块实体数)），
 * 不做半径内逐坐标的 O(r³) 遍历；{@code getChunkNow} 不触发区块加载，未加载区块只计数。
 * radius 向上取整到区块（16 格/区块）。
 *
 * <p>扫描/搜索结果写入 {@link HighlightStore}，客户端 {@code LootHighlightRenderer}
 * 每帧把每个容器画成 1×1×1 线框（scan：红=表缺失/绿=表存在/蓝=手放；find：橙=命中）。
 * 线框被地形遮挡时属于渲染管线默认行为（深度状态不受单批绘制保证），定位靠 goto 传送。
 * 单人存档生效（同 JVM 静态共享）；多人需要网络同步包，暂未做。
 */
public final class LookTableCommand {

    private static final double REACH = 8.0;
    private static final int DEFAULT_SCAN_RADIUS = 64;
    private static final int MAX_POS_PER_GROUP = 8;
    private static final int MAX_GROUPS = 40;

    // 世界高亮颜色（ARGB，alpha=224）：红=表缺失 / 绿=表存在 / 蓝=手放物品 / 橙=find 命中
    private static final int COLOR_MISSING = 0xE0FF4040;
    private static final int COLOR_EXISTS = 0xE040FF40;
    private static final int COLOR_NO_TABLE = 0xE04080FF;
    private static final int COLOR_FIND = 0xE0FFA020;
    private static final int MAX_FIND_TABLES = 25;

    private LookTableCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("lt")
                .requires(source -> source.getEntity() != null)
                .executes(ctx -> look(ctx.getSource()))
                .then(scan())
                .then(find())
                .then(gotoCmd()));
    }

    // ------------------------------------------------------------------
    // /lt —— 单个容器（视线）
    // ------------------------------------------------------------------

    private static int look(CommandSourceStack source) {
        Entity player = source.getEntity();
        if (player == null) {
            source.sendFailure(Component.literal("[lt] 只能由玩家执行"));
            return 0;
        }

        // ---- 视线 raycast ----
        Vec3 eye = player.getEyePosition();
        Vec3 lookVec = player.getViewVector(1.0F);
        BlockHitResult hit = source.getLevel().clip(new ClipContext(
                eye, eye.add(lookVec.scale(REACH)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType() == HitResult.Type.MISS) {
            source.sendFailure(Component.literal(
                    "[lt] 视线 " + (int) REACH + " 格内没有命中方块"));
            return 0;
        }

        // ---- 定位方块 ----
        BlockPos pos = hit.getBlockPos();
        String blockName = BuiltInRegistries.BLOCK
                .getKey(source.getLevel().getBlockState(pos).getBlock()).toString();
        String head = "[" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + "] " + blockName;

        // ---- 方块实体 ----
        BlockEntity blockEntity = source.getLevel().getBlockEntity(pos);
        if (blockEntity == null) {
            source.sendSuccess(() -> Component.literal(head + " — 没有方块实体"), false);
            return 0;
        }
        if (!(blockEntity instanceof RandomizableContainerBlockEntity container)) {
            String beName = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(blockEntity.getType()).toString();
            source.sendSuccess(() -> Component.literal(head + " — " + beName + "，无 LootTable"), false);
            return 0;
        }

        // ---- LootTable ----
        ResourceKey<LootTable> key = container.getLootTable();
        if (key == null) {
            source.sendSuccess(() -> Component.literal(head + " — 无 LootTable（物品是手动放上去的）"), false);
            return 1;
        }
        String tableId = key.location().toString();
        long seed = container.getLootTableSeed();
        source.sendSuccess(() -> Component.literal(head), false);
        source.sendSuccess(() -> Component.literal("  LootTable: " + tableId + " (seed=" + seed + ")"), false);
        return 1;
    }

    // ------------------------------------------------------------------
    // /lt scan [radius] —— 周围容器批量扫描 + 存在性检查
    // ------------------------------------------------------------------

    private static LiteralArgumentBuilder<CommandSourceStack> scan() {
        return Commands.literal("scan")
                .executes(ctx -> scan(ctx.getSource(), DEFAULT_SCAN_RADIUS))
                .then(Commands.argument("radius", IntegerArgumentType.integer(8, 256))
                        .executes(ctx -> scan(ctx.getSource(),
                                IntegerArgumentType.getInteger(ctx, "radius"))));
    }

    private static int scan(CommandSourceStack source, int radius) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("[lt-scan] 只能由玩家执行"));
            return 0;
        }
        ServerLevel level = source.getLevel();

        // 存在性判定用的 loot table 注册表（1.21.1：loot table 走 Registries.LOOT_TABLE，
        // 由 ReloadableServerRegistries 随数据包重载；找不到 = 注册表里没有这个 key）
        Registry<LootTable> lootRegistry = source.getServer().reloadableRegistries().get()
                .registry(Registries.LOOT_TABLE).orElse(null);

        // ---- 按区块扫描（不做 O(r³) 逐坐标遍历）----
        int span = (radius + 15) / 16;
        int cx0 = player.getBlockX() >> 4;
        int cz0 = player.getBlockZ() >> 4;

        Map<ResourceKey<LootTable>, List<BlockPos>> byTable = new LinkedHashMap<>();
        List<BlockPos> noTable = new ArrayList<>();
        Map<BlockPos, Integer> highlights = new LinkedHashMap<>();
        int otherBe = 0;
        int loaded = 0;
        int unloaded = 0;

        for (int cx = cx0 - span; cx <= cx0 + span; cx++) {
            for (int cz = cz0 - span; cz <= cz0 + span; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    unloaded++;
                    continue;
                }
                loaded++;
                for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
                    BlockEntity be = entry.getValue();
                    if (be instanceof RandomizableContainerBlockEntity container) {
                        ResourceKey<LootTable> key = container.getLootTable();
                        if (key == null) {
                            noTable.add(entry.getKey());
                            addHighlight(highlights, entry.getKey(), COLOR_NO_TABLE);
                        } else {
                            byTable.computeIfAbsent(key, k -> new ArrayList<>()).add(entry.getKey());
                            addHighlight(highlights, entry.getKey(),
                                    isMissing(lootRegistry, key) ? COLOR_MISSING : COLOR_EXISTS);
                        }
                    } else {
                        otherBe++;
                    }
                }
            }
        }

        // 世界高亮：写入共享存储，客户端每帧画线框（单人同 JVM 生效）
        HighlightStore.set(level.dimension(), highlights);

        // ---- 输出 ----
        int containers = noTable.size();
        for (List<BlockPos> poss : byTable.values()) {
            containers += poss.size();
        }
        final int totalContainers = containers;
        final int fLoaded = loaded;
        final int fUnloaded = unloaded;
        final int fOtherBe = otherBe;
        source.sendSuccess(() -> Component.literal(String.format(
                "[lt-scan] radius≈%d（区块对齐 ±%d 区块）：区块 %d 已加载 / %d 未加载，容器 %d，其他方块实体 %d",
                radius, span, fLoaded, fUnloaded, totalContainers, fOtherBe)), false);
        if (unloaded > 0) {
            source.sendSuccess(() -> Component.literal(
                    "[lt-scan] §e注意：未加载区块里的箱子扫不到，走近些再扫"), false);
        }

        // MISSING 排前面，其余按数量降序
        List<Map.Entry<ResourceKey<LootTable>, List<BlockPos>>> entries = new ArrayList<>(byTable.entrySet());
        entries.sort((a, b) -> {
            boolean am = isMissing(lootRegistry, a.getKey());
            boolean bm = isMissing(lootRegistry, b.getKey());
            if (am != bm) {
                return am ? -1 : 1;
            }
            return Integer.compare(b.getValue().size(), a.getValue().size());
        });

        int shown = 0;
        for (Map.Entry<ResourceKey<LootTable>, List<BlockPos>> entry : entries) {
            if (shown >= MAX_GROUPS) {
                final int rest = entries.size() - shown;
                source.sendSuccess(() -> Component.literal(
                        "[lt-scan] …… 还有 " + rest + " 张表未列出"), false);
                break;
            }
            shown++;
            List<BlockPos> poss = entry.getValue();
            boolean missing = isMissing(lootRegistry, entry.getKey());
            final String line = String.format("[lt-scan] %s ×%d %s",
                    entry.getKey().location(), poss.size(), missing ? "§c§l(MISSING)§r" : "(exists)")
                    + formatPositions(poss);
            if (missing) {
                source.sendFailure(Component.literal(line));
            } else {
                source.sendSuccess(() -> Component.literal(line), false);
            }
        }

        if (!noTable.isEmpty()) {
            final String line = String.format("[lt-scan] (无 LootTable，手动放物品) ×%d", noTable.size())
                    + formatPositions(noTable);
            source.sendSuccess(() -> Component.literal(line), false);
        }

        final int hlCount = highlights.size();
        source.sendSuccess(() -> Component.literal(String.format(
                "[lt-scan] 世界高亮已更新：%d 个容器线框（红=表缺失 绿=表存在 蓝=手放；重扫刷新）",
                hlCount)), false);

        return containers > 0 ? 1 : 0;
    }

    private static void addHighlight(Map<BlockPos, Integer> map, BlockPos pos, int color) {
        if (map.size() < HighlightStore.MAX_HIGHLIGHTS) {
            map.put(pos, color);
        }
    }

    // ------------------------------------------------------------------
    // /lt find <pattern> [radius] —— 掉落表模糊搜索 + 引用定位 + 高亮
    // ------------------------------------------------------------------

    private static LiteralArgumentBuilder<CommandSourceStack> find() {
        // greedyString：原样接收剩余输入——brigadier 的 string()/word() 未加引号时
        // 只允许 [A-Za-z0-9_-.+]，冒号斜杠都会截断报「输入不合法」（StringReader.isAllowedInUnquotedString）。
        // 代价：radius 没法再作为独立参数，改为从 pattern 尾部解析「空格+数字」。
        return Commands.literal("find")
                .then(Commands.argument("pattern", StringArgumentType.greedyString())
                        .executes(ctx -> {
                            String raw = StringArgumentType.getString(ctx, "pattern").trim();
                            int radius = DEFAULT_SCAN_RADIUS;
                            int ws = raw.lastIndexOf(' ');
                            if (ws > 0) {
                                String tail = raw.substring(ws + 1);
                                boolean allDigits = !tail.isEmpty();
                                for (int i = 0; i < tail.length() && allDigits; i++) {
                                    allDigits = Character.isDigit(tail.charAt(i));
                                }
                                if (allDigits) {
                                    radius = Integer.parseInt(tail);
                                    raw = raw.substring(0, ws).trim();
                                }
                            }
                            if (raw.isEmpty()) {
                                ctx.getSource().sendFailure(Component.literal("[lt-find] 缺少搜索词，例：/lt find taiga_house"));
                                return 0;
                            }
                            radius = Math.max(8, Math.min(256, radius));
                            return find(ctx.getSource(), raw, radius);
                        }));
    }

    private static int find(CommandSourceStack source, String pattern, int radius) {
        // ---- 1. 注册表模糊搜索 ----
        // 带 ':'  → 拆成 [命名空间]:[路径片段] 两段分别子串匹配（minecraft:taiga 这种能中）
        // 不带 ':' → 对命名空间或路径任一做子串匹配（taiga_house / minecraft 都能中）
        Collection<ResourceLocation> all = source.getServer().reloadableRegistries()
                .getKeys(Registries.LOOT_TABLE);
        String needle = pattern.toLowerCase(Locale.ROOT);
        List<String> matched = new ArrayList<>();
        for (ResourceLocation loc : all) {
            if (matches(loc, needle)) {
                matched.add(loc.toString());
            }
        }
        matched.sort(Comparator.naturalOrder());
        if (matched.isEmpty()) {
            final int total = all.size();
            source.sendFailure(Component.literal(String.format(
                    "[lt-find] '%s' 没有匹配到任何掉落表（当前注册表共 %d 张）", pattern, total)));
            return 0;
        }

        Set<String> matchedSet = new HashSet<>(matched);

        // ---- 2. 已加载区块内找引用（同 scan 的区块枚举链路）----
        ServerLevel level = source.getLevel();
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("[lt-find] 只能由玩家执行"));
            return 0;
        }
        int span = (radius + 15) / 16;
        int cx0 = player.getBlockX() >> 4;
        int cz0 = player.getBlockZ() >> 4;

        Map<String, List<BlockPos>> refs = new LinkedHashMap<>();
        int loaded = 0;
        int unloaded = 0;
        for (int cx = cx0 - span; cx <= cx0 + span; cx++) {
            for (int cz = cz0 - span; cz <= cz0 + span; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    unloaded++;
                    continue;
                }
                loaded++;
                for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
                    if (!(entry.getValue() instanceof RandomizableContainerBlockEntity container)) {
                        continue;
                    }
                    ResourceKey<LootTable> key = container.getLootTable();
                    if (key == null) {
                        continue;
                    }
                    String id = key.location().toString();
                    if (matchedSet.contains(id)) {
                        refs.computeIfAbsent(id, k -> new ArrayList<>()).add(entry.getKey());
                    }
                }
            }
        }

        // ---- 3. 输出（扁平编号供 /lt goto）+ 橙色高亮 ----
        Map<BlockPos, Integer> highlights = new LinkedHashMap<>();
        int shown = 0;
        int chestNo = 0;
        StringBuilder tail = new StringBuilder();
        for (String id : matched) {
            if (shown >= MAX_FIND_TABLES) {
                break;
            }
            shown++;
            final int tableNo = shown;
            final String tableId = id;
            List<BlockPos> poss = refs.getOrDefault(id, List.of());
            final int refCount = poss.size();
            source.sendSuccess(() -> Component.literal(String.format(
                    "[lt-find] %d. %s —— 已加载引用 ×%d", tableNo, tableId, refCount)), false);
            for (BlockPos pos : poss) {
                if (chestNo >= HighlightStore.MAX_HIGHLIGHTS) {
                    break;
                }
                chestNo++;
                highlights.put(pos, COLOR_FIND);
                final int no = chestNo;
                tail.append(String.format(" #%d [%d, %d, %d]", no, pos.getX(), pos.getY(), pos.getZ()));
            }
            if (!poss.isEmpty()) {
                final String line = tail.toString();
                tail.setLength(0);
                source.sendSuccess(() -> Component.literal("[lt-find]    " + trimPositions(line)), false);
            }
        }
        if (matched.size() > shown) {
            final int rest = matched.size() - shown;
            source.sendSuccess(() -> Component.literal(
                    "[lt-find] …… 还有 " + rest + " 张匹配表未列出"), false);
        }

        HighlightStore.set(level.dimension(), highlights);
        final int totalChests = chestNo;
        final int fLoaded = loaded;
        final int fUnloaded = unloaded;
        source.sendSuccess(() -> Component.literal(String.format(
                "[lt-find] '%s'：匹配 %d 张表（注册表共 %d 张）；区块 %d 已加载 / %d 未加载；" +
                        "高亮已更新（橙色），/lt goto <编号> 传送（共 %d 个箱子，默认 1）",
                pattern, matched.size(), all.size(), fLoaded, fUnloaded, totalChests)), false);
        return 1;
    }

    /** 位置串截断：最多 8 个 */
    private static String trimPositions(String line) {
        int count = 0;
        int idx = 0;
        while (idx < line.length()) {
            int next = line.indexOf('#', idx);
            if (next < 0) {
                break;
            }
            count++;
            idx = next + 1;
            if (count > MAX_POS_PER_GROUP) {
                return line.substring(0, Math.max(0, next - 1)) + " ……";
            }
        }
        return line;
    }

    // ------------------------------------------------------------------
    // /lt goto [n] —— 传送到最近一次高亮的第 n 个箱子
    // ------------------------------------------------------------------

    private static LiteralArgumentBuilder<CommandSourceStack> gotoCmd() {
        return Commands.literal("goto")
                .executes(ctx -> gotoChest(ctx.getSource(), 1))
                .then(Commands.argument("n", IntegerArgumentType.integer(1, HighlightStore.MAX_HIGHLIGHTS))
                        .executes(ctx -> gotoChest(ctx.getSource(),
                                IntegerArgumentType.getInteger(ctx, "n"))));
    }

    private static int gotoChest(CommandSourceStack source, int n) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("[lt-goto] 只能由玩家执行"));
            return 0;
        }
        ServerLevel level = source.getLevel();
        Map<BlockPos, Integer> map = HighlightStore.get(level.dimension());
        if (map == null || map.isEmpty()) {
            source.sendFailure(Component.literal("[lt-goto] 没有高亮记录——先 /lt find <关键词> 或 /lt scan"));
            return 0;
        }
        int total = map.size();
        if (n > total) {
            source.sendFailure(Component.literal("[lt-goto] 编号越界：当前高亮共 " + total + " 个"));
            return 0;
        }
        BlockPos target = null;
        int i = 0;
        for (BlockPos pos : map.keySet()) {
            i++;
            if (i == n) {
                target = pos;
                break;
            }
        }
        if (target == null) {
            source.sendFailure(Component.literal("[lt-goto] 内部错误：取不到第 " + n + " 个坐标"));
            return 0;
        }

        teleportToChest(player, level, target);
        final BlockPos finalTarget = target;
        source.sendSuccess(() -> Component.literal(String.format(
                "[lt-goto] 已传送到 [%d, %d, %d]（第 %d/%d 个高亮）",
                finalTarget.getX(), finalTarget.getY(), finalTarget.getZ(), n, total)), false);
        return 1;
    }

    /** 传送到箱子旁：优先找一格水平的相邻站立位（面向箱子），没有就站箱子上面 */
    private static void teleportToChest(ServerPlayer player, ServerLevel level, BlockPos chest) {
        for (Direction d : Direction.values()) {
            if (d.getAxis() == Direction.Axis.Y) {
                continue;
            }
            BlockPos stand = chest.relative(d);
            if (isStandable(level, stand)) {
                float yaw = d.getOpposite().toYRot();
                player.teleportTo(level, stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, yaw, 0.0F);
                return;
            }
        }
        player.teleportTo(level, chest.getX() + 0.5, chest.getY() + 1.0, chest.getZ() + 0.5,
                player.getYRot(), 0.0F);
    }

    private static boolean isStandable(ServerLevel level, BlockPos pos) {
        BlockState feet = level.getBlockState(pos);
        BlockState head = level.getBlockState(pos.above());
        BlockPos belowPos = pos.below();
        BlockState below = level.getBlockState(belowPos);
        return feet.getCollisionShape(level, pos).isEmpty()
                && head.getCollisionShape(level, pos.above()).isEmpty()
                && below.isFaceSturdy(level, belowPos, Direction.UP, SupportType.FULL);
    }

    /**
     * 模糊匹配（needle 已小写）：
     * 带 ':' → 命名空间段与路径段分别子串匹配；不带 ':' → 任一字段子串命中即可。
     */
    private static boolean matches(ResourceLocation loc, String needle) {
        int colon = needle.indexOf(':');
        if (colon >= 0) {
            String nsPart = needle.substring(0, colon);
            String pathPart = needle.substring(colon + 1);
            return loc.getNamespace().toLowerCase(Locale.ROOT).contains(nsPart)
                    && loc.getPath().toLowerCase(Locale.ROOT).contains(pathPart);
        }
        return loc.getNamespace().toLowerCase(Locale.ROOT).contains(needle)
                || loc.getPath().toLowerCase(Locale.ROOT).contains(needle);
    }

    private static boolean isMissing(Registry<LootTable> lootRegistry, ResourceKey<LootTable> key) {
        return lootRegistry == null || !lootRegistry.containsKey(key);
    }

    private static String formatPositions(List<BlockPos> poss) {
        StringBuilder sb = new StringBuilder();
        int n = Math.min(poss.size(), MAX_POS_PER_GROUP);
        for (int i = 0; i < n; i++) {
            BlockPos pos = poss.get(i);
            sb.append(" @ [").append(pos.getX()).append(", ").append(pos.getY()).append(", ").append(pos.getZ()).append("]");
        }
        if (poss.size() > n) {
            sb.append(" +").append(poss.size() - n).append(" 处");
        }
        return sb.toString();
    }
}