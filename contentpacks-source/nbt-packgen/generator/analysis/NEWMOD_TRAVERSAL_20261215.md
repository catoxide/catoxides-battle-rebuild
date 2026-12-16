# 新增 mod 结构遍历（20261214，2026-12-15）

> 目的：把新增 mod 结构里的 LootTable 引用加进「箱子稀有度」表，状态=尚未标定。

| 命名空间 | 结构文件数 | 含 LootTable 的文件 | LootTable 引用处数 | 唯一定位数 |
|---|---|---|---|---|
| revampedvillages | 434 | 228 | 420 | 24 |
| terralith | 173 | 81 | 121 | 48 |
| grim_kingdoms | 142 | 107 | 711 | 42 |
| legendary_monsters | 72 | 39 | 70 | 14 |
| jvs | 43 | 31 | 116 | 13 |
| shellbound_for_airship | 19 | 7 | 9 | 9 |
| catoxidesbattlerebuild | 9 | 0 | 0 | 0 |
| hostile_skies | 6 | 0 | 0 | 0 |
| let_it_walk | 1 | 0 | 0 | 0 |
| **合计** | 899 | 493 | 1447 | 137 |

## 解析失败（2 个）
- jvs:structure/stonehenge: Error -3 while decompressing data: incorrect data check
- jvs:structure/villager_balloon: Error -3 while decompressing data: invalid distance too far back