# 0.2.5 — 子池预览再嵌套一层 + 删除掉落表

## 结构页

- ref 的「展开预览」里，直接子池可以再展开**一层**（只读，不继续往下）：
  - 预览显示子表里的 `minecraft:loot_table` 引用（去重、保持出现顺序），带「展开 / 收起 / 打开」；
  - 展开后的第二层只显示子表摘要、物品名和跳转，不再列出第三层，避免把整棵图铺满。
- 右上角新增 **删除此表**（`btn ghost danger`）：
  - 删除当前 `data/<ns>/loot_table/**/*.json`，确认框会提示「其它表引用它会留下悬空引用」；
  - 不自动清理引用（共享子池的引用应由用户决定）；
  - 删除后：有历史就返回上一张表，否则关闭编辑器并刷新左侧列表。

## API

- 新增 `lootTable:delete` IPC + `window.api.deleteLootTable(packDir, rel)`；
- 只允许 `loot_table/` 下的普通文件，路径仍走 `lootTableResolve`；
- 删除后顺手清空的分级目录（停在 `data/` 之前）。

## 测试

- `ipcChannels` 8/8、`preloadKeys` 2/2、`i18nCoverage` 5/5、`lootTree` 15/15、`lootStats` 24/24、`layoutResilience` 9/9；
- 用临时 CPE 页面验证：父表 → 子表 ref 展开 → 子表里的孙表 ref 再展开一层，孙表内容只读显示；
- 同一页面点击「删除此表」：确认 → `deleteLootTable` 收到完整的
  `data/sagittarius/loot_table/chests/parent.json`，编辑器关闭。
