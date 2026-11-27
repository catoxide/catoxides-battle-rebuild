package example.contentpack.gunsmith.data;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.tacz.guns.api.item.attachment.AttachmentType;
import net.minecraft.resources.ResourceLocation;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * 枪械图纸数据：索引 + 部件树 + 2D 布局，全部从包 jar 读取。
 *
 * <p>索引在启动时校验一次（validate 脚本按 ERROR 标记抓问题）；树/布局按 gunId 懒加载并缓存。
 * 手写树只给少数枪（带专属贴图/挂点）；其余枪按组合表自动合成部件树，
 * 布局统一落到 {@code layouts/default.json} —— 所以索引里的每把枪都有完整对应。
 * 数据坏了不阻止开屏：调用方拿不到树/布局时走降级界面。
 */
public final class GunsmithData {

    private static final String TAG = "GunsmithData";
    private static final String INDEX_PATH = "gunsmith/index.json";
    private static final String TREE_DIR = "gunsmith/trees";
    private static final String LAYOUT_DIR = "gunsmith/layouts";
    private static final String DEFAULT_LAYOUT_PATH = LAYOUT_DIR + "/default.json";
    private static final String ASSEMBLY_PATH = "gunsmith/assemblies.json";
    private static final Pattern SAFE_SEGMENT = Pattern.compile("[a-z0-9_.-]+");

    /** 合成树的挂点分配，与通用布局 default.json 保持一致（界面再按枪实际支持过滤）。 */
    private static final List<String> FRAME_SOCKETS =
            List.of("SCOPE", "GRIP", "STOCK", "LASER", "EXTENDED_MAG");
    private static final List<String> BARREL_SOCKETS = List.of("MUZZLE");

    private static final Map<ResourceLocation, Optional<GunsmithTree>> TREES = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, Optional<GunsmithLayout>> LAYOUTS = new ConcurrentHashMap<>();
    private static volatile GunsmithAssembly assembly;
    private static volatile GunsmithLayout defaultLayout;

    private GunsmithData() {
    }

    /** 解析 index.json 并校验每把枪的树/布局；返回通过校验的枪数。 */
    public static int loadIndex() {
        JsonObject root = readJson(INDEX_PATH, true);
        if (root == null) {
            return 0;
        }
        GunsmithAssembly table = assembly();
        if (!root.has("guns") || !root.get("guns").isJsonArray()) {
            LogManager.serverError(TAG, "%s 缺少 guns 数组", INDEX_PATH);
            return 0;
        }
        int ok = 0;
        Set<ResourceLocation> indexed = new HashSet<>();
        for (JsonElement element : root.getAsJsonArray("guns")) {
            if (!element.isJsonPrimitive()) {
                LogManager.serverError(TAG, "%s 的 guns 含非字符串项", INDEX_PATH);
                continue;
            }
            ResourceLocation gunId = ResourceLocation.tryParse(element.getAsString());
            if (gunId == null) {
                LogManager.serverError(TAG, "非法 gunId: %s", element.getAsString());
                continue;
            }
            indexed.add(gunId);
            Optional<GunsmithTree> tree = tree(gunId);
            Optional<GunsmithLayout> layout = layout(gunId);
            if (tree.isEmpty()) {
                LogManager.serverError(TAG, "缺少部件树: %s", gunId);
                continue;
            }
            if (layout.isEmpty()) {
                LogManager.serverError(TAG, "缺少布局: %s", gunId);
                continue;
            }
            if (validate(tree.get(), layout.get()) == 0) {
                ok++;
            }
            validateAssembly(gunId, tree.get(), table);
        }
        // 组合表才是枪的清单：漏进 index.json 的枪运行时仍能合成树，但启动校验会漏过它
        for (GunsmithAssembly.Triplet triplet : table.triplets()) {
            for (ResourceLocation gun : table.guns(triplet)) {
                if (!indexed.contains(gun)) {
                    LogManager.serverWarn(TAG, "%s 在组合表里但不在 %s，启动校验不会覆盖它",
                            gun, INDEX_PATH);
                }
            }
        }
        LogManager.serverInfo(TAG, "gunsmith data indexed: %d gun(s)", ok);
        return ok;
    }

