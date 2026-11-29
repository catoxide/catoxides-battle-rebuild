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