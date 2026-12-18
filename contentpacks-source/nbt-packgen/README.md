# nbt-packgen

MC 1.21.1 / NeoForge 21.1.241（**20261214 实例专属**）的纯数据 ContentPack：结构 NBT 覆盖、战利品表引用改写、试炼笼/宝库引用、怪物持枪。构建产物 `nbt-packgen.jar` 由主 mod 的内容包加载器自动挂载 `data/`（`required=true`，不需要 `pack.mcmeta`，不需要再往世界 `datapacks/` 里放 zip）。

## 目录

| 路径 | 作用 | 进 jar |
|---|---|---|
| `MANIFEST.MF` | ContentPack 声明（纯数据包，无 `Module-Entry`） | 转为 `META-INF/MANIFEST.MF` |
| `build.gradle` | 复用 `../contentpack.gradle` 的共享构建约定 | 否 |
| `data/` | 生成产物：结构 NBT / `processor_list` / loot table | 是 |
| `generator/` | Python 生成链（可重跑、可扩展；见 `generator/README.md`） | 否（`build.gradle` 排除 `generator/**`） |
| `README.md` | 本文件 | 否 |

## 数据内容（20261214 全链生成）

| 阶段 | 作用 |
|---|---|
| `extract` | 从 `20261214/mods/*.jar` 提取结构 NBT；排除 `minecraft`；列 `structures/` 归一到 `structure/`；不可解析的 NBT 记录并跳过 |
| `repair` | 未压缩 NBT 强制 gzip；idas `processor_list` 去 `spawner_randomizing_processor`；空笼补实体 |
| `containers` | 试炼笼 `loot_tables_to_eject` 引用、宝库 `loot_table` 引用；生成 `combo108` spawner 表 |
| `content` | 拷入 lootcombo 内容基线（179 张，参考包 v8.2-preview2）与 2 张 `combo108` 表（`t6_basic_pool` / `t6_loot_pool`）；已存在的同名文件优先 |
| `chests` | 箱子 `LootTable` 改写为 `lootcombo:chests/{theme}_x_t{tier}_{class}` |
| `arm` | 按结构 tier 给生物写 TACZ 枪（`HandItems` + `ammo_amount`）；结构 T1→枪 T0 起，枪表由 sagittarius 科技树导出 |
| `validate` | 机械断言；loot 引用按「输出包自身 ∪ 可选 `reference_pack`」校验，缺失直接失败 |
| `package` | `target: contentpack`：只校验 `MANIFEST.MF` 与 `data/`，不产 zip；jar 交给 Gradle |

## 使用

```powershell
# 全链生成（输出到本包 data/；报告在 generator/reports/）
cd contentpacks-source\nbt-packgen\generator
D:\AI\miniconda\python.exe run.py -c configs\20261214.json

# 单阶段 / 续跑 / 换输出目录
D:\AI\miniconda\python.exe run.py -c configs\20261214.json --only arm
D:\AI\miniconda\python.exe run.py -c configs\20261214.json --from repair
D:\AI\miniconda\python.exe run.py -c configs\20261214.json --output D:\x

# 构建内容包 jar → contentpacks\nbt-packgen.jar
cd ..\..\..
.\gradlew.bat :packs:nbt-packgen:contentpackJar

# 单包游戏校验
.\scripts\validate-game.ps1 -Phase data -Pack nbt-packgen
```

依赖：Python 3 + `nbt`（本机 `D:\AI\miniconda\python.exe`）。

## 部署到 20261214

1. 把 `contentpacks\nbt-packgen.jar` 复制到 `D:\喵喵\PCL\.minecraft\versions\20261214\contentpacks\`；
2. 启动游戏：加载器扫描 `contentpacks/*.jar` → 识别 `Module-Type: contentpack` → 构造纯数据 `Pack` 并作为 `SERVER_DATA` 挂载（`required=true`，位置 `TOP`）；
3. 旧的手动数据包 `saves\<世界>\datapacks\override_datapack_packgen_20261215.zip` 应摘掉（内容与新内容包重复），对应的 `level.dat` `DataPacks.Enabled` 旧 id 也要清掉。

## 依赖

- **主 mod 契约**：`Module-Requires: catoxidesbattlerebuild>=0.2.0`（`MANIFEST.MF`）。另外宿主 `ContentPackDataValidator` 的 NBT 配额必须 ≥ 本包数据的最大结构（当前 512 MB/文件，见 `20261214` 数据：10 个结构超过旧 16 MB 配额，最大 `space_station` 解压 217 MB）；旧宿主（16 MB 配额）会在 data 预检阶段把整包隔离。
- **外部 mod 依赖（暂未声明，待后续补）**：本包数据只面向 20261214 实例（MC 1.21.1 / NeoForge 21.1.241）：
  - 枪：TACZ 1.1.8 + `tacz_default_gun` + `ClassicRCCRP 1.1.6` 枪包（`ccrp` / `classicr` 命名空间）；怪物持枪 AI 由 `allmobstacz` 提供；
  - 结构 NBT 的命名空间来自 20261214 `mods/` 里的结构 mod（参见 `data/` 子目录与 `generator/reports/extract.json` 的 `by_namespace`）；
  - 缺失结构 mod 时对应命名空间只是死文件（无害）；在 mod 依赖语义定下来之前，不写 `Module-Mod-Requires` / `Module-Mod-Optional`。
- **参考内容（不是运行时依赖）**：`generator/configs/20260714.json`、`generator/configs/20261215.json`、`generator/analysis/**`、`data/lootcombo/**` 的来源基线（v8.2-preview2）。
  - v8.2 基线 lootcombo 里引用 1214 不存在物品的表（`kubejs:press_mold_*` / `unrepaired_*`、`upgrade_aquatic:thrasher_tooth`、`ends_delight:purpur_knife` 等）已由宿主 mod 在资源加载阶段处理：`LootTableSanitizingPackResources` / `LootTableItemSanitizer` 在 Minecraft 解析 loot_table 之前删除缺失物品的掉落条目（其余保留），按表打 `ContentPackLoot` ERROR 日志，不再丢整张表。仅覆盖 ContentPack 挂载的 loot_table；mod 自带包（idas 5 条 / hollowmarch 2 条解析失败）不在范围。需要宿主含该清洗逻辑的新构建（本包验证用宿主 `B0E22F901658`）。

## 迁移到别的实例

生成链不含写死的实例路径（路径全在配置里）。迁移步骤：

1. 复制 `generator/configs/20261214.json` 为 `configs/<新实例>.json`，改 `instance`、`mods_dir`、`gunpack_roots`；
2. 按新实例 mod 集合重新生成/裁剪 `generator/inputs/building_tier.csv`（结构评级）与 `generator/inputs/chest_map.json`（原表→档位映射）；
3. `generator/inputs/guns.json` 由 `generator/export_guns_from_tech_tree.py` 从 `contentpacks-source/sagittarius-pack/techs/tree.json` 导出（当前 81 把、T0..T5）；`generator/inputs/loot_content/`（lootcombo 内容基线）与实例无关，可继续用；
4. 跑全链 `run.py -c configs/<新实例>.json`，再构建 jar；
5. 旧实例的 `20260714` / `20261215` 配置继续保留作参考。
