# legacy/ — 旧 KJS 目录时代的蓝图/钻头（不注册，仅存档）

2026-11-27 从 `tech-tree-pack` 迁出，来源是更早的 KJS `GUN_PARTS` catalog（旧 id 体系）。
当前 **不参与构建、不注册物品**（核心只扫描 `items/` 一级目录，这里不在其中）。

- `items/`：124 张蓝图 + 24 个钻头，共 148 个物品定义。
- `models/`：与之一一对应的 148 个物品模型。

它们在新科技树里**零引用**（`techs/tree.json`、`gunsmith-pack`、`src/`、包代码都没有用到），
且 id 与现行部件对不上（例如 `auto_9mm_blueprint`、`barrel_12g_drill` 都没有同名部件）。

保留原因：蓝图印刷/钻头制作功能后续要用这份名单做对照。**不要直接拷回 `items/`**——
需要时按现行部件重新推导 id 与等级，再生成新物品。

贴图仍在 `../assets/sagittarius/textures/item/`：`blueprint_t1..t5.png`、`drill_t1..t5.png`。

## loot_table/ — 旧掉落表（不加载，仅存档）

2026-12-07 从 `data/sagittarius/loot_table/` 移出，原因都是「不符合现行掉落理念 / 已无引用」：

- `blueprint/bolt|drill|frame|mold/`：旧 KJS `GUN_PARTS` 时代的枪械部件蓝图表，条目指向
  `kubejs:*_blueprint`（这些物品只在 `legacy/items/`，未注册），且没有任何表/结构/代码引用。
- `standard/template`：0 池空表；曾被 108 个宝箱当占位引用，并挂 `set_count` 空操作。
- `unique/*`：0 池空占位表（含 `unique/t6`）；T3-T5 宝箱曾引用，但不产出任何东西。

处理方式：宝箱里指向这些空表的引用已删除；表本身移到本目录。需要恢复时从 git 历史取，
不要直接拷回 `data/`（它们会重新被加载并制造空引用）。

> T6 档位**保留**，不在这里：`material/t6_*` 与 `chests/*_x_t6_*` 已于 2026-12-07 按 T5
> 复制到 `data/sagittarius/loot_table/`，作为 T6 的占位内容；T6 unique 暂不建空表，
> 等有实际独特物品再建。
