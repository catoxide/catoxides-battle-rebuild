# 标定 Excel 公式联动（2026-12-17）

`BUILDING_CALIBRATION_20261215_v2.xlsx` 已改成公式联动（脚本 `make_calibration_formulas.py`，可重跑；已用 Excel 实算并把缓存值一起保存）。

## 联动关系

- **建筑评级**（输入源）：编辑 `normalized_tier` 或 `状态` 后自动生效。
- **箱子稀有度**：
  - `B tier` = 公式查 `建筑评级.normalized_tier`（先精确匹配 `building`；新命名空间的 `ns:structure/...` / `ns:structures/...` 行通过隐藏 sheet `建筑组映射` 回退到建筑组 `ns:<第一层目录>`，再查）。
  - 箱子自身的原始标定只有 `D worth` 三档（basic/loot/treasure）和 `E 状态`；没有手填 tier。
  - 追加隐藏列 `F 建筑组(helper)`。
- **总集**：
  - 前 3501 行与「箱子稀有度」同序：`A building`、`C 原掉落表`、`D class(=箱子稀有度的 worth 三档标定)`、`H 箱子行状态` 都引用箱子稀有度同序行；后 173 行是无箱子的建筑行（来自建筑评级）。
  - `B tier` 查建筑评级（精确→建筑组回退）。
  - `E theme` = 箱子 namespace 查 `namespace_theme`（缺省 default_theme）。
  - `F 新掉落表` = 最终计算：`target_pattern` 代入 theme、tier、**箱子稀有度三档 worth**（D 列）。不再等待 chest_map 更新。
  - `G 解析状态` = 与 `build_master_sheet.py` 同口径（含 `tier无法解析`/`未鉴定`/`未映射表(chest_map缺)`/`class不一致(chest_map=...)`/`tier0`/`可解析`），其中 chest_map class 来自隐藏列 `J chest_map_class(helper)`，只做一致性告警。
  - `I 建筑评级` = 查建筑评级状态（精确→建筑组回退；找不到为 `-`）。
  - 隐藏辅助列：`J chest_map_class(helper)`（查 `参数` sheet 的 table_class）、`K tier_n(helper)`（T0-T6→0-6，无评级→0）、`L 建筑组(helper)`。
- 隐藏 sheet：
  - `参数`：来自 `generator/inputs/chest_map.json`（A:B = table_class，D:E = namespace_theme，H1 = default_theme，H2 = target_pattern）。
  - `建筑组映射`：building → 建筑组。

## 实测联动（Excel 重算验证）

- 改 `建筑评级` 的 `idas:ancient_mines` → T5：`箱子稀有度` 对应行 tier 与总集全部变 T5。
- 改新命名空间组 `revampedvillages:desert` → T4：`箱子稀有度` 中 `revampedvillages:structure/desert/...` 58 行全部自动变 T4，总集 tier/新掉落表跟着算。
- 改箱子稀有度 `worth`：总集 D 列跟着变，新掉落表按 worth 重算；若与 `chest_map` 不一致，解析状态显示 `class不一致(chest_map=...)`（chest_map 缺则该箱表显示 `未映射表(chest_map缺)`，但新掉落表仍按最终 worth 算）。
- 公式版与原静态快照逐格对比（Excel 重算后）：除两处有意的改进/变化外全部一致，无 `#N/A` 等错误：
  - 总集 `建筑评级` 列新命名空间行从 `-` 变为组状态（如 `尚未标定`）；
  - 总集 `新掉落表` 127 行在原 `chest_map` 缺失/不一致、但 worth 已标定且 tier 可解析的行上，现在按最终 worth 给出表名。

## 注意事项 / 局限

- 总集的行集合是快照（3501 个箱子行 + 173 个无箱子建筑行）；新增/删除建筑或箱子行不会自动增删总集行，需要重跑刷新脚本。
- 总集前 3501 行按**行号**引用箱子稀有度；不要在箱子稀有度中间插行或单独排序，否则引用错位。
- `build_master_sheet.py` 仍会生成静态快照并覆盖总集（会把公式冲掉）；`update_calibration_excel_20261216.py` 会重建整个工作簿（同样会冲掉公式）。改完这两者后若要恢复公式联动，重跑 `make_calibration_formulas.py`。
- 公式版用 Excel 重新计算并保存过（带缓存值）；若只用 openpyxl 重存公式版，缓存值可能丢失，打开 Excel 后重算即可。

