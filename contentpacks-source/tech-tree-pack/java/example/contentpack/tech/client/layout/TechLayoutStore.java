package example.contentpack.tech.client.layout;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 研究界面布局的读取与热重载。
 *
 * <p>两份文件：
 * <ul>
 *   <li>包 jar 根目录的 {@code ui/layout.json}：随包发布的默认布局；</li>
 *   <li>{@code config/catoxidesbattlerebuild/tech-tree-layout.json}：玩家覆盖，存在就优先。</li>
 * </ul>
 * 覆盖文件按修改时间重读；删掉覆盖文件就回到包内默认。坏文件保留上一份好布局并记 ERROR
 * —— 布局是「改文件即改界面」的入口，手滑的频率比功能本身高。
 *
 * <p>F8 的元素偏移不在这里：那归 hud-layout 包的 {@code ui-layout.json}。本文件只管分栏结构。
 */
public final class TechLayoutStore {

    private static final String TAG = "TechLayout";
    private static final String RESOURCE = "ui/layout.json";
    private static final String CONFIG_FILE = "tech-tree-layout.json";

    private static volatile LayoutNode layout = TechLayoutLoader.defaults();
    private static volatile long stamp = Long.MIN_VALUE;
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private TechLayoutStore() {
    }

    /** 每次取布局都顺手看一眼文件（一次 stat）；变了才重读。 */
    public static LayoutNode current() {
        reloadIfChanged();
        return layout;
    }

    public static synchronized void reloadIfChanged() {
        Path file = configFile();
        long current;
        try {
            current = Files.isRegularFile(file) ? Files.getLastModifiedTime(file).toMillis() : -1L;
        } catch (IOException e) {
            LogManager.clientError(TAG, "无法读取布局文件时间 " + file + ": " + e.getMessage());
            return;
        }
        if (current == stamp) {
            return;
        }
        stamp = current;
        LayoutNode loaded = current < 0 ? loadResource() : loadFile(file);
        if (loaded != null) {
            layout = loaded;
            WARNED.clear();
        }
    }

    /** 求解器的 WARN 汇总口：同一个问题每份布局只记一次，免得每帧刷日志。 */
    public static void warn(String message) {
        if (WARNED.add(message)) {
            LogManager.clientWarn(TAG, "%s", message);
        }
    }

    public static Path configFile() {
        return FMLPaths.CONFIGDIR.get()
                .resolve(CatoxidesBattleRebuildConstants.MODID)
                .resolve(CONFIG_FILE);
    }

    /**
     * 把屏上编辑后的布局写进覆盖文件，并立即当作当前布局（不依赖下一帧的 mtime 重读）。
     *
     * <p>写失败只记 ERROR、内存布局保持原样：宁可不保存，也不要让界面进入「看起来生效了、
     * 重启就丢」的状态。
     */
    public static synchronized void apply(LayoutNode root) {
        Path file = configFile();
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, TechLayoutWriter.toJson(root), StandardCharsets.UTF_8);
            stamp = Files.getLastModifiedTime(file).toMillis();
            layout = root;
            WARNED.clear();
            LogManager.clientInfo(TAG, "已保存布局 %s", file);
        } catch (IOException e) {
            LogManager.clientError(TAG, "写入布局 " + file + " 失败: " + e.getMessage());
        }
    }

    private static @Nullable LayoutNode loadFile(Path file) {
        try {
            JsonElement parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                LogManager.clientError(TAG, "布局 " + file + " 不是 JSON 对象；保留上一份好布局");
                return null;
            }
            return decode(parsed.getAsJsonObject(), file.toString());
        } catch (IOException | RuntimeException e) {
            LogManager.clientError(TAG, "读取布局 " + file + " 失败: " + e.getMessage());
            return null;
        }
    }

    private static @Nullable LayoutNode loadResource() {
        try (InputStream in = TechLayoutStore.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                LogManager.clientWarn(TAG, "缺少包内默认布局 %s，使用内置默认", RESOURCE);
                return null;
            }
            JsonElement parsed = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                LogManager.clientError(TAG, "包内默认布局 " + RESOURCE + " 不是 JSON 对象，使用内置默认");
                return null;
            }
            return decode(parsed.getAsJsonObject(), RESOURCE);
        } catch (IOException | RuntimeException e) {
            LogManager.clientError(TAG, "读取包内默认布局 " + RESOURCE + " 失败: " + e.getMessage());
            return null;
        }
    }

    private static @Nullable LayoutNode decode(JsonObject json, String source) {
        TechLayoutLoader.Result result = TechLayoutLoader.parse(json);
        if (!result.ok()) {
            for (String problem : result.problems()) {
                LogManager.clientError(TAG, "布局 " + source + ": " + problem);
            }
            return null;
        }
        LayoutNode root = result.root();
        LogManager.clientInfo(TAG, "已加载布局 %s", source);
        return root;
    }
}
