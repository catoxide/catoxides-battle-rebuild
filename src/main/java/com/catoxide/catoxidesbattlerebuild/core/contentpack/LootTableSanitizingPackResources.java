package com.catoxide.catoxidesbattlerebuild.core.contentpack;

import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.MetadataSectionSerializer;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.resources.IoSupplier;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * 内容包资源包的装饰器：只对 {@code data/<ns>/loot_table/**.json} 做物品存在性清洗，
 * 让 Minecraft 在解析 loot table 之前看到「已移除未注册物品掉落」的 JSON。
 *
 * <p>为什么必须是 PackResources 层：物品注册表只有在资源重载时才是最终状态
 * （内容包自己的物品、KubeJS 物品都可能在 contentpack 扫描之后才注册），
 * 而 Minecraft 的 {@code LootDataType} 解析一旦遇到未知物品 id 就会丢弃整张表。
 * 在这里（读取资源的那一刻）清洗，才能既按真实注册表判断、又不让整张表失败。
 *
 * <p>同时包装 {@code getResource} 与 {@code listResources}：不同 reload listener
 * 走不同的入口，只包一个会漏。
 */
public final class LootTableSanitizingPackResources implements PackResources {

    private static final String TAG = "ContentPackLoot";
    private static final Gson GSON = new Gson();

    private final String packId;
    private final PackResources delegate;

    private LootTableSanitizingPackResources(String packId, PackResources delegate) {
        this.packId = packId;
        this.delegate = delegate;
    }

    /** 替换 {@code ContentPackRepositorySource} 里的 FileResourcesSupplier。 */
    public static final class Supplier implements Pack.ResourcesSupplier {
        private final String packId;
        private final Pack.ResourcesSupplier delegate;

        public Supplier(String packId, Pack.ResourcesSupplier delegate) {
            this.packId = packId;
            this.delegate = delegate;
        }

        @Override
        public PackResources openPrimary(PackLocationInfo location) {
            return new LootTableSanitizingPackResources(packId, delegate.openPrimary(location));
        }

        @Override
        public PackResources openFull(PackLocationInfo location, Pack.Metadata metadata) {
            return new LootTableSanitizingPackResources(packId, delegate.openFull(location, metadata));
        }
    }

    @Override
    public IoSupplier<InputStream> getRootResource(String... path) {
        return delegate.getRootResource(path);
    }

    @Override
    public IoSupplier<InputStream> getResource(PackType type, ResourceLocation location) {
        return wrap(type, location, delegate.getResource(type, location));
    }

    @Override
    public void listResources(PackType type, String namespace, String path, ResourceOutput output) {
        delegate.listResources(type, namespace, path,
                (location, supplier) -> output.accept(location, wrap(type, location, supplier)));
    }

    @Override
    public Set<String> getNamespaces(PackType type) {
        return delegate.getNamespaces(type);
    }

    @Override
    public <T> T getMetadataSection(MetadataSectionSerializer<T> serializer) throws IOException {
        return delegate.getMetadataSection(serializer);
    }

    @Override
    public PackLocationInfo location() {
        return delegate.location();
    }

    @Override
    public void close() {
        delegate.close();
    }

    private IoSupplier<InputStream> wrap(PackType type, ResourceLocation location,
                                         IoSupplier<InputStream> original) {
        if (original == null || type != PackType.SERVER_DATA || !isLootTable(location.getPath())) {
            return original;
        }
        return () -> readAndSanitize(location, original);
    }

    private static boolean isLootTable(String path) {
        return (path.startsWith("loot_table/") || path.startsWith("loot_tables/"))
                && path.endsWith(".json");
    }

    private InputStream readAndSanitize(ResourceLocation location,
                                        IoSupplier<InputStream> original) throws IOException {
        byte[] raw;
        try (InputStream in = original.get()) {
            raw = in.readAllBytes();
        }
        try {
            JsonElement root = JsonParser.parseString(new String(raw, StandardCharsets.UTF_8));
            boolean changed = LootTableItemSanitizer.sanitize(packId, tableId(location), root);
            if (!changed) {
                return new ByteArrayInputStream(raw);
            }
            byte[] out = GSON.toJson(root).getBytes(StandardCharsets.UTF_8);
            return new ByteArrayInputStream(out);
        } catch (Exception ex) {
            // JSON 本身坏了不在这里修：原样交回 Minecraft，让它按原流程报错。
            LogManager.serverWarn(TAG, "Failed to sanitize loot table %s of ContentPack '%s': %s",
                    location, packId, ex.getMessage());
            return new ByteArrayInputStream(raw);
        }
    }

    private static String tableId(ResourceLocation location) {
        String path = location.getPath();
        if (path.startsWith("loot_tables/")) {
            path = path.substring("loot_tables/".length());
        } else if (path.startsWith("loot_table/")) {
            path = path.substring("loot_table/".length());
        }
        if (path.endsWith(".json")) {
            path = path.substring(0, path.length() - 5);
        }
        return location.getNamespace() + ":" + path;
    }
}
