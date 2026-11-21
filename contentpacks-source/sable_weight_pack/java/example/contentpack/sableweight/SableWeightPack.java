package example.contentpack.sableweight;

import com.catoxide.catoxidesbattlerebuild.CatoxidesBattleRebuildConstants;
import com.catoxide.catoxidesbattlerebuild.core.contentpack.ContentPack;
import com.catoxide.catoxidesbattlerebuild.core.contentpack.ContentPackContext;
import com.catoxide.catoxidesbattlerebuild.util.LogManager;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import dev.ryanhcode.sable.mixinterface.block_properties.BlockStateExtension;
import dev.ryanhcode.sable.network.packets.tcp.ClientboundPhysicsPropertyPacket;
import dev.ryanhcode.sable.physics.config.block_properties.BlockStateConditionSet;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertiesDefinition;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertiesDefinitionLoader;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyTypes;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Sable 方块重量：数据包默认值 + {@code config/catoxidesbattlerebuild/sable-weight.json} 覆盖层。
 *
 * <p>Sable 自己的 {@code physics_block_properties} 只在关卡初始化时 applyAll，{@code /reload}
 * 不会重烘。所以覆盖层在每次数据包同步时自己 applyToBlocks，并把同样的 definition 发给客户端
 * （Sable 只在同步时发它 loader 里的静态定义）。
 */
public final class SableWeightPack implements ContentPack {

    private static final String TAG = "SableWeight";
    private static final ResourceLocation MASS = ResourceLocation.parse("sable:mass");
    private static final int SCHEMA_VERSION = 1;
    private static final int DEFAULT_PRIORITY = 1200;

    private static final String TEMPLATE = """
            {
              "_comment": [
                "Sable block weights. Edit this file, then run /reload.",
                "weights: selector -> mass in kpg. selector = block id or #tag.",
                "states: selector -> { state=value: mass } (vanilla block-state condition).",
                "mass <= 0, unknown block/tag and bad conditions are skipped with an ERROR.",
                "Removing an entry re-bakes it to the data-pack/vanilla weight on the next /reload",
                "(a block no data pack covers keeps the old value - Sable has no property reset)."
              ],
              "schemaVersion": 1,
              "priority": 1200,
              "weights": {},
              "states": {}
            }
            """;

    private static final Expected[] PACK_DEFAULTS = {
            new Expected("minecraft:chest", -1, 0.6),
            new Expected("minecraft:trapped_chest", -1, 0.7),
            new Expected("minecraft:barrel", -1, 0.6),
            new Expected("minecraft:ender_chest", -1, 1.5),
            new Expected("minecraft:hopper", -1, 1.5),
            new Expected("minecraft:dispenser", -1, 2.0),
            new Expected("minecraft:dropper", -1, 2.0),
            new Expected("minecraft:crafter", -1, 1.5),
            new Expected("minecraft:beehive", 0, 0.6),
            new Expected("minecraft:beehive", 5, 1.1),
            new Expected("minecraft:bee_nest", 0, 0.6),
            new Expected("minecraft:bee_nest", 5, 1.1),
    };

    @Override
    public String getId() {
        return "sable_weight_pack";
    }

    @Override
    public String getDisplayName() {
        return "Sable Weight Pack";
    }

    @Override
    public String getVersion() {
        return "0.2.0";
    }

    @Override
    public void register(ContentPackContext context) {
    }

