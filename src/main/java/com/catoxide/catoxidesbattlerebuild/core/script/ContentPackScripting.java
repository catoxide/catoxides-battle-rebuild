package com.catoxide.catoxidesbattlerebuild.core.script;

import com.catoxide.catoxidesbattlerebuild.core.contentpack.ContentPackRegistry;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 临时脚本运行时（Rhino）的门与调度 —— <b>2026-12-01 临时决议，正式运行时未定</b>。
 *
 * <p>规则正本：{@code design/SCRIPTING_RUNTIME.md}（S1–S6）。要点：
 * <ul>
 *   <li>只有「临时包」（sagittarius 等）可以用 {@code scripts/**.js} 做<b>部分</b>实现；
 *       永久机制仍按 F1–F4 写 Java / 包；</li>
 *   <li>脚本在包的 {@code register()} <b>之前</b>跑（见 {@code ContentPackLoader#executeAllRegistries}），
 *       所以脚本只能注册「加载期规则」（当前是 {@link ScriptApi} 的白名单 API）；</li>
 *   <li>Rhino 不在 classpath 时脚本静默跳过；包用 {@link #ran(String)} 决定是否走 native 兜底；</li>
 *   <li>脚本抛错 = 该包的 register 不会执行 → 走既有的隔离链（响亮，不半初始化）。</li>
 * </ul>
 *
 * <p>为什么用 {@code Class.forName} 而不是 {@code ModList.isLoaded("rhino")}：dev 下
 * Rhino 是 Gradle 的 localRuntime 依赖，classpath 上有类、但不一定被 FML 的 mod 发现器
 * 当成 mod；脚本只需要类。生产环境由 `neoforge.mods.toml` 的 optional `rhino` 依赖声明。
 */
public final class ContentPackScripting {

    private static final String TAG = "PackScript";
    private static final String RHINO_CONTEXT = "dev.latvian.mods.rhino.Context";

    /** 已成功跑过脚本的包 id（= ContentPack#getId()）。 */
    private static final Set<String> RAN = ConcurrentHashMap.newKeySet();

    private static volatile Boolean available;

    private ContentPackScripting() {
    }

    /** Rhino 的类是否在 classpath 上。 */
    public static boolean available() {
        Boolean cached = available;
        if (cached == null) {
            try {
                Class.forName(RHINO_CONTEXT);
                cached = Boolean.TRUE;
            } catch (ClassNotFoundException | LinkageError e) {
                cached = Boolean.FALSE;
            }
            available = cached;
        }
        return cached;
    }

    /** 本包的脚本是否至少跑成了一个（包在 register() 里用它决定要不要走 native 兜底）。 */
    public static boolean ran(String packId) {
        return RAN.contains(packId);
    }

    /**
     * 在 {@code pack.register(context)} 之前执行该包 jar 根 {@code scripts/**.js}。
     *
     * @return true = 至少执行了一个脚本（失败会抛，由 ContentPackLoader 隔离该包）
     */
    public static boolean runFor(ContentPackRegistry.LoadedPack loaded) {
        if (!available()) {
            return false;
        }
        boolean ran = RhinoScriptRunner.run(loaded.id(), loaded.jarFile());
        if (ran) {
            RAN.add(loaded.id());
            LogManager.serverInfo(TAG, "Pack '%s': script phase done (Rhino)", loaded.id());
        }
        return ran;
    }
}
