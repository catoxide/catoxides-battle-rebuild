package com.catoxide.catoxidesbattlerebuild.core.integration;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 外部 mod 适配器注册表。
 *
 * <p>激活时机：所有内容包的 {@code register()} 跑完之后、延迟数据扫描之前
 * （见 {@code ContentPackLoader#executeAllRegistries}）。这样：
 * <ul>
 *   <li>适配器注册的 attach 类型在数据扫描时一定已经存在；</li>
 *   <li>目标 mod 缺席时适配器整体跳过，引用它的数据会得到"未知 attach + 需要 mod"的明确 problem。</li>
 * </ul>
 */
public final class ModAdapters {

    private static final List<ModAdapter> ADAPTERS = new CopyOnWriteArrayList<>();
    private static final List<String> SKIPPED = new CopyOnWriteArrayList<>();

    private ModAdapters() {
    }

    /** 包/核心在 register() 阶段登记适配器。 */
    public static void register(ModAdapter adapter) {
        if (adapter != null) {
            ADAPTERS.add(adapter);
        }
    }

    /** 由加载器在阶段 1 之后调用；返回实际激活的适配器数量。 */
    public static int activateAll() {
        int active = 0;
        for (ModAdapter adapter : ADAPTERS) {
            if (!present(adapter)) {
                SKIPPED.add(adapter.modId());
                LogManager.serverInfo("ModAdapters",
                        "  Adapter '%s' skipped（mod 未安装%s）", adapter.modId(),
                        adapter.versionRange().isEmpty() ? "" : "，期望 " + adapter.versionRange());
                continue;
            }
            try {
                adapter.registerAttachments();
                active++;
                LogManager.serverInfo("ModAdapters", "  Adapter '%s' activated", adapter.modId());
            } catch (Throwable t) {
                if (t instanceof VirtualMachineError vme) {
                    throw vme;
                }
                LogManager.serverError("ModAdapters",
                        String.format("Adapter '%s' 激活失败: %s", adapter.modId(), t), t);
            }
        }
        return active;
    }

    /** 目标 mod 是否存在：探针类优先，{@code ModList} 兜底（dev 下 ModList 不可靠）。 */
    public static boolean present(ModAdapter adapter) {
        String probe = adapter.probeClass();
        if (probe != null && !probe.isEmpty()) {
            try {
                Class.forName(probe, false, ModAdapters.class.getClassLoader());
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }
        try {
            return net.neoforged.fml.ModList.get().isLoaded(adapter.modId());
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 已跳过的 modid（日志/CPE 诊断用）。 */
    public static List<String> skipped() {
        return List.copyOf(SKIPPED);
    }

    /** 已登记的适配器（诊断用）。 */
    public static List<ModAdapter> all() {
        return List.copyOf(ADAPTERS);
    }

    /** 仅测试/重载用。 */
    public static void clear() {
        ADAPTERS.clear();
        SKIPPED.clear();
    }
}