    @Override
    public void init() {
        writeTemplateIfMissing();
        NeoForge.EVENT_BUS.addListener(this::onServerStarted);
        // LOWEST：Sable 自己也在 OnDatapackSyncEvent 上发它 loader 里的静态定义（默认优先级），
        // 两端都是直接 player.connection.send，后发的覆盖先发的。必须让覆盖层最后送达。
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, this::onDatapackSync);
    }

    private void onServerStarted(ServerStartedEvent event) {
        bake();
    }

    private void onDatapackSync(OnDatapackSyncEvent event) {
        // 玩家加入时服务端 BlockState 已经烘好，只需补发覆盖层定义；
        // /reload（player == null）时 Sable 不重烘，必须自己重来一遍。
        boolean reload = event.getPlayer() == null;
        List<PhysicsBlockPropertiesDefinition> custom = reload ? bake() : readCustomWeights();
        Stream<ServerPlayer> players = event.getRelevantPlayers();
        if (custom.isEmpty()) {
            return;
        }
        for (ServerPlayer player : players.toList()) {
            for (PhysicsBlockPropertiesDefinition definition : custom) {
                player.connection.send(new ClientboundPhysicsPropertyPacket(definition));
            }
        }
        LogManager.serverInfo(TAG, "Sent %d custom weight entr%s from %s",
                custom.size(), custom.size() == 1 ? "y" : "ies", configFile());
    }

    /**
     * 重新烘一遍方块状态：先按 loader 里的静态定义（Sable 内置 + 本包 data/，已按 priority
     * 排序），再叠加覆盖层。不这么做的话删掉覆盖条目会永远停留在旧值 —— BlockState 上的
     * 属性没有清除 API，只能靠按顺序重写来「回落」。
     *
     * <p>静态自检放在覆盖层之前：覆盖是合法行为，不应该让按静态表写死的期望值报假红。
     */
    private static List<PhysicsBlockPropertiesDefinition> bake() {
        List<PhysicsBlockPropertiesDefinition> custom = readCustomWeights();
        for (PhysicsBlockPropertiesDefinition definition
                : PhysicsBlockPropertiesDefinitionLoader.INSTANCE.getDefinitions()) {
            PhysicsBlockPropertiesDefinitionLoader.applyToBlocks(definition);
        }
        verifyPackDefaults();
        for (PhysicsBlockPropertiesDefinition definition : custom) {
            PhysicsBlockPropertiesDefinitionLoader.applyToBlocks(definition);
        }
        verifyCustomWeights(custom);
        LogManager.serverInfo(TAG, "Baked %d custom weight entr%s from %s",
                custom.size(), custom.size() == 1 ? "y" : "ies", configFile());
        return custom;
    }

    private static List<PhysicsBlockPropertiesDefinition> readCustomWeights() {
        Path file = configFile();
        if (!Files.isRegularFile(file)) {
            return List.of();
        }

        JsonObject root;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!parsed.isJsonObject()) {
                LogManager.serverError(TAG, "%s: root must be a JSON object", file);
                return List.of();
            }
            root = parsed.getAsJsonObject();
        } catch (Exception e) {
            LogManager.serverError(TAG, "Cannot read %s: %s", file, e.getMessage());
            return List.of();
        }

        int schema = intOr(root, "schemaVersion", SCHEMA_VERSION);
        if (schema != SCHEMA_VERSION) {
            LogManager.serverError(TAG, "%s: unsupported schemaVersion %d (expected %d)", file, schema, SCHEMA_VERSION);
            return List.of();
        }
        int priority = intOr(root, "priority", DEFAULT_PRIORITY);
        if (priority < 0) {
            LogManager.serverError(TAG, "%s: priority must be >= 0", file);
            return List.of();
        }

        Map<String, CustomEntry> entries = new LinkedHashMap<>();
        readWeights(root, entries);
        readStates(root, entries);

        List<PhysicsBlockPropertiesDefinition> definitions = new ArrayList<>(entries.size());
        for (CustomEntry entry : entries.values()) {
            PhysicsBlockPropertiesDefinition definition = entry.build(priority);
            if (definition != null) {
                definitions.add(definition);
            }
        }
        return definitions;
    }

    private static void readWeights(JsonObject root, Map<String, CustomEntry> entries) {
        JsonElement weights = root.get("weights");
        if (weights == null || weights.isJsonNull()) {
            return;
        }
        if (!weights.isJsonObject()) {
            LogManager.serverError(TAG, "sable-weight.json: 'weights' must be an object");
            return;
        }
        for (Map.Entry<String, JsonElement> entry : weights.getAsJsonObject().entrySet()) {
            Double mass = readMass(entry.getKey(), null, entry.getValue());
            if (mass != null) {
                entries.computeIfAbsent(entry.getKey(), CustomEntry::new).baseMass = mass;
            }
        }
    }

    private static void readStates(JsonObject root, Map<String, CustomEntry> entries) {
        JsonElement states = root.get("states");
        if (states == null || states.isJsonNull()) {
            return;
        }
        if (!states.isJsonObject()) {
            LogManager.serverError(TAG, "sable-weight.json: 'states' must be an object");
            return;
        }
        for (Map.Entry<String, JsonElement> stateEntry : states.getAsJsonObject().entrySet()) {
            String selector = stateEntry.getKey();
            if (!stateEntry.getValue().isJsonObject()) {
                LogManager.serverError(TAG, "sable-weight.json: states['%s'] must be an object", selector);
                continue;
            }
            CustomEntry entry = entries.computeIfAbsent(selector, CustomEntry::new);
            for (Map.Entry<String, JsonElement> override : stateEntry.getValue().getAsJsonObject().entrySet()) {
                Double mass = readMass(selector, override.getKey(), override.getValue());
                if (mass == null) {
                    continue;
                }
                DataResult<BlockStateConditionSet> parsed = BlockStateConditionSet.parse(override.getKey());
                Optional<BlockStateConditionSet> conditions = parsed.result();
                if (conditions.isEmpty()) {
                    LogManager.serverError(TAG, "sable-weight.json: bad state condition '%s' for %s",
                            override.getKey(), selector);
                    continue;
                }
                entry.overrides.put(conditions.get(), Map.of(MASS, mass));
            }
        }
    }

    private static Double readMass(String selector, String condition, JsonElement element) {
        String where = condition == null ? selector : selector + " -> " + condition;
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            LogManager.serverError(TAG, "sable-weight.json: mass for '%s' must be a number", where);
            return null;
        }
        double mass = element.getAsDouble();
        if (!Double.isFinite(mass) || mass <= 0.0) {
            LogManager.serverError(TAG, "sable-weight.json: mass for '%s' must be > 0 (got %s)", where, mass);
            return null;
        }
        return mass;
    }

    private static int intOr(JsonObject root, String key, int fallback) {
        JsonElement element = root.get(key);
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            LogManager.serverError(TAG, "sable-weight.json: '%s' must be an integer", key);
            return fallback;
        }
        return element.getAsInt();
    }

    private static ExtraCodecs.TagOrElementLocation selector(String raw) {
        boolean tag = raw.startsWith("#");
        ResourceLocation id = ResourceLocation.tryParse(tag ? raw.substring(1) : raw);
        if (id == null) {
            LogManager.serverError(TAG, "sable-weight.json: bad selector '%s'", raw);
            return null;
        }
        return new ExtraCodecs.TagOrElementLocation(id, tag);
    }

    private static void verifyPackDefaults() {
        int checked = 0;
        int failed = 0;
        for (Expected expected : PACK_DEFAULTS) {
            ResourceLocation id = ResourceLocation.parse(expected.block());
            if (!BuiltInRegistries.BLOCK.containsKey(id)) {
                LogManager.serverError(TAG, "pack self-test: block %s is not registered", id);
                failed++;
                continue;
            }
            BlockState state = expected.honeyLevel() < 0
                    ? BuiltInRegistries.BLOCK.get(id).defaultBlockState()
                    : honeyState(BuiltInRegistries.BLOCK.get(id), expected.honeyLevel());
            if (state == null) {
                LogManager.serverError(TAG, "pack self-test: %s has no honey_level=%d state",
                        id, expected.honeyLevel());
                failed++;
                continue;
            }
            double actual = massOf(state);
            if (Math.abs(actual - expected.mass()) > 1e-9) {
                LogManager.serverError(TAG, "pack self-test FAIL %s%s expected=%s actual=%s",
                        id, expected.honeyLevel() < 0 ? "" : "[honey_level=" + expected.honeyLevel() + "]",
                        expected.mass(), actual);
                failed++;
            }
            checked++;
        }
        if (failed == 0) {
            LogManager.serverInfo(TAG, "pack self-test OK: %d vanilla weights match the data JSON", checked);
        } else {
            LogManager.serverError(TAG, "pack self-test FAILURES=%d passed=%d", failed, checked - failed);
        }
    }

    private static void verifyCustomWeights(List<PhysicsBlockPropertiesDefinition> definitions) {
        int mismatches = 0;
        for (PhysicsBlockPropertiesDefinition definition : definitions) {
            List<Block> blocks = resolveBlocks(definition.selector());
            if (blocks == null) {
                continue;
            }
            for (Block block : blocks) {
                StateDefinition<Block, BlockState> stateDefinition = block.getStateDefinition();
                for (BlockState state : stateDefinition.getPossibleStates()) {
                    Double expected = expectedMass(definition, stateDefinition, state);
                    if (expected == null) {
                        continue;
                    }
                    double actual = massOf(state);
                    if (Math.abs(actual - expected) > 1e-9) {
                        if (mismatches < 8) {
                            LogManager.serverError(TAG,
                                    "custom weight self-test FAIL %s expected=%s actual=%s",
                                    state, expected, actual);
                        }
                        mismatches++;
                    }
                }
            }
        }
        if (mismatches > 0) {
            LogManager.serverError(TAG, "custom weight self-test FAILURES=%d", mismatches);
        }
    }

    private static Double expectedMass(PhysicsBlockPropertiesDefinition definition,
                                       StateDefinition<Block, BlockState> stateDefinition,
                                       BlockState state) {
        Object base = definition.properties().get(MASS);
        Double expected = base instanceof Double value ? value : null;
        if (definition.overrides().isPresent()) {
            for (Map.Entry<BlockStateConditionSet, Map<ResourceLocation, Object>> override
                    : definition.overrides().get().entrySet()) {
                if (override.getKey().matches(stateDefinition, state)) {
                    Object value = override.getValue().get(MASS);
                    if (value instanceof Double mass) {
                        expected = mass;
                    }
                }
            }
        }
        return expected;
    }

    private static List<Block> resolveBlocks(ExtraCodecs.TagOrElementLocation selector) {
        List<Block> blocks = new ArrayList<>();
        if (selector.tag()) {
            Optional<HolderSet.Named<Block>> tag = BuiltInRegistries.BLOCK
                    .getTag(TagKey.create(Registries.BLOCK, selector.id()));
            if (tag.isEmpty()) {
                LogManager.serverError(TAG, "custom weight: unknown block tag #%s", selector.id());
                return null;
            }
            for (Holder<Block> holder : tag.get()) {
                blocks.add(holder.value());
            }
        } else {
            if (!BuiltInRegistries.BLOCK.containsKey(selector.id())) {
                LogManager.serverError(TAG, "custom weight: unknown block %s", selector.id());
                return null;
            }
            blocks.add(BuiltInRegistries.BLOCK.get(selector.id()));
        }
        return blocks;
    }

    private static BlockState honeyState(Block block, int level) {
        for (BlockState state : block.getStateDefinition().getPossibleStates()) {
            if (state.hasProperty(BlockStateProperties.LEVEL_HONEY)
                    && state.getValue(BlockStateProperties.LEVEL_HONEY) == level) {
                return state;
            }
        }
        return null;
    }

    // 走 getPropertyType(id) 而不是 MASS.get()：后者的静态类型是 Veil 的 RegistryObject，
    // 而本包 compileOnly 排除了 Veil，javac 解析不到该类文件会直接报错。
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static double massOf(BlockState state) {
        PhysicsBlockPropertyTypes.PhysicsBlockPropertyType type = PhysicsBlockPropertyTypes.getPropertyType(MASS);
        return (Double) ((BlockStateExtension) state).sable$getProperty(type);
    }

    private static Path configFile() {
        return FMLPaths.CONFIGDIR.get()
                .resolve(CatoxidesBattleRebuildConstants.MODID)
                .resolve("sable-weight.json");
    }

    private static void writeTemplateIfMissing() {
        Path file = configFile();
        if (Files.exists(file)) {
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, TEMPLATE, StandardCharsets.UTF_8);
            LogManager.serverInfo(TAG, "Created %s", file);
        } catch (IOException e) {
            LogManager.serverWarn(TAG, "Cannot create %s: %s", file, e.getMessage());
        }
    }

    private record Expected(String block, int honeyLevel, double mass) {
    }

    private static final class CustomEntry {
        private final String selector;
        private Double baseMass;
        private final Map<BlockStateConditionSet, Map<ResourceLocation, Object>> overrides = new LinkedHashMap<>();

        private CustomEntry(String selector) {
            this.selector = selector;
        }

        private PhysicsBlockPropertiesDefinition build(int priority) {
            ExtraCodecs.TagOrElementLocation parsed = selector(this.selector);
            if (parsed == null) {
                return null;
            }
            Map<ResourceLocation, Object> properties = this.baseMass == null
                    ? Map.of()
                    : Map.<ResourceLocation, Object>of(MASS, this.baseMass);
            Optional<Map<BlockStateConditionSet, Map<ResourceLocation, Object>>> overrides =
                    this.overrides.isEmpty() ? Optional.empty() : Optional.of(this.overrides);
            return new PhysicsBlockPropertiesDefinition(parsed, priority, properties, overrides);
        }
    }
}
