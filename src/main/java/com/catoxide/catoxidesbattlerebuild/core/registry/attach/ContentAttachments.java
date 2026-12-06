package com.catoxide.catoxidesbattlerebuild.core.registry.attach;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * attach 类型注册表（core ↔ 包的开放接口）。
 *
 * <p>三件套：
 * <ol>
 *   <li><b>声明</b>：包在 jar 根放 {@code attachments.json}（{@code {"coh:probe": {"description": "..."}}}），
 *       core 在包注册阶段读取（{@link #declare}）；这是"明码声明"的来源。</li>
 *   <li><b>工厂</b>：包代码 {@link #register(ResourceLocation, BlockAttachment)}。</li>
 *   <li><b>校验</b>：{@link #validate()} 双向检查声明↔工厂；{@link #selfTest()} 用 dummy 上下文
 *       实例化每个工厂，把"构造期就炸"提前到启动阶段。</li>
 * </ol>
 *
 * <p>失败语义：构建期由 contentpack.gradle 校验（硬失败）；运行期这里只产出 problems 清单（ERROR 日志），
 * 不炸游戏；自检失败的 type 会被移出注册表，用到它的方块退回默认方块并记 problem。
 */
public final class ContentAttachments {

    private static final Map<ResourceLocation, BlockAttachment> REGISTRY = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, String> DECLARED = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, String> REQUIRED_MOD = new ConcurrentHashMap<>();

    private ContentAttachments() {
    }

    /** 包侧注册入口。重复 type 以先注册者为准。 */
    public static void register(ResourceLocation type, BlockAttachment factory) {
        if (type == null || factory == null) {
            return;
        }
        REGISTRY.putIfAbsent(type, factory);
    }

    /** 便捷重载：字符串写错时静默忽略（调用方应只写合法 id）。 */
    public static void register(String type, BlockAttachment factory) {
        ResourceLocation id = type == null ? null : ResourceLocation.tryParse(type);
        if (id != null) {
            register(id, factory);
        }
    }

    /** 由 core 读取包 jar 里的 attachments.json 时调用（附描述，用于日志/CPE）。 */
    public static void declare(ResourceLocation type, String description) {
        declare(type, description, null);
    }

    /**
     * 同 {@link #declare(ResourceLocation, String)}，额外记录"需要哪个外部 mod"。
     * 缺失该 mod 时 attach 工厂不会注册，数据引用会得到带 mod 名的 problem。
     */
    public static void declare(ResourceLocation type, String description, String requiredMod) {
        if (type == null) {
            return;
        }
        DECLARED.putIfAbsent(type, description == null ? "" : description);
        if (requiredMod != null && !requiredMod.isEmpty()) {
            REQUIRED_MOD.putIfAbsent(type, requiredMod);
        }
    }

    /** 该 attach 需要的外部 mod（没有则 empty）。 */
    public static Optional<String> requiredMod(ResourceLocation type) {
        return type == null ? Optional.empty() : Optional.ofNullable(REQUIRED_MOD.get(type));
    }

    public static Optional<BlockAttachment> find(ResourceLocation type) {
        return type == null ? Optional.empty() : Optional.ofNullable(REGISTRY.get(type));
    }

    public static boolean isRegistered(ResourceLocation type) {
        return type != null && REGISTRY.containsKey(type);
    }

    public static Set<ResourceLocation> types() {
        return Set.copyOf(REGISTRY.keySet());
    }

    public static Set<ResourceLocation> declaredTypes() {
        return Set.copyOf(DECLARED.keySet());
    }

    /**
     * 双向漂移检查：代码注册了但清单没有 / 清单有但代码没注册。
     * 返回 problems（空 = 一致），由加载器以 ERROR 记录，不中断加载。
     */
    public static List<String> validate() {
        List<String> problems = new ArrayList<>();
        for (ResourceLocation type : REGISTRY.keySet()) {
            if (!DECLARED.containsKey(type)) {
                problems.add("attach '" + type + "' 有工厂但 attachments.json 未声明");
            }
        }
        for (ResourceLocation type : DECLARED.keySet()) {
            if (!REGISTRY.containsKey(type)) {
                problems.add("attach '" + type + "' 在 attachments.json 声明了但没有工厂");
            }
        }
        return problems;
    }

    /**
     * 构造期自检：用 dummy Properties/AttachmentContext 跑一遍每个工厂。
     * 失败的 type 从注册表移除（后续方块会按"未知 attach"退回默认方块并记 problem），
     * 避免等到第一次右键才炸。
     */
    public static List<String> selfTest() {
        List<String> problems = new ArrayList<>();
        for (Map.Entry<ResourceLocation, BlockAttachment> entry : REGISTRY.entrySet()) {
            ResourceLocation type = entry.getKey();
            try {
                AttachmentContext ctx = new AttachmentContext(
                        ResourceLocation.fromNamespaceAndPath("cpe", "selftest"),
                        null, "cpe", Map.of(), List.of(), Map.of(), null);
                entry.getValue().create(BlockBehaviour.Properties.of(), ctx);
            } catch (Throwable t) {
                if (t instanceof VirtualMachineError vme) {
                    throw vme;
                }
                problems.add("attach '" + type + "' 自检失败（构造即抛）: " + t);
                REGISTRY.remove(type);
            }
        }
        return problems;
    }

    /** 仅测试/重载用。 */
    public static void clear() {
        REGISTRY.clear();
        DECLARED.clear();
    }
}