## 清理旧 v2 占位引用（2026-12-17）

`minecraft:chests/tier_N` 不是原版箱子表，是 20260714 v2 时代 `convert_trial_vault.py` 把 **vault 宝库**方块转成 chest 时写入的占位 LootTable（`v2_engine.py` TIER_TABLES 同源）；`integrated_stronghold:dispensers/maze` 是同期死引用。1214 现包 NBT 里 0 处，当前宝库走 `containers` 阶段（`config.loot_table` → `lootcombo:material/t{t}_loot`），不进箱子稀有度。

清理（脚本 `cleanup_stale_chest_rows.py`，幂等）：
- 工作簿：`箱子稀有度` / `总集` 各去掉 15 行（对应建筑还有其他真实箱子行的占位行）；剩下 3 个只有占位行的建筑改为无箱子行（清空 chest/worth）：`nova_structures:trident_trials_monument`（已审阅-不改；现包只有 vault/trial_spawner 没有 chest）、`biomeswevegone:bog_trial` 与 `joshie:prismarine_trial_chamber`（Deprecated）。
- 清理后：箱子稀有度 3486 行、总集 3659 行（3486 + 173 无箱子建筑）；无任何 `minecraft:chests/tier_*` / `dispensers/maze`；公式重算后 0 错误。
- CSV：`BUILDING_CHEST_PAIRS_pruned_20261215.csv` 1320→1304、`BUILDING_CHEST_PAIRS_20260714_original.csv` 1355→1337（去掉同一批 chest 行；`inputs/chest_map.json` 本来无这些 key）。

## 建筑评级改为结构（NBT 模板 id）粒度（2026-12-17）

用户要求按结构粒度（所有 loot table 都要看，包括考古等）。脚本 `convert_rating_to_structure_granularity.py`：

- 删除「建筑评级」里的 173 个新命名空间目录组行（`terralith:regular` 等），
- 补入「箱子稀有度」中所有建筑键的结构级行（899 个 `ns:structure/...`；其中 680 个新包结构 → 尚未标定，219 个 Deprecated：2 个 jvs 坏 NBT + 217 个 revampedvillages `structures/` 重复行），
- 保留旧 588 已标定 + 36 旧 Deprecated 建筑组。最终「建筑评级」**1523 行**，与「箱子稀有度」的 1523 个 unique building **完全 1:1**，公式精确匹配；
- 「总集」删掉 173 行无箱子建筑补行，现为 **3486 行**，与「箱子稀有度」同序 1:1；
- 公式重算后 0 错误；`terralith:structure/regular/desert_outpost` 等现在直接在「建筑评级」有行（尚未标定），填 tier 后该结构所有 loot 行的 tier/新掉落表自动更新。
- 考古表（如 `minecraft:archaeology/desert_pyramid`）按用户要求保留在箱子稀有度/总集里。

## 只保留有 loottable 的新结构 + revampedvillages 全标不更改（2026-12-17）

脚本 `filter_new_structures_to_loottables.py`：

- 新命名空间结构（building 含 `:structure/` 或 `:structures/`）里，没有任一 loot table（chest 全空或只有 `(解析失败)`）的 406 个结构全部删除（单数 303 + `structures/` 重复 103），建筑评级 / 箱子稀有度 / 总集同步删 406 行；旧的 588 已标定 + 36 旧 Deprecated 组保留（含旧无箱子 gap 行）。
- revampedvillages 有效（`revampedvillages:structure/...`）结构共 114 个 / 210 行，建筑评级状态与箱子稀有度状态统一改为 `已审阅-不改` → 总集解析状态 `不更改`、新掉落表留空；`revampedvillages:structures/...` 的 114 个历史重复结构仍是 `Deprecated`。
- 结果：建筑评级 **1117 行**（已标定 588 / 尚未标定 265 / Deprecated 150 / 已审阅-不改 114）；箱子稀有度与总集各 **3080 行**，building 1:1（1117 个）；公式重算 0 错误。