    /** 部件组合表（懒加载，读不到就是空表 —— 组装界面降级为不可用，不影响改装）。 */
    public static GunsmithAssembly assembly() {
        GunsmithAssembly loaded = assembly;
        if (loaded == null) {
            synchronized (GunsmithData.class) {
                loaded = assembly;
                if (loaded == null) {
                    loaded = loadAssemblies();
                    assembly = loaded;
                }
            }
        }
        return loaded;
    }

    public static Optional<GunsmithTree> tree(ResourceLocation gunId) {
        return TREES.computeIfAbsent(gunId, GunsmithData::loadTree);
    }

    public static Optional<GunsmithLayout> layout(ResourceLocation gunId) {
        return LAYOUTS.computeIfAbsent(gunId, GunsmithData::loadLayout);
    }

    private static Optional<GunsmithTree> loadTree(ResourceLocation gunId) {
        String path = path(TREE_DIR, gunId);
        if (path == null) {
            return Optional.empty();
        }
        JsonObject root = readJson(path, false);
        if (root == null) {
            // 没有手写树：部件身份本来就在组合表里，直接按三元组合成
            return synthTree(gunId);
        }
        try {
            JsonObject partsJson = object(root, "parts");
            Map<String, GunsmithTree.Part> parts = new LinkedHashMap<>();
            List<String> problems = new ArrayList<>();
            Map<String, String> socketHosts = new HashMap<>();

            for (String partId : partsJson.keySet()) {
                JsonObject partJson = object(partsJson, partId);
                String item = string(partJson, "item");
                ResourceLocation texture = null;
                if (partJson.has("texture")) {
                    texture = ResourceLocation.tryParse(string(partJson, "texture"));
                    if (texture == null) {
                        problems.add("部件 " + partId + " 的 texture 不是合法资源路径");
                    }
                }
                List<String> sockets = new ArrayList<>();
                if (partJson.has("sockets")) {
                    for (JsonElement socket : array(partJson, "sockets")) {
                        String name = socket.getAsString();
                        requireSocket(name);
                        String previous = socketHosts.putIfAbsent(name, partId);
                        if (previous != null) {
                            problems.add("挂点 " + name + " 同时属于 " + previous + " 与 " + partId);
                        }
                        sockets.add(name);
                    }
                }
                parts.put(partId, new GunsmithTree.Part(item, sockets, texture));
            }

            requirePart(parts, "frame");
            requirePart(parts, "barrel");
            requirePart(parts, "bolt");

            String gun = root.has("gun") ? root.get("gun").getAsString() : gunId.toString();
            if (!gun.equals(gunId.toString())) {
                problems.add("gun 字段 " + gun + " 与路径 " + gunId + " 不一致");
            }
            String archetype = root.has("archetype") ? root.get("archetype").getAsString() : "";

            for (String problem : problems) {
                LogManager.serverError(TAG, "%s: %s", path, problem);
            }
            return Optional.of(new GunsmithTree(gunId, archetype, parts));
        } catch (Exception e) {
            LogManager.serverError(TAG, "解析 %s 失败: %s", path, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * 组合表兜底部件树：枪没有手写树时，用它的三元组直接当三件。
     * 挂点按通用分配（枪身扛瞄具/握把/枪托/激光/扩容弹匣，枪管扛枪口），
     * 界面上真正显示哪些仍由运行时枪的 {@code allowAttachmentType} 过滤。
     */
    private static Optional<GunsmithTree> synthTree(ResourceLocation gunId) {
        return assembly().tripletOf(gunId).map(triplet -> {
            Map<String, GunsmithTree.Part> parts = new LinkedHashMap<>();
            parts.put("frame", new GunsmithTree.Part(triplet.frame().toString(), FRAME_SOCKETS, null));
            parts.put("barrel", new GunsmithTree.Part(triplet.barrel().toString(), BARREL_SOCKETS, null));
            parts.put("bolt", new GunsmithTree.Part(triplet.bolt().toString(), List.of(), null));
            return new GunsmithTree(gunId, "", parts);
        });
    }

    private static Optional<GunsmithLayout> loadLayout(ResourceLocation gunId) {
        String path = path(LAYOUT_DIR, gunId);
        Optional<GunsmithLayout> parsed = path == null ? Optional.empty() : parseLayout(path);
        return parsed.isPresent() ? parsed : defaultLayout();
    }

    /** 通用分解几何：没有手写布局的枪都用这一张（所有枪的部件框与挂点位置一致）。 */
    private static Optional<GunsmithLayout> defaultLayout() {
        GunsmithLayout loaded = defaultLayout;
        if (loaded == null) {
            synchronized (GunsmithData.class) {
                loaded = defaultLayout;
                if (loaded == null) {
                    loaded = parseLayout(DEFAULT_LAYOUT_PATH).orElse(null);
                    defaultLayout = loaded;
                }
            }
        }
        return Optional.ofNullable(loaded);
    }

    private static Optional<GunsmithLayout> parseLayout(String path) {
        JsonObject root = readJson(path, false);
        if (root == null) {
            return Optional.empty();
        }
        try {
            JsonArray canvas = array(root, "canvas");
            if (canvas.size() != 2) {
                throw new IllegalArgumentException("canvas 必须是 [width, height]");
            }
            int width = canvas.get(0).getAsInt();
            int height = canvas.get(1).getAsInt();
            if (width < 50 || height < 50) {
                throw new IllegalArgumentException("canvas 尺寸过小: " + width + "x" + height);
            }

            List<String> problems = new ArrayList<>();
            ResourceLocation background = null;
            if (root.has("background")) {
                background = ResourceLocation.tryParse(string(root, "background"));
                if (background == null) {
                    problems.add("background 不是合法资源路径: " + root.get("background").getAsString());
                }
            }
            Map<String, GunsmithLayout.PartBox> parts = new LinkedHashMap<>();
            JsonObject partsJson = object(root, "parts");
            for (String partId : partsJson.keySet()) {
                JsonObject partJson = object(partsJson, partId);
                JsonArray rect = array(partJson, "rect");
                if (rect.size() != 4) {
                    throw new IllegalArgumentException("部件 " + partId + " 的 rect 必须是 [x,y,w,h]");
                }
                int x = rect.get(0).getAsInt();
                int y = rect.get(1).getAsInt();
                int w = rect.get(2).getAsInt();
                int h = rect.get(3).getAsInt();
                if (w <= 0 || h <= 0) {
                    problems.add("部件 " + partId + " 的 rect 宽高必须为正");
                }
                int explodeX = 0;
                int explodeY = 0;
                if (partJson.has("explode")) {
                    JsonArray explode = array(partJson, "explode");
                    if (explode.size() != 2) {
                        throw new IllegalArgumentException("部件 " + partId + " 的 explode 必须是 [dx,dy]");
                    }
                    explodeX = explode.get(0).getAsInt();
                    explodeY = explode.get(1).getAsInt();
                }
                parts.put(partId, new GunsmithLayout.PartBox(x, y, w, h, explodeX, explodeY));
            }

            Map<String, GunsmithLayout.Socket> sockets = new LinkedHashMap<>();
            if (root.has("sockets")) {
                JsonObject socketsJson = object(root, "sockets");
                for (String type : socketsJson.keySet()) {
                    requireSocket(type);
                    JsonObject socketJson = object(socketsJson, type);
                    String host = string(socketJson, "part");
                    if (!parts.containsKey(host)) {
                        problems.add("挂点 " + type + " 的宿主 " + host + " 不在布局部件里");
                    }
                    JsonArray at = array(socketJson, "at");
                    if (at.size() != 2) {
                        throw new IllegalArgumentException("挂点 " + type + " 的 at 必须是 [x,y]");
                    }
                    sockets.put(type, new GunsmithLayout.Socket(host, at.get(0).getAsInt(), at.get(1).getAsInt()));
                }
            }

            for (String problem : problems) {
                LogManager.serverError(TAG, "%s: %s", path, problem);
            }
            return Optional.of(new GunsmithLayout(width, height, background, parts, sockets));
        } catch (Exception e) {
            LogManager.serverError(TAG, "解析 %s 失败: %s", path, e.getMessage());
            return Optional.empty();
        }
    }

    private static int validate(GunsmithTree tree, GunsmithLayout layout) {
        List<String> problems = new ArrayList<>();

        for (Map.Entry<String, GunsmithLayout.Socket> entry : layout.sockets().entrySet()) {
            String type = entry.getKey();
            String layoutHost = entry.getValue().part();
            Optional<String> treeHost = tree.hostOf(type);
            if (treeHost.isEmpty()) {
                problems.add("布局挂点 " + type + " 在部件树里没有宿主");
            } else if (!treeHost.get().equals(layoutHost)) {
                problems.add("挂点 " + type + " 宿主不一致: 树=" + treeHost.get() + " 布局=" + layoutHost);
            }
        }

        for (Map.Entry<String, GunsmithTree.Part> entry : tree.parts().entrySet()) {
            for (String socket : entry.getValue().sockets()) {
                if (!layout.sockets().containsKey(socket)) {
                    problems.add("部件树挂点 " + socket + "（" + entry.getKey() + "）没有布局坐标");
                }
            }
        }

        for (String partId : layout.parts().keySet()) {
            if (!tree.parts().containsKey(partId)) {
                problems.add("布局部件 " + partId + " 不在部件树里");
            }
        }

        for (String problem : problems) {
            LogManager.serverError(TAG, "%s: %s", tree.gunId(), problem);
        }
        return problems.size();
    }

    private static GunsmithAssembly loadAssemblies() {
        JsonObject root = readJson(ASSEMBLY_PATH, true);
        if (root == null) {
            return GunsmithAssembly.empty();
        }
        if (!root.has("assemblies") || !root.get("assemblies").isJsonArray()) {
            LogManager.serverError(TAG, "%s 缺少 assemblies 数组", ASSEMBLY_PATH);
            return GunsmithAssembly.empty();
        }

        Map<GunsmithAssembly.Triplet, List<ResourceLocation>> table = new LinkedHashMap<>();
        Map<ResourceLocation, GunsmithAssembly.Triplet> owners = new HashMap<>();
        int problems = 0;
        for (JsonElement element : root.getAsJsonArray("assemblies")) {
            if (!element.isJsonObject()) {
                problems++;
                LogManager.serverError(TAG, "%s 的 assemblies 含非对象项", ASSEMBLY_PATH);
                continue;
            }
            JsonObject entry = element.getAsJsonObject();
            ResourceLocation frame = tryId(entry, "frame");
            ResourceLocation barrel = tryId(entry, "barrel");
            ResourceLocation bolt = tryId(entry, "bolt");
            if (frame == null || barrel == null || bolt == null) {
                problems++;
                continue;
            }

            List<ResourceLocation> guns = new ArrayList<>();
            if (entry.has("guns") && entry.get("guns").isJsonArray()) {
                for (JsonElement gunElement : entry.getAsJsonArray("guns")) {
                    ResourceLocation gunId = gunElement.isJsonPrimitive()
                            ? ResourceLocation.tryParse(gunElement.getAsString())
                            : null;
                    if (gunId == null) {
                        problems++;
                        LogManager.serverError(TAG, "%s 三元组的 guns 含非法 id: %s",
                                triplet(frame, barrel, bolt), gunElement);
                        continue;
                    }
                    guns.add(gunId);
                }
            }
            if (guns.isEmpty()) {
                problems++;
                LogManager.serverError(TAG, "%s 三元组缺少 guns: %s", ASSEMBLY_PATH,
                        triplet(frame, barrel, bolt));
                continue;
            }

            GunsmithAssembly.Triplet key = new GunsmithAssembly.Triplet(frame, barrel, bolt);
            List<ResourceLocation> merged = table.computeIfAbsent(key, ignored -> new ArrayList<>());
            if (!merged.isEmpty()) {
                problems++;
                LogManager.serverError(TAG, "%s 重复的三元组: %s", ASSEMBLY_PATH, triplet(frame, barrel, bolt));
            }
            for (ResourceLocation gunId : guns) {
                GunsmithAssembly.Triplet previous = owners.putIfAbsent(gunId, key);
                if (previous != null && !previous.equals(key)) {
                    problems++;
                    LogManager.serverError(TAG, "枪 %s 同时属于两个三元组: %s / %s", gunId,
                            triplet(previous.frame(), previous.barrel(), previous.bolt()),
                            triplet(frame, barrel, bolt));
                }
                if (!merged.contains(gunId)) {
                    merged.add(gunId);
                }
            }
        }

        int guns = table.values().stream().mapToInt(List::size).sum();
        LogManager.serverInfo(TAG, "gunsmith assemblies: %d triplet(s), %d gun(s), %d problem(s)",
                table.size(), guns, problems);
        return new GunsmithAssembly(table);
    }

    /** 部件树里的三件必须与组合表一致：成品就是由这三件决定的（不是按枪查部件）。 */
    private static void validateAssembly(ResourceLocation gunId, GunsmithTree tree, GunsmithAssembly table) {
        if (table.tripletCount() == 0) {
            return;
        }
        GunsmithTree.Part frame = tree.parts().get("frame");
        GunsmithTree.Part barrel = tree.parts().get("barrel");
        GunsmithTree.Part bolt = tree.parts().get("bolt");
        if (frame == null || barrel == null || bolt == null) {
            return;
        }
        ResourceLocation frameId = ResourceLocation.tryParse(frame.item());
        ResourceLocation barrelId = ResourceLocation.tryParse(barrel.item());
        ResourceLocation boltId = ResourceLocation.tryParse(bolt.item());
        List<ResourceLocation> candidates = table.candidates(frameId, barrelId, boltId);
        if (candidates.isEmpty()) {
            LogManager.serverError(TAG, "%s 的部件三元组不在组合表里: %s", gunId,
                    triplet(frameId, barrelId, boltId));
        } else if (!candidates.contains(gunId)) {
            LogManager.serverError(TAG, "%s 的部件三元组的成品是 %s，不含自己", gunId, candidates);
        }
    }

    private static ResourceLocation tryId(JsonObject parent, String key) {
        if (!parent.has(key) || !parent.get(key).isJsonPrimitive()) {
            LogManager.serverError(TAG, "%s 组装项缺少字符串 %s", ASSEMBLY_PATH, key);
            return null;
        }
        String value = parent.get(key).getAsString();
        ResourceLocation id = ResourceLocation.tryParse(value);
        if (id == null) {
            LogManager.serverError(TAG, "%s 组装项的 %s 不是合法 id: %s", ASSEMBLY_PATH, key, value);
        }
        return id;
    }

    private static String triplet(ResourceLocation frame, ResourceLocation barrel, ResourceLocation bolt) {
        return frame + " + " + barrel + " + " + bolt;
    }

    private static JsonObject object(JsonObject parent, String key) {
        if (!parent.has(key) || !parent.get(key).isJsonObject()) {
            throw new IllegalArgumentException("缺少对象 " + key);
        }
        return parent.getAsJsonObject(key);
    }

    private static JsonArray array(JsonObject parent, String key) {
        if (!parent.has(key) || !parent.get(key).isJsonArray()) {
            throw new IllegalArgumentException("缺少数组 " + key);
        }
        return parent.getAsJsonArray(key);
    }

    private static String string(JsonObject parent, String key) {
        if (!parent.has(key) || !parent.get(key).isJsonPrimitive()) {
            throw new IllegalArgumentException("缺少字符串 " + key);
        }
        return parent.get(key).getAsString();
    }

    private static void requireSocket(String name) {
        try {
            AttachmentType.valueOf(name);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("未知挂点类型 " + name);
        }
    }

    private static void requirePart(Map<String, ?> parts, String id) {
        if (!parts.containsKey(id)) {
            throw new IllegalArgumentException("缺少部件 " + id);
        }
    }

    private static String path(String dir, ResourceLocation gunId) {
        String namespace = gunId.getNamespace();
        String path = gunId.getPath();
        for (String segment : (namespace + "/" + path).split("/")) {
            if (!SAFE_SEGMENT.matcher(segment).matches()) {
                LogManager.serverError(TAG, "非法 gunId 路径: %s", gunId);
                return null;
            }
        }
        return dir + "/" + namespace + "/" + path + ".json";
    }

    private static JsonObject readJson(String path, boolean required) {
        try (InputStream in = GunsmithData.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                if (required) {
                    LogManager.serverError(TAG, "缺少 %s", path);
                }
                return null;
            }
            JsonElement element = JsonParser.parseReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8));
            if (!element.isJsonObject()) {
                LogManager.serverError(TAG, "%s 顶层不是对象", path);
                return null;
            }
            return element.getAsJsonObject();
        } catch (Exception e) {
            LogManager.serverError(TAG, "读取 %s 失败: %s", path, e.getMessage());
            return null;
        }
    }
}
