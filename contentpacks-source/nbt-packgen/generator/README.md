# nbt-packgen generator

位于 ContentPack `contentpacks-source/nbt-packgen/` 内的 Python 生成链，负责产出本包的 `data/`。
当前唯一活动目标实例：**20261214**（`configs/20261214.json`）；旧配置 `configs/20260714.json`、`configs/20261215.json` 与 `analysis/` 只作参考内容。

依赖：Python 3 + [`nbt`](https://pypi.org/project/NBT/)（本机 `D:\AI\miniconda\python.exe`）。

## 快速开始

```powershell
cd contentpacks-source\nbt-packgen\generator
D:\AI\miniconda\python.exe run.py -c configs\20261214.json                 # 全链（输出到 ..\data）
D:\AI\miniconda\python.exe run.py -c configs\20261214.json --only extract  # 单阶段
D:\AI\miniconda\python.exe run.py -c configs\20261214.json --from arm      # 从某阶段续跑
D:\AI\miniconda\python.exe run.py -c configs\20261214.json --output D:/x   # 换输出目录
```

`arm` 是确定性的（固定 seed、按路径排序），但已持枪的实体会跳过；所以**改枪表/种子后请从 `--from extract` 重跑**，不要只重跑 `--only arm`。其余阶段可单独重跑。

## 目录

| 路径 | 作用 |
|---|---|
| `run.py` / `nbtgen/` | 生成链本体 |
| `configs/20261214.json` | **活动配置**（输出 = 内容包根，注意 `output` 是包根而非 generator） |
| `configs/20260714.json`、`configs/20261215.json`、`configs/guns-20260714.json`、`configs/chest_map-bootstrap-20260714.json` | 参考（历史配置，不参与活动链） |
| `export_tier_from_excel.py` | 把标定 Excel「建筑评级」导出为 `inputs/building_tier.csv`（跳过 Deprecated；未标定行 normalized_tier 留空） |
| `inputs/building_tier.csv` | 结构评级；当前由 `export_tier_from_excel.py` 从标定 Excel 导出（`export_final` 的旧 588 行为原输入，现 Excel 已结构级化） |
| `inputs/chest_map.json` | 箱子原表 → 档位映射（v8.2 反推，574/625 张表） |
| `export_guns_from_tech_tree.py` | 从 `contentpacks-source/sagittarius-pack/techs/tree.json` 导出 `inputs/guns.json`（T0..T5） |
| `inputs/guns.json` | 枪 → tier 表（当前由科技树导出，81 把，含 T0；heavy/sniper/lmg 过滤器见文件） |
| `inputs/loot_content/data/...` | lootcombo 179 张 + v8.2 独有 2 张 combo108 表（从 v8.2-preview2 固化的内容基线） |
| `analysis/` | 历史审计/对账脚本与报告（参考；路径多指向 20260714/temp） |
| `reports/` | 运行报告（gitignore，不进包） |

## 阶段

| 阶段 | 输入 | 输出 | 断言/行为 |
|---|---|---|---|
| `extract` | `mods_dir/*.jar` | `data/<ns>/structure/**/*.nbt` | 排除 `minecraft`；`structures→structure`；先解压再按 NBT 结构校验（`nbtio.validate_structure`，对齐宿主预检逻辑、不构造对象），解压失败/结构不完整（如 jvs `villager_balloon`、`stonehenge`）的记入 `unparseable_skipped` 并跳过 |
| `repair` | 上一步输出 | 原地 gzip；`data/idas/worldgen/processor_list/*.json` | idas processor 去 `spawner_randomizing`；空笼补实体 |
| `containers` | NBT + jar loot_table + tier CSV | NBT eject/vault 引用；`data/combo108/loot_table/spawner/*.json` | 试炼笼 eject / 宝库表；**未标定**（tier 匹配不到）的结构跳过、保留原表，记录在 `reports/containers.json` 的 `unrated_spawner_files` / `unrated_vault_files` |
| `content` | `inputs/loot_content/`（或配置的 `content.baseline_dirs`） | 拷入 `data/` 缺失文件 | 输出包已有同名文件（如本链生成的 combo108 表）优先 |
| `chests` | NBT + 箱子映射 + tier CSV | NBT `LootTable` 引用；`reports/chest_manifest.json`；`reports/chest_rewrites.json`（逐文件原始→目标，及未标定跳过明细） | 没映射时只出模板不改 NBT；**未标定**（tier 匹配不到）不替换、保留原表 |
| `arm` | NBT + 枪包 + `guns.json` | NBT `HandItems` | GunId 已注册；弹匣 = `ammo_amount`；只武装生物；结构 T0/未标定不武装，T1→枪 T0、T2→枪 T1 … |
| `validate` | 全输出 | `reports/validate.json/.log` | RAW/解析失败/非生物持枪/坏 GunId/空 eject/空 vault；loot 引用按「输出包自身 ∪ 可选 reference_pack」校验，缺失即失败；未标定结构的原样空 eject/空 vault 只计数（`unrated_*`）不判错 |
| `package` | 全输出 + `MANIFEST.MF` | `reports/package.*` | `target: contentpack` 时只校验内容包源（`Module-Type: contentpack`、`Module-Name`、无 `Module-Entry`、`data/` 存在）；旧配置缺省 `target: zip` 保留旧 zip 行为 |

### tier 未标定语义（2026-12-17）

- `TierTable.match()` 未命中（结构不在 `tier_csv`、或该行 normalized_tier 为空/非法）返回 `None`：`containers` / `chests` / `arm` 都跳过 tier 相关改写，**保留原表，不做 T0 兜底**。
- `无评级` 是显式标定，仍按 T0；`T0`..`T6` 按值。
- 标定 Excel 里新结构填好 tier 后执行 `python export_tier_from_excel.py`，再重跑生成链（建议从 `extract` 全跑，保证 containers/chests/arm 同步）。
- 带 `structure/` 前缀的结构级键（Excel 写法 `ns:structure/...`）走**严格全路径匹配**，不参与旧 588 建筑组键的组件通配；否则同目录结构会互相串 tier。

## 配置

活动配置见 `configs/20261214.json`，相对路径以配置文件所在目录为基准：

- `instance`、`mods_dir`：20261214 实例与其 mods 目录；
- `output`：内容包根（`../..` → `contentpacks-source/nbt-packgen/`），生成 `data/`；
- `reports_dir`：`../reports`（输出目录之外，不进包）；
- `tier_csv`、`gunpack_roots`、`gun_tiers_file`、`chests.mapping_file`；
- `content.baseline_dirs`：内容基线目录（默认 `../inputs/loot_content`）；
- `chests.reference_pack`：可选；活动配置不设，validate 直接以输出包自身为准；
- `rules`：trial_spawner / vault / arm / idas 规则；活动配置 `arm.min_structure_tier=1`、`gun_tier_offset=-1`（结构 T1→枪 T0，T2→T1 …，T5→T4；结构 T0/未标定不武装）；
- `package.target`：`contentpack`（活动配置）或 `zip`（旧行为）。

### 枪械注册

`GunId` 以枪包 `data/<ns>/index/guns/<path>.json` 为准；弹匣按 index 的 `data` 字段解析到 `data/<ns>/data/guns/<path>.json` 的 `ammo_amount`。`ccrp:m110` 指向 `sr25_data`，不能猜 `<id>_data.json`。

### 枪械 tier（2026-12-17）

- 枪表来自 `sagittarius-pack/techs/tree.json`（科技树节点 `tier` 0..5，共 81 把）：执行 `python export_guns_from_tech_tree.py` 重新导出 `inputs/guns.json`。
- 过滤器：`heavy` = 旧重武器中仍在树里的（当前 `tacz:minigun`）；`sniper` = 旧狙击/精确射手仍在树里的 + 树里类别「狙击枪」；`lmg` = 旧轻机枪仍在树里的 + 树里类别「机枪」，排除 heavy。
- 科技树现在有 T0（4 把）；`arm` 的 `min_structure_tier` 为 1，结构 T1 抽 T0 枪池。

### 箱子映射（后补）

`chests.mapping_file` 接受：

```json
{
  "table_class": {
    "ati_structures:chests/vegetation": "treasure",
    "ati_structures:chests/slime": "basic"
  },
  "namespace_theme": {
    "cataclysm": "nether",
    "upgrades_aquatic": "sea"
  },
  "default_theme": "normal",
  "target_pattern": "lootcombo:chests/{theme}_x_t{tier}_{class}"
}
```

`loot_tier_map.json`（`class: barrel|precious|treasure`）可直接作为 `table_class` 来源，`barrel→basic`、`precious→loot`。没有映射时，`chests` 只产出清单 `reports/chest_manifest.json` 和待填模板 `reports/chest_map.template.json`，不改 NBT。

箱子档位在 v8.2 里不是按方块或命名空间统一分配的（抽样 111 个文件里 43 张表出现多档），所以只能外部映射，不能从 NBT 规则反推。`configs/chest_map-bootstrap-20260714.json` 是 v8.2 抽样反推的**部分**映射（158/625 张表），仅用于对照。

## 迁移到别的实例（保留能力）

1. 复制 `configs/20261214.json` → `configs/<新实例>.json`，改 `instance`、`mods_dir`、`gunpack_roots`；
2. 按新实例 mod 集合重新生成/裁剪 `inputs/building_tier.csv` 与 `inputs/chest_map.json`；
3. `inputs/guns.json` 与 `inputs/loot_content/` 与实例无关，可继续用；
4. 全链跑完后在仓库根构建 jar：`gradlew :packs:nbt-packgen:contentpackJar`。

## 与 v8.2 的对账（2026-12-15 历史轮，基于 20260714 输入）

- `extract`：5805 NBT（6311 唯一 − 506 `minecraft`；160 个 plural/singular 重复取 singular）。
- `containers`：114 笼、166 个新格式 config、31 个旧/无格式、32 张 `combo108:spawner/*` 表、73 个 vault。
- `repair`：21 个 idas `processor_list`。
- `arm`：v8.2 为 1710 把枪（写死 30 发）；本链为 1921 个实体，弹匣按枪型（`ammo_hist` 见 `analysis/compare_v82.py`）。
- `chests`：v8.2 有 1645 个文件引用 `lootcombo:chests`；本链用部分 bootstrap 时为 290 个，补齐映射后会覆盖。
- `analysis/compare_v82.py` 可复跑上述对账（结构集合、eject、vault、枪/弹匣、箱子文件数）。

20261214 全链结果见 `reports/` 与包根 `../README.md`。

## 不纳入

以下是一次性/已废弃做法，刻意没有移植：

- 旧 CSV `工作簿2 (3).csv`（合并条目匹配不到 heavenly）。
- 手写 `NO_LT` 宝库文件表（改为按结构 tier 补）。
- 逐文件补丁脚本（`fix_prefix_81`、`flat_molds`、`retarget_vault_t6` 等）——规则已进阶段/配置。
- 掉落表内容生成（`lootcombo` 179 张表）——另一条线；本链以 `inputs/loot_content/` 内容基线引用。
