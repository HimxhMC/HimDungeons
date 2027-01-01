# HimDungeons

> 让房间自己决定怎么拼 —— 任意尺寸、任意形状、任意门位、原生三维，还能脚本化。
>
> Let the rooms decide how they connect — any size, any shape, any door position, native 3D, and scriptable.

**最新版本、更新日志与问题反馈 / Latest release, changelog & issues:** [Releases](https://github.com/HimxhMC/HimDungeons/releases) · [Issues](https://github.com/HimxhMC/HimDungeons/issues) · [HimDSL](https://github.com/HimxhMC/HimDSL/wiki)

---

## 为什么选 HimDungeons？· Why HimDungeons?

传统地牢插件要求你把房间做成尺寸统一、网格对齐、门在固定位置的模块，否则拼不起来。你花几个小时搭出一个漂亮的 L 形房间，结果发现门必须在北墙正中央——形状一改，图纸就废了。

Most dungeon plugins demand that you pre-build rooms in uniform sizes, grid-aligned, with doors in fixed positions, or they simply won't connect. You spend hours crafting a beautiful L-shaped room, only to discover that doors must be centered on the north wall — change the shape, and your blueprint is dead.

HimDungeons 的思路完全不同：房间自己声明门在哪里、朝向哪里，算法负责找到两个房间的正确旋转和偏移把它们拼起来。你只要搭你想搭的，剩下的交给生成器。

HimDungeons takes a fundamentally different approach: each room declares where its doors are and which way they face, and the algorithm figures out the correct rotation and offset to stitch any two rooms together. You build what you want — the generator handles the rest.

| 能力 / Capability | 传统地牢插件 / Typical Plugins | **HimDungeons** |
|---|---|---|
| 房间尺寸 / Room size | 必须统一 / Must be uniform | 任意 / Any |
| 房间形状 / Room shape | 多为矩形网格 / Mostly rectangular | 任意 / Any |
| 门的位置 / Door position | 固定墙面 / Fixed walls | 任意坐标 / Any coordinate |
| 门的大小 / Door size | 1×1 或固定 / 1×1 or fixed | 任意 / Any |
| 垂直拼接 / Vertical stacking | 极少支持 / Rarely | 原生三维 / Native 3D |
| 房间文件夹 / Room folders | 平铺强制前缀 / Flat with prefixes | 任意子目录 / Any subdirectory |
| WorldEdit | 强依赖 / Hard dependency | 无依赖 / None |
| 异步加载 / Async loading | 常卡主线程 / Often blocks main thread | 世界池 + 分刻批处理 / World pool + tick-batched |

---

## 功能总览 · Feature Overview

| 模块 / Module | 能力 / Capabilities |
|---|---|
| 生成内核 / Generator | 门锚点双向匹配、四向旋转、原生三维、AABB 防重叠、可选 BFS 连通性校验、世界池复用、异步生成、NMS 快速粘贴、房间/装饰全局次数约束、分支前瞻回溯、死路修复与连接走廊 / Bidirectional door anchoring, 4-way rotation, native 3D, AABB overlap prevention, optional BFS connectivity check, world pool reuse, async generation, NMS fast paste, global count constraints for rooms/decorations, branch lookahead with backtracking, dead-end fixing and connecting corridors |
| 目标系统 / Objectives | 统一条件列表：破坏/放置/交互/实体/背包/方块状态/回出生点/Boss；AND/OR、顺序/并行、随机次数、房间与房间类型限定、按条件动态生成 Boss、橙色 BossBar、生成后目标定位 / Unified condition list: break/place/interact/entity/inventory/block state/return to spawn/Boss; AND/OR, sequential/parallel, random counts, room and room-type restrictions, dynamic Boss spawning per condition, orange BossBar, post-generation objective locating |
| 玩法 / Gameplay | 多人组队、计时与倒计时警告、超时动作、失败惩罚、存档点/重生模式、Boss 与分阶段、战利品表、奖励与首通加成、按人数缩放、原版 GameRule 覆盖、导航指南针与 ActionBar 距离、地牢商店与地牢限定合成表 / Multiplayer teams, timer and countdown warnings, timeout actions, failure penalties, checkpoints/respawn modes, Boss and phases, loot tables, rewards and first-clear bonus, party-size scaling, vanilla GameRule overrides, navigation compass and ActionBar distance, in-dungeon shops and dungeon-restricted recipes |
| 商店与合成表 / Shops & Recipes | 地牢内商店（`dungeonInstance.shops.*`）：Vault / PlayerPoints / 经验 / 物品四种货币、多物品奖励、买/卖价格、经验返还、买多阶梯折扣、批量交易、Dialog 与箱子双界面、`/dg shop`；地牢限定合成表（`dungeonInstance.recipes.*`）：工作台有序/无序、熔炉、烟熏炉、高炉、营火、切石机、锻造台，注册原版配方保留原版进度 UI，仅地牢内生效；编辑即时写盘，商店重开生效、配方下次进本生效 / In-dungeon shops (`dungeonInstance.shops.*`): vault/points/exp/item currencies, multi-item rewards, buy/sell prices, exp refund, tiered bulk discounts, bulk trading, Dialog and chest UIs, `/dg shop`; dungeon-restricted recipes (`dungeonInstance.recipes.*`): shaped/shapeless workbench, furnace, smoker, blast furnace, campfire, stonecutter, smithing table, registered as vanilla recipes to keep vanilla progress UIs, active only inside the dungeon; edits write immediately, shops apply on reopen and recipes on next dungeon entry |
| 编辑器 GUI / Editor | 箱子 GUI + Paper 原生 Dialog 编辑器、顶部窄翻页与紧凑条目、Footer 固定按钮、内联配置表单与多参数添加表单（房间选择器、门朝向预填）、实例修改页 4 页签、GameRule 搜索、返回/退出自动保存、脚本列表与多行高亮编辑器、读取主手/快捷栏前先退出 GUI、ViaVersion 旧客户端自动回退；房间/门/箱子/出生点/装饰/商店/合成表/列表/映射表/脚本/打包/开放平台全可视化 / Chest GUI + Paper native Dialog editor, top compact pagination and entries, pinned footer buttons, inline config forms and multi-parameter add forms (room picker, facing guess), 4-tab instance edit page, GameRule search, auto-save on back/exit, script list and multi-line highlighted editor, leaves the GUI before reading hand/hotbar items, auto-fallback for older ViaVersion clients; full visualization for rooms/doors/chests/spawn points/decorations/shops/recipes/lists/mapping tables/scripts/packaging/open platform |
| HimDSL 脚本 / Scripting | 内置脚本运行时（有原生 HimDSL 插件时自动休眠）、结构体/构造链/继承/泛型/强制转换、`print`/`say`/`runcmd` 等内置函数、地牢启动自动运行 `<dungeon>/code`、服务器启动运行 `onServerLoad.himdsl` / Built-in script runtime (auto-dormant when native HimDSL plugin is present), structs/constructor chaining/inheritance/generics/casts, built-in functions such as `print`/`say`/`runcmd`, auto-run `<dungeon>/code` on dungeon start, run `onServerLoad.himdsl` on server start |
| 多插件生态 / Providers | MythicMobs 4.x/5.x、Slimefun、ItemsAdder / Mimic 自定义方块、Vault、PlaceholderAPI、Parties 快照导入、自带队伍系统 / MythicMobs 4.x/5.x, Slimefun, ItemsAdder / Mimic custom blocks, Vault, PlaceholderAPI, Parties snapshot import, built-in party system |
| 开放平台 / Open Platform | 从 GitHub Releases 搜索/下载第三方地牢包，直链优先 + API 回退、多线程 Range 分段下载与断点续传、SHA256 校验、安全解压、异常文件扫描、NBT 可读化、脚本人工核查、未核查禁止启动、导出打包向导 / Search/download third-party dungeon packs from GitHub Releases, direct link first + API fallback, multi-threaded Range segmented download with resume, SHA256 verification, safe extraction, abnormal file scanning, NBT readability conversion, manual script review, unverified packs cannot start, export packaging wizard |
| 统计 / Stats | 每地牢 `stats.yml` 胜利与最快记录、SQLite 通关记录、排行榜 GUI、分时段统计、PlaceholderAPI 变量 / Per-dungeon `stats.yml` wins and fastest records, SQLite run records, leaderboard GUI, time-period statistics, PlaceholderAPI placeholders |
| 扩展 API / API | 15 个 Bukkit 事件、30 个分级钩子（L1~L5）、`DungeonAPI` / `BossAPI` / `ObjectiveAPI` / `ItemProviderAPI`、`DungeonContext.attrs` 共享状态、在线 API 文档站 / 15 Bukkit events, 30 leveled hooks (L1~L5), `DungeonAPI` / `BossAPI` / `ObjectiveAPI` / `ItemProviderAPI`, `DungeonContext.attrs` shared state, online API docs site |

---

## 核心算法：门锚点双向匹配 · Core Algorithm: Bidirectional Door Anchoring

这是整个插件的地基。理解它，就理解了 HimDungeons 为什么能做到「房间想怎么搭就怎么搭」。

This is the foundation of the entire plugin. Understand it, and you'll see why HimDungeons can offer "build any room you want."

### 传统插件怎么做 · How typical plugins do it

大多数地牢插件用「网格 + 固定方向」：房间必须占据整数格，门必须开在四条边的中点，所有房间朝北。生成时按格子摆放，天然不会穿模，但也天然杜绝了任何非标准形状。

Most dungeon plugins use a grid plus fixed orientation: rooms must occupy integer cells, doors must sit on edge midpoints, all rooms face north. Generation is trivially collision-free — but it also makes any non-standard shape impossible.

### HimDungeons 怎么做 · How HimDungeons does it

每个房间在 `room_door.yml` / 同名 `.yml` 里声明自己的门，包括相对坐标、朝向、类型和权重。生成时，算法取当前房间的空门 A（世界坐标 P1、朝向 D1），尝试把候选房间 B 的每一扇门（P2、D2）放上去，并尝试 4 种旋转。一对门能拼上的充要条件是：

```
P1 + D1 == P2  且  P2 + D2 == P1
```

Each room declares its doors in `room_door.yml` / a same-named `.yml`, including relative coordinates, facing, type, and weight. During generation, the algorithm takes an open door A of the current room (world position P1, facing D1), tries placing each door of candidate room B (P2, D2) onto it, and tries 4 rotations. The necessary and sufficient condition for a pair of doors to connect is:

```
P1 + D1 == P2  and  P2 + D2 == P1
```

这个等式的含义是：A 的门向门外走一格，正好落在 B 的门上；B 的门向门外走一格，正好落在 A 的门上。两扇门面对面、紧贴、朝向相反。任何尺寸、任何形状、任何门位置的房间，只要满足这一条就能拼。

Walking one block out from door A lands exactly on door B, and walking one block out from door B lands exactly on door A — the two doors face each other, touch, and point in opposite directions. Any room connects as long as this holds.

### 带来什么 · What you get

- **尺寸自由**：3×3 的小储藏室可以和 50×50 的大厅紧挨着。
- **形状自由**：L 形、十字形、环形、不规则多边形都可以，只要在门文件里标出坐标和朝向。
- **门位与门宽自由**：门可以开在角落，1×1 的门和 3×3 的拱门可以互通，算法只关心「坐标 + 朝向」。
- **四向旋转与三维**：候选房间自动尝试 0°/90°/180°/270°；`facing` 支持 `y+` / `y-`，向上向下原生叠层，形成多层地牢或螺旋塔。
- **AABB 防重叠**：旋转后的半开 AABB 碰撞检测保证房间不互相穿模；可选 BFS 连通性检查防止死锁。
- **类型门控**：`type` 字段可让楼梯门只接楼梯门、`fallback` 门只接 `fallback` 门，用于表达「必须走楼梯」「大门后面是 Boss 厅」等约束。

- **Freedom of size**: a 3×3 storage room can sit right next to a 50×50 hall.
- **Freedom of shape**: L-shaped, cross-shaped, ring-shaped, and irregular polygons all work, as long as coordinates and facings are marked in the door file.
- **Freedom of door position and width**: doors can be in corners, a 1×1 door and a 3×3 arch can connect, and the algorithm only cares about "coordinate + facing".
- **4-way rotation and 3D**: candidate rooms automatically try 0°/90°/180°/270°; `facing` supports `y+` / `y-`, stacking natively upward and downward to form multi-layer dungeons or spiral towers.
- **AABB overlap prevention**: rotated half-open AABB collision detection keeps rooms from clipping into each other; optional BFS connectivity check prevents deadlocks.
- **Type gating**: the `type` field lets stair doors connect only to stair doors and `fallback` doors only to `fallback` doors, expressing constraints like "must take the stairs" or "behind the big door is the Boss hall".

### 怎么自定义 · How to customize

用木镐（创造 + OP）左键点 1 号点、右键点 2 号点框选房间，进入 `/dg edit <地牢名>` 点「保存新房间」输入路径（如 `chapter1/combat/sword_fight`，中间目录自动创建）。然后站在每个门前面看向门外，点「添加门锚点」，输入朝向、可选类型和权重。原理图和同名 `.yml` 自动生成。

Select the room with a wooden pickaxe (creative + OP) — left-click point 1, right-click point 2 — then enter `/dg edit <dungeon>`, click "Save New Room", and enter a path (e.g. `chapter1/combat/sword_fight`, intermediate directories are created automatically). Then stand in front of each door looking outward, click "Add Door Anchor", and enter the facing plus an optional type and weight. The schematic and same-named `.yml` are generated automatically.

---

## 生成约束与死路治理 · Generation Constraints & Dead-end Mitigation

| 配置 / Config | 作用 / Effect |
|---|---|
| 房间 `minCount` / `maxCount` | 房间在整局中的最少/最多次数；按剩余缺口加权选房，`maxRooms` 不足时自动抬高上限 / Minimum/maximum times a room appears in a run; weighted room selection by remaining shortfall, automatically raises the cap when `maxRooms` is insufficient |
| 装饰 `minCount` / `maxCount` | 按 `structure` 键跨整个地牢全局计数；低于下限时忽略 `probability` 强制选中，达到上限跳过，回溯自动扣回 / Global counting across the whole dungeon by `structure` key; below the minimum ignores `probability` and forces selection, at the maximum skips, automatically rolled back on backtracking |
| 实例 `minHeight` / `maxHeight` | 限制候选房间相对高度，越界房间跳过，fallback 不受限 / Limits candidate room relative height, out-of-range rooms are skipped, fallback is unrestricted |
| `branchLookahead` | 分支生成改为深度优先 + 有限回溯（`> 0` 开启，数值为回溯预算）；末端偏好 2 门房、中前段偏好 3/4 门房，减少死路与 fallback / Branch generation switches to depth-first + limited backtracking (`> 0` enables it, value is the backtracking budget); end prefers 2-door rooms, middle/early prefers 3/4-door rooms, reducing dead ends and fallback |
| `deadEndFix` | 最终封堵阶段优先用走廊墙材直接封死空门，失败才放 fallback 房 / In the final sealing phase, prefer sealing empty doors directly with corridor wall material, falling back to a fallback room only on failure |
| `corridor.enabled` | 空门预配对后连接剩余可用门，生成 3D 正交走廊把树状地牢接成环 / After pre-pairing empty doors, connects remaining available doors and generates 3D orthogonal corridors to turn the tree-shaped dungeon into loops |
| `corridor.theme` 等 / etc. | 主题 `stone` / `mossy` / `deepslate` / `nether` / `end` / `custom` / `schematic`；可配最大长度、高度、灯光间隔、地/墙/顶/灯方块与原理图路径 / Themes `stone` / `mossy` / `deepslate` / `nether` / `end` / `custom` / `schematic`; configurable max length, height, light interval, floor/wall/ceiling/light blocks, and schematic path |

走廊采用「开放空间 + 26 邻域外壳」生成，自动避让已放置房间与既有走廊，垂直门先竖井到安全层再水平连接，竖井侧墙自动挂梯子；走廊只填充空气/空位，不覆盖房间或装饰的非空气方块；生成的环路计入连通性检查。

Corridors use an "open volume + 26-neighbour shell" builder, avoid placed rooms and existing corridors, descend/ascend via safe-level shafts with ladders, fill only air, and count toward connectivity loops.

---

## 目标系统 · Objective System

配置节点 `dungeonInstance.objective`，所有目标统一为 `conditions` 列表：

The config node is `dungeonInstance.objective`, and all objectives are unified as a `conditions` list:

```yaml
objective:
  parallel: false          # false = 按列表顺序逐项完成；true = 任意顺序/并行
  logic: AND               # AND = 全部完成；OR = 满足其一
  showNext: true           # 橙色 BossBar 显示当前/下一个目标
  requireRoom: false       # 要求玩家处于指定房间才计数
  rooms: [start, boss1]
  requireRoomType: false
  roomTypes: [start, mainpath, branch, fallback]
  conditions:
    - type: BOSS
      spawnRoom: boss      # boss = Boss 房生成；player = 玩家所在房间生成
    - type: BLOCK_STATE    # 方块状态变化，可区分 BlockData 状态
      fromState: minecraft:redstone_lamp[lit=false]
      toState: minecraft:redstone_lamp[lit=true]
      minCount: 4
      maxCount: 4
    - type: RETURN_SPAWN
```

```
# false = complete items one by one in list order; true = any order / parallel
# AND = all completed; OR = any one satisfied
# orange BossBar shows current/next objective
# requires the player to be in specified rooms to count
# boss = spawn in Boss room; player = spawn in the player's current room
# block state change, can distinguish BlockData states
```

| 条件类型 / Type | 说明 / Description |
|---|---|
| `BREAK` / `PLACE` | 破坏 / 放置指定方块 / Break / place specified blocks |
| `INTERACT` | 玩家交互指定方块/物品 / Player interacts with specified block/item |
| `ENTITY` | 击杀/交互指定实体（可按名称过滤） / Kill/interact with specified entity (filterable by name) |
| `INVENTORY` | 背包中出现指定物品（可用 `ObjectiveAPI.notifyInventory` 上报） / Specified item appears in inventory (can be reported via `ObjectiveAPI.notifyInventory`) |
| `BLOCK_STATE` | 方块由 `fromState` 变为 `toState`（如红石灯亮灭，命令方块计数玩法） / Block changes from `fromState` to `toState` (e.g. redstone lamp on/off, command-block counting gameplay) |
| `RETURN_SPAWN` | 回到出生点 / Return to spawn |
| `BOSS` | 击杀 Boss；`spawnRoom: boss` 在 Boss 房生成，`player` 在玩家当前房间生成，按条件动态刷 Boss / Kill Boss; `spawnRoom: boss` spawns in the Boss room, `player` spawns in the player's current room, dynamically spawning the Boss per condition |

- 旧配置里的 `requireBoss` / `requireAfterBoss` / `order` 会自动迁移为 `BOSS` 条件与 `parallel`（`order: SEQUENTIAL` → `parallel: false`）。
- `ObjectiveConfig.isEffective` 以条件列表非空为准：没有条件时不显示目标 BossBar、不监听方块/背包/移动事件。
- 条件推进时触发 `DungeonObjectiveConditionEvent`，并可通过 `ObjectiveAPI.notifyInventory` / `notifyBlockState` 接入外部逻辑。
- 条件进度实时显示在橙色 BossBar（`objective.bar` / `objective.desc-*` 语言键）；生成后会扫描记录 `BLOCK_STATE` 起点方块与 `RETURN_SPAWN` 位置，用于指南针与 ActionBar 距离。

- Legacy `requireBoss` / `requireAfterBoss` / `order` in old configs are auto-migrated to `BOSS` conditions and `parallel` (`order: SEQUENTIAL` → `parallel: false`).
- `ObjectiveConfig.isEffective` is based on the condition list being non-empty: with no conditions, no objective BossBar is shown and no block/inventory/move events are listened to.
- Advancing a condition fires `DungeonObjectiveConditionEvent`, and external logic can hook in via `ObjectiveAPI.notifyInventory` / `notifyBlockState`.
- Condition progress is shown in real time on the orange BossBar (`objective.bar` / `objective.desc-*` language keys); after generation it scans and records `BLOCK_STATE` starting blocks and `RETURN_SPAWN` positions for the compass and ActionBar distance.

---

## 原生三维、异步 IO 与崩溃安全 · Native 3D, Async IO & Crash Safety

- **无 WorldEdit 依赖**：内置 Sponge Schematic v2/v3 读写（基于 Querz NBT），旋转使用 Bukkit `BlockData.rotate`；全局配置 `schematic.readFormat: auto | sponge_v2 | sponge_v3`、`saveFormat`。
- **世界池复用**：`worldPool.size` 预创建虚空世界，地牢生成时直接借用，省去每次创建世界的开销；实例世界名由 `fileName` 决定。
- **分刻粘贴**：`AsyncPaster` 异步读取原理图并预计算方块，回到主线程后每 tick 提交 `pasteSpeed` 个方块（默认 2000），不卡 TPS；`fastPaste.enabled` 可选 NMS `LevelChunkSection` 直写（约 5~8 倍，不稳定时自动回退）。
- **完整生命周期**：`DungeonSessionService` 统一处理进入、离开、通关、死亡、离线、重连；死亡尊重原版 `gameRules.keepInventory`，重生位置由 `respawnMode` / 存档点决定。
- **崩溃安全**：背包备份存 `backup.db`（SQLite WAL + `synchronous=NORMAL`），玩家离线立即恢复并保留 5 分钟重入窗口；服务器硬崩后启动扫描活动行标记待恢复，玩家登录时兜底恢复；胜利次数在独立 `stats.yml` 中，恢复背包不影响统计。
- **背包隔离**：`deepCloneInventory: true` 时进入地牢备份背包、离开恢复，与 `gameRules.keepInventory` 相互独立。
- **GameRule 统一生效**：`dungeonInstance.gameRules.<规则名>: 值` 可覆盖 `keepInventory`、`doDaylightCycle`、`doMobSpawning`、`randomTickSpeed` 等原版规则，支持高版本新增规则；世界设置 GUI 中可全量分页查看/修改/清除。

- **No WorldEdit dependency**: built-in Sponge Schematic v2/v3 read/write (based on Querz NBT), rotation via Bukkit `BlockData.rotate`; global config `schematic.readFormat: auto | sponge_v2 | sponge_v3`, `saveFormat`.
- **World pool reuse**: `worldPool.size` pre-creates void worlds that dungeon generation borrows directly, saving the cost of creating a world each time; the instance world name is determined by `fileName`.
- **Tick-batched pasting**: `AsyncPaster` reads schematics and precomputes blocks asynchronously, then submits `pasteSpeed` blocks per tick on the main thread (default 2000), avoiding TPS drops; `fastPaste.enabled` optionally writes NMS `LevelChunkSection` directly (about 5–8× faster, auto-falls back when unstable).
- **Full lifecycle**: `DungeonSessionService` uniformly handles enter, leave, clear, death, offline, and reconnect; death respects vanilla `gameRules.keepInventory`, and respawn position is decided by `respawnMode` / checkpoints.
- **Crash safety**: inventory backups are stored in `backup.db` (SQLite WAL + `synchronous=NORMAL`); a player going offline triggers immediate restore with a 5-minute re-entry window; after a hard server crash, startup scans active rows and marks them pending restore, with a fallback restore on player login; win counts live in a separate `stats.yml`, so restoring inventories does not affect statistics.
- **Inventory isolation**: with `deepCloneInventory: true`, the inventory is backed up on entering the dungeon and restored on leaving, independent of `gameRules.keepInventory`.
- **Unified GameRule application**: `dungeonInstance.gameRules.<ruleName>: value` can override vanilla rules such as `keepInventory`, `doDaylightCycle`, `doMobSpawning`, `randomTickSpeed`, and supports rules newly added in higher versions; the world settings GUI lets you page through, modify, and clear all of them.

---

## 导航与表现 · Navigation & Presentation

| 配置 / Config | 说明 / Description |
|---|---|
| `actionBarBossDistance` / `actionBarObjectiveDistance` | ActionBar 显示到 Boss / 当前目标方块的距离 / ActionBar shows distance to the Boss / current objective block |
| `compassToBoss` / `compassToObjective` | 给予指向 Boss / 当前目标方块的导航指南针（每秒刷新） / Gives a navigation compass pointing to the Boss / current objective block (refreshed every second) |
| `bossDirection` / `bossBar` / `roomProgress` | Boss 方向提示、BossBar、房间进度回退显示 / Boss direction hint, BossBar, room progress fallback display |
| `roomFog` / `minimap` | 房间迷雾与迷你地图辅助 / Room fog and minimap assistance |
| `enterTitle` / `leaveTitle` / `soundVolume` | 进入/离开标题与音量 / Enter/leave titles and volume |
| `bossPhase` / `lootTable` | Boss 分阶段与战利品表 / Boss phases and loot tables |

距离类导航默认关闭；目标位置仅对 `BLOCK_STATE` 与 `RETURN_SPAWN` 目标生成，其他条件类型不显示距离与指南针。

Distance-type navigation is off by default; objective positions are only generated for `BLOCK_STATE` and `RETURN_SPAWN` objectives, and other condition types show no distance or compass.

---

## 地牢商店与合成表 · Dungeon Shops & Recipes

- **地牢内商店**：配置在 `dungeonInstance.shops.<商店ID>`，支持 Vault 金币、PlayerPoints 点券、经验、物品四种货币；商品可配置多物品奖励、买/卖价格、经验返还、买多阶梯折扣与批量交易。Dialog 与箱子双界面（Dialog 为分页条目 + 文字链接，箱子为 36 格分页）；地牢内用 `/dg shop [商店ID]` 打开，管理员可用 `/dg shop <地牢> <商店ID>` 预览。商店配置修改后重开商店即生效，无需热重载。
- **地牢限定合成表**：配置在 `dungeonInstance.recipes.<配方ID>`，支持工作台（有序/无序）、熔炉、烟熏炉、高炉、营火、切石机、锻造台。插件将其注册为原版配方并按地牢限定玩家生效——原版合成/熔炼/切石/锻造界面与进度条正常显示，地牢外或其他地牢的临时配方会被拦截；修改后下次进入地牢生效。
- **编辑器入口**：实例修改页槽 15/16 添加或移除商店/合成表，`/dg edit <地牢> shops` / `recipes` 子命令直达；配方支持一次从快捷栏读取（工作台读快捷栏 1-9 + 副手产物，熔炉/营火/切石机读快捷栏第 1 格 + 副手，锻造台读快捷栏 1/2/3 + 副手）。
- **In-dungeon shops**: configured under `dungeonInstance.shops.<shopId>`, supporting Vault coins, PlayerPoints, experience, and item currencies; entries support multi-item rewards, buy/sell prices, exp refund, tiered bulk discounts, and bulk trading. Both Dialog and chest UIs (paged entries + text links in Dialog, 36-slot paged chest otherwise); open in-dungeon with `/dg shop [shopId]`, admins preview with `/dg shop <dungeon> <shopId>`. Shop edits apply when the shop is reopened, no hot reload needed.
- **Dungeon-restricted recipes**: configured under `dungeonInstance.recipes.<recipeId>`, supporting shaped/shapeless workbench, furnace, smoker, blast furnace, campfire, stonecutter, and smithing table. Registered as vanilla recipes and enforced per dungeon — vanilla crafting/smelting/stonecutting/smithing UIs and progress bars work normally, while temporary recipes outside the dungeon or from another dungeon are blocked; edits apply on the next dungeon entry.
- **Editor entry**: instance edit page slots 15/16 add or remove shops/recipes, and `/dg edit <dungeon> shops` / `recipes` subcommands jump straight in; recipes can read the hotbar at once (workbench reads hotbar 1-9 + offhand result; furnace/campfire/stonecutter read hotbar slot 1 + offhand; smithing reads hotbar 1/2/3 + offhand).

---

## 编辑器 GUI · Editor GUI

- **两种模式**：默认箱子 GUI；当服务端为 Paper 1.21.7+、客户端协议 ≥ 771（1.21.6+）且全局配置 `editor.dialog-gui: true` 时，自动切换为 Paper 原生 Dialog 对话框界面，否则回退箱子 GUI。
- **全可视化编辑**：根配置、世界池、GameRule、地牢实例、房间/门/箱子/出生点/存档点/装饰/连接规则、列表编辑器、映射表编辑器、脚本列表、钩子总览与详情、开放平台（下载/搜索/已下载包/核查/NBT/脚本审查）、打包向导。
- **Dialog 体验**：
  - **列表布局**：翻页固定在正文顶部第一行的窄文字链 `[上一页] 第 x / y 页 [下一页]`，每条条目只显示名称与副操作链接，完整说明放进鼠标悬停提示，每页 6 条。
  - **Footer 固定按钮**：返回/切换页面、确认/取消、关闭/退出等按钮放进 Dialog 的 Footer（滚动区之外，始终可见）。Footer 只有 1 个操作按钮时（如只有「返回」）用 `notice`，宽 200；正好 2 个操作时（如「保存 + 返回」「添加 + 返回」「确认 + 取消」）用 `confirmation`，两个按钮并排固定在 Footer 同一行，各宽 150；操作超过 2 个时把 53 槽（其次 52 槽）的返回/退出/保存并返回按钮固定在 Footer（宽 200），其余按钮放在正文下方可滚动按钮区并按数量自动分 2/3 列。
  - **非列表页**：按功能分区展示图标行与可点击文字，正文超过 7 条时同样在顶部翻页；游戏内 Dialog 不提供“左键/右键”混用提示，副操作改为条目内彩色文字链接。
  - **内联配置表单**：配置分类页在 Dialog 下渲染为内联表单（开关/输入框/枚举下拉），每页 7 项并在顶部翻页（翻页时保留已填内容），复杂项以「打开」按钮跳转子编辑器；底部「保存并返回」应用并保存，Esc 被禁用。
  - **自动保存**：返回上一级或点击「关闭」自动静默保存当前实例/根配置（按页面层级深度触发）。
  - **脚本编辑器**：`/dg edit` 主菜单槽 14 与实例页槽 33 进入脚本列表，支持分页、新建、搜索过滤、多行编辑、语法高亮刷新、保存后自动编译检查；超长脚本回退书本编辑器。颜色码统一使用 `\u00a7x` 转义写法（`\u00a7` 后接 `0-9` / `a-f` 颜色或 `k-o` 格式码，大小写均可），保存时还原为 `§x`，编辑器内即时以对应颜色高亮；不把 `&a` 等 `&` 写法当颜色码处理，避免与脚本逻辑/按位运算混淆。编辑器提供「复制全文」（复制去除高亮码后的原文）、「刷新颜色」与「高亮颜色」设置（注释/字符串/数字/关键字/类型/调用/普通文本，保存到 `config.yml` 的 `editor.highlight.*`）。
  - **GameRule 页**：列出参考世界全部规则（含高版本新增），布尔/数值左键切换或输入，支持清除单项与全部、保存、返回。
- **编辑脚本权限**：`himdungeons.script.edit` + `himdungeons.admin` + OP + 创造模式。

- **Two modes**: chest GUI by default; when the server is Paper 1.21.7+, the client protocol is ≥ 771 (1.21.6+), and the global config `editor.dialog-gui: true`, it automatically switches to Paper's native Dialog interface, otherwise it falls back to the chest GUI.
- **Full visual editing**: root config, world pool, GameRule, dungeon instance, rooms/doors/chests/spawn points/checkpoints/decorations/connection rules, list editor, mapping table editor, script list, hook overview and details, open platform (download/search/downloaded packs/review/NBT/script review), packaging wizard.
- **Dialog experience**:
  - **List layout**: pagination is anchored at the top of the body as a narrow clickable line `[Previous page] x / y [Next page]`; each entry shows only the name and secondary action link, with the full lore moved into hover tooltips, 6 entries per page.
  - **Pinned footer buttons**: back/navigation, confirm/cancel and close/exit buttons are placed in the Dialog footer (outside the scroll area, always visible). With one footer action (e.g. only "Back") the dialog uses `notice` with a 200-wide button; with exactly two actions (e.g. "Save + Back", "Add + Back", "Confirm + Cancel") it uses `confirmation`, showing both buttons side by side on one footer row at 150 width each; with more than two actions, the slot 53 (then 52) back/exit/save-and-back button is pinned in the footer (width 200) while the remaining actions stay in the scrollable action grid below the body (auto 2/3 columns by count).
  - **Non-list pages**: functional sections with icon rows and clickable text; when the body exceeds 7 rows it is paginated at the top too; right-click/Shift-style actions become colored text links inside entries.
  - **Inline config forms**: config category pages render as inline forms under Dialog (toggles/inputs/enum dropdowns), 7 inputs per page with top pagination that keeps edited values across pages, with complex items jumping to a sub-editor via an "Open" button; the bottom "Save and Back" applies and saves, and Esc is disabled.
  - **Auto-save**: going back one level or clicking "Close" automatically and silently saves the current instance/root config (triggered by page hierarchy depth).
  - **Script editor**: `/dg edit` main menu slot 14 and instance page slot 33 open the script list, with paging, creation, search filtering, multi-line editing, syntax highlighting refresh, and auto-compile checking on save; very long scripts fall back to the book editor. Color codes use the `\u00a7x` escaped form (`\u00a7` followed by `0-9` / `a-f` color or `k-o` format, case-insensitive), restored to `§x` on save and highlighted in their color in the editor; `&a`-style `&` codes are not treated as color codes to avoid ambiguity with script logic/bitwise operations. The editor offers "Copy full text" (copies the plain text without highlight codes), "Refresh colors", and a highlight palette (comment/string/number/keyword/type/call/plain saved to `editor.highlight.*` in `config.yml`).
  - **GameRule page**: lists all rules of the reference world (including those added in higher versions); left-click toggles or inputs booleans/numbers, with support for clearing a single item or all, saving, and going back.
- **Script editing permission**: `himdungeons.script.edit` + `himdungeons.admin` + OP + creative mode.

---

## HimDSL 脚本 · Scripting

内置 HimDSL 运行时（位于 `com.him.dungeons.himdsl`）；存在原生 HimDSL 插件时内置运行时自动休眠，零冲突。

Built-in HimDSL runtime (located at `com.him.dungeons.himdsl`); when a native HimDSL plugin is present, the built-in runtime automatically goes dormant — zero conflict.

```java
struct Base {
    int a;
    { a = 1; }
    Base() { a = 2; }
    Base(int v) { this(); a = v; }
    ~Base() { }
    int calc() { return a; }
};

struct Mid extends Base {
    int b;
    Mid(int v) { super(v); b = 2; }
    int calc() { return super.calc() + b; }
};

int main() {
    Mid m = new Mid(10);
    print("calc=" + m.calc());
    return 0;
}
```

- **语言特性**：结构体构造函数、`this()` / `super(...)` / `super.method()`、`~Type()` 析构、初始化块、多继承与菱形去重、函数式接口适配（JDK Proxy）、泛型语法与静态校验（`Box<T>`、通配符、`<>` 菱形）、显式强制转换 `(int)`、`(Player)`、`(MyStruct)` 等。
- **内置函数**：`print` / `say` / `runcmd` / `runScript` / `runAsync` / `sleep` / 数学与字符串 / `vector` / `set` / `map` / 文件读写等。
- **自动化**：地牢启动时自动运行 `<dungeon>/code/**/*.himdsl`；服务器启动 40 tick 后运行 `plugins/HimDungeons/himdsl/onServerLoad.himdsl`（存在才跑）。
- **安全**：内置版强制禁用 `Runtime` / `ProcessBuilder` / `System` / `Thread` / `ClassLoader` / 反射 / `java.net.*` / `javax.*` / `sun.*`，不受 `trusted` 或配置影响。
- 更多语法与示例见 [HimDSL Wiki](https://github.com/HimxhMC/HimDSL/wiki)；仓库 `examples/` 提供 `native/` 与 `struct/` 示例脚本。

- **Language features**: struct constructors, `this()` / `super(...)` / `super.method()`, `~Type()` destructors, initializer blocks, multiple inheritance with diamond deduplication, functional interface adaptation (JDK Proxy), generic syntax and static checking (`Box<T>`, wildcards, `<>` diamond), explicit casts `(int)`, `(Player)`, `(MyStruct)`, etc.
- **Built-in functions**: `print` / `say` / `runcmd` / `runScript` / `runAsync` / `sleep` / math and strings / `vector` / `set` / `map` / file read/write, etc.
- **Automation**: runs `<dungeon>/code/**/*.himdsl` automatically when a dungeon starts; runs `plugins/HimDungeons/himdsl/onServerLoad.himdsl` 40 ticks after server start (only if it exists).
- **Security**: the built-in version forcibly disables `Runtime` / `ProcessBuilder` / `System` / `Thread` / `ClassLoader` / reflection / `java.net.*` / `javax.*` / `sun.*`, regardless of `trusted` or config.
- See the [HimDSL Wiki](https://github.com/HimxhMC/HimDSL/wiki) for more syntax and examples; the repo's `examples/` provides `native/` and `struct/` sample scripts.

---

## 开放平台 · Open Platform

在编辑器中管理第三方地牢包的分发、下载与安全核查。

Manage distribution, download, and security review of third-party dungeon packs in the editor.

**发布端**：`/dg edit` → 选择地牢 → 开放平台入口中的打包向导（`P_PACKGEN`），填写包名、zip 文件名（默认 `<dungeon>.zip`）、版本（默认 `1.0.0`）、描述（输入 `-` 清空），生成 `<dungeon>/...` 结构的 zip 到 `plugins/HimDungeons/platform/exports/`，计算 SHA256，并合并更新 `exports/pack.yml` 根列表。随后将 zip 与 `pack.yml` 上传到 GitHub Release，并把仓库命名为 `himdungeons-` 前缀、tag 指向最新版本。

**Publisher side**: `/dg edit` → select a dungeon → the packaging wizard (`P_PACKGEN`) in the open platform entry; fill in pack name, zip file name (default `<dungeon>.zip`), version (default `1.0.0`), description (enter `-` to clear), and it generates a zip with a `<dungeon>/...` structure into `plugins/HimDungeons/platform/exports/`, computes SHA256, and merges/updates the root list in `exports/pack.yml`. Then upload the zip and `pack.yml` to a GitHub Release, name the repo with the `himdungeons-` prefix, and point the tag at the latest version.

**下载端**：
- 输入 `author/repo`、`author/repo/<tag>`、`author/repo/<DungeonPack>.zip` 或 `author/repo/<tag>/<DungeonPack>.zip`；`author/repo` 自动读取最新 Release，多包时进入选择界面。
- 直链（跟随重定向解析最终地址）优先，失败回退 GitHub API 与 `pack.yml` 资源。
- 多线程 Range 分段下载（`platform.download-threads`，默认 8，范围 1~32，开放平台页可改），ActionBar 300 格进度条；失败保留分段可续传并回退单线程 `.part` 续传。
- 强制校验 SHA256，不一致删除文件并拒绝。
- 社区仓库搜索：调用 GitHub Search API 搜索 `himdungeons-` 前缀仓库，按 Star 降序展示，点击直接进入下载。

**Download side**:
- Enter `author/repo`, `author/repo/<tag>`, `author/repo/<DungeonPack>.zip`, or `author/repo/<tag>/<DungeonPack>.zip`; `author/repo` automatically reads the latest Release, and enters a selection screen when there are multiple packs.
- Direct links are preferred (following redirects to resolve the final URL), falling back to the GitHub API and `pack.yml` assets on failure.
- Multi-threaded Range segmented download (`platform.download-threads`, default 8, range 1–32, editable on the open platform page), with a 300-cell ActionBar progress bar; on failure the segments are kept for resumption and it falls back to single-threaded `.part` resumption.
- Forced SHA256 verification; a mismatch deletes the file and rejects it.
- Community repo search: calls the GitHub Search API for repos with the `himdungeons-` prefix, sorted by Star descending, click to jump straight into download.

**核查与安装**：校验通过后解压到暂存目录并逐项检查：CRC/路径穿越/条目上限、单顶层目录且含合法 `config.yml`、意外扩展名扫描、`blockEntities` 的 Base64 → NBT → SNBT 可读化、`.himdsl` 脚本人工阅读并标记已审查。全部通过后才安装地牢并标记已核查；放弃或失败只保留 zip。未通过核查的地牢禁止启动（无绕过开关）；已有地牢首次升级自动视为已核查。核查状态保存在 `plugins/HimDungeons/platform/scan-status.yml`。

**Review and installation**: after verification passes, extract to a staging directory and check item by item: CRC / path traversal / entry count limit, a single top-level directory containing a valid `config.yml`, unexpected extension scanning, `blockEntities` Base64 → NBT → SNBT readability conversion, and `.himdsl` scripts read manually and marked as reviewed. Only after everything passes is the dungeon installed and marked verified; abandoning or failing keeps only the zip. Unverified dungeons are forbidden to start (no bypass switch); existing dungeons are automatically treated as verified on their first upgrade. Verification status is stored in `plugins/HimDungeons/platform/scan-status.yml`.

---

## 多插件适配 · Soft Dependencies

全部可选，缺席时自动降级；除 Vault/PlaceholderAPI 编译期接口外，均通过反射适配。

All optional, auto-degrading when absent; apart from Vault/PlaceholderAPI compile-time interfaces, all are adapted via reflection.

| 插件 / Plugin | 功能 / Feature |
|---|---|
| `Vault` | 入场费、通关奖励、失败惩罚（金币） / Entry fee, clear rewards, failure penalties (coins) |
| `PlaceholderAPI` | 占位符变量，高频项读内存快照 / Placeholder variables, high-frequency items read from an in-memory snapshot |
| `Parties` | `party` 模式；会把 Parties 队伍快照转换为自带队伍 / `party` mode; converts Parties team snapshots into the built-in party system |
| `Slimefun` | 世界启用开关与自定义方块存储/还原（房间/装饰 yml 的 `slimefun` 列表） / World enable toggle and custom block save/restore (the `slimefun` list in room/decoration yml) |
| `MythicMobs` | 4.x / 5.x Boss 与小怪生成（`dungeonInstance.mythicMobs.*`） / 4.x / 5.x Boss and mob spawning (`dungeonInstance.mythicMobs.*`) |
| `ItemsAdder` / `Mimic` | 自定义方块保存与还原（`ItemProvider` 适配器，经 BlockEngine 注入 NBT 实测） / Custom block save and restore (`ItemProvider` adapter, tested via BlockEngine NBT injection) |
| `HimDSL` | 原生插件存在时内置运行时自动休眠 / Built-in runtime auto-dormant when the native plugin is present |

自带队伍系统（`PartyService`）不依赖 Parties：`/dg party join|leave|list|transfer|kick`，队长离线自动转让，空队自动结束；`/dg start <dungeon> party` 优先自带队伍，缺省时转换 Parties 队伍。

The built-in party system (`PartyService`) does not depend on Parties: `/dg party join|leave|list|transfer|kick`, the leader is auto-transferred on offline, and empty parties auto-end; `/dg start <dungeon> party` prefers the built-in party system and converts a Parties team when absent.

---

## 开发者 API · Developer API

完整 API 文档 / Full API docs: https://himxhmc.github.io/HimDungeons/ （源码位于 `docs/`）

### 事件 / Events（15 个 / 15 events）

`com.him.dungeons.api.event`：`PlayerEnterDungeonEvent`、`PlayerLeaveDungeonEvent`、`DungeonReadyEvent`、`DungeonFinishEvent`、`DungeonBossSpawnEvent`、`DungeonBossDefeatEvent`、`DungeonBlockInteractEvent`、`DungeonBlockPlaceEvent`、`DungeonBlockBreakEvent`、`DungeonEntityDeathEvent`、`DungeonRegionEnterEvent`、`DungeonRegionLeaveEvent`、`DungeonObjectiveCompleteEvent`、`DungeonObjectiveFailEvent`、`DungeonObjectiveConditionEvent`。可取消事件继承 `CancellableHimDungeonsEvent`。

`com.him.dungeons.api.event`: `PlayerEnterDungeonEvent`, `PlayerLeaveDungeonEvent`, `DungeonReadyEvent`, `DungeonFinishEvent`, `DungeonBossSpawnEvent`, `DungeonBossDefeatEvent`, `DungeonBlockInteractEvent`, `DungeonBlockPlaceEvent`, `DungeonBlockBreakEvent`, `DungeonEntityDeathEvent`, `DungeonRegionEnterEvent`, `DungeonRegionLeaveEvent`, `DungeonObjectiveCompleteEvent`, `DungeonObjectiveFailEvent`, `DungeonObjectiveConditionEvent`. Cancellable events extend `CancellableHimDungeonsEvent`.

### 钩子 / Hooks（30 个，L1~L5 / 30 hooks, L1~L5）

通过 `plugin.getHookRegistry()` 注册/卸载，同一事件按注册顺序执行，单个钩子异常隔离：

Registered/unregistered via `plugin.getHookRegistry()`; hooks on the same event run in registration order, with per-hook exception isolation:

| 级别 / Level | 钩子 / Hooks |
|---|---|
| L1 实例 / instance | `BeforeCreateWorld`、`AfterCreateWorld`、`BeforeGenerate`、`AfterGenerate`、`BeforePaste`、`AfterPaste`、`DungeonReady`、`BeforeDestroy`、`AfterDestroy` |
| L2 房间 / room | `RoomSelect`、`RoomPlaced`、`RoomPasted`、`ChestFill`、`BlockInteract`、`BlockPlace`、`BlockBreak`、`EntityDeath`、`RegionEnter`、`RegionLeave` |
| L3 玩家 / player | `BeforeEnter`、`AfterEnter`、`BeforeLeave`、`AfterLeave`、`Finish`、`Offline`、`Online` |
| L4 Boss | `BossSpawn`、`BossDefeat` |
| L5 目标 / objective | `ObjectiveComplete`、`ObjectiveFail` |

### 静态门面 / Static Facades

```java
DungeonAPI.inDungeon(player);
DungeonAPI.markObjectiveComplete(player);
DungeonAPI.completeSubObjective(player, "lever");
DungeonAPI.countBlocks(player, Material.DIAMOND_BLOCK);
DungeonAPI.markBlock(player, loc, "plate");
DungeonAPI.addMobsKilled(player, 10);
DungeonAPI.failDungeon(player, "time out");

double hp = BossAPI.getBossHealth(player);
String world = BossAPI.getBossWorld(player);
double x = BossAPI.getBossX(player);

ObjectiveAPI.notifyInventory(player, itemStack);
ObjectiveAPI.notifyBlockState(world, fromMaterial, toMaterial);
```

`DungeonContext.attrs` 是钩子之间推荐的线程安全共享状态通道，生命周期与实例一致；`ItemProviderAPI` / `ItemProvider` 可注册自定义物品适配器（`configKey()`、`priority()`、`saveBlock`/`loadBlock` 等）。

`DungeonContext.attrs` is the recommended thread-safe shared-state channel between hooks, with a lifecycle tied to the instance; `ItemProviderAPI` / `ItemProvider` can register custom item adapters (`configKey()`, `priority()`, `saveBlock`/`loadBlock`, etc.).

### PlaceholderAPI

| 占位符 / Placeholder | 含义 / Meaning |
|---|---|
| `%himdungeons_in_dungeon%` | 是否在地牢 / whether in dungeon |
| `%himdungeons_dungeon_name%` | 地牢名 / dungeon name |
| `%himdungeons_remaining_seconds%` | 剩余秒数 / seconds left |
| `%himdungeons_room_progress%` | 房间进度 `done/total` / room progress `done/total` |
| `%himdungeons_team_size%` | 队伍人数 / team size |
| `%himdungeons_boss_hp_percent%` | Boss 血量百分比 / boss HP % |
| `%himdungeons_wins_<dungeon>%` | 通关次数 / wins |
| `%himdungeons_runs_<dungeon>%` | 总场次 / runs |
| `%himdungeons_fastest_<dungeon>%` | 最快纪录 / fastest |
| `%himdungeons_rank_fastest_<dungeon>%` | 最快排名 / fastest rank |
| `%himdungeons_rank_wins_<dungeon>%` | 胜场排名 / wins rank |

---

## 快速开始 · Quick Start

### 环境要求 · Requirements

- 服务端：Bukkit / Spigot / Paper `1.20+`（推荐 Paper `1.21.7+` 以启用 Dialog 编辑器）
- Java 21
- 内存：至少 2GB；每个活跃地牢世界额外约 50MB
- 可选软依赖：Vault、PlaceholderAPI、Parties、Slimefun、MythicMobs、HimDSL、ItemsAdder / Mimic

- Server: Bukkit / Spigot / Paper `1.20+` (Paper `1.21.7+` recommended to enable the Dialog editor)
- Java 21
- Memory: at least 2GB; about 50MB extra per active dungeon world
- Optional soft dependencies: Vault, PlaceholderAPI, Parties, Slimefun, MythicMobs, HimDSL, ItemsAdder / Mimic

### 构建（源码）· Build from Source

```bash
mvn clean package
```

项目目录提供 `build.bat`（需本机安装 Java 21），产物为 `target/HimDungeons-<版本>.jar`。

The project directory provides `build.bat` (requires Java 21 installed locally), producing `target/HimDungeons-<version>.jar`.

### 安装 · Install

1. 将构建得到的 `HimDungeons-*.jar` 放入 `plugins/`，启动服务器生成默认配置与示例地牢 `example_dungeon`。
2. 执行 `/dg start example_dungeon` 试跑。
3. 创建自己的地牢：`/dg create <地牢名>`。
4. 打开 `/dg edit` 可视化编辑房间、门、箱子、出生点、目标、GameRule、开放平台等。

1. Put the built `HimDungeons-*.jar` into `plugins/`, start the server to generate the default config and the sample dungeon `example_dungeon`.
2. Run `/dg start example_dungeon` for a trial run.
3. Create your own dungeon: `/dg create <dungeonName>`.
4. Open `/dg edit` to visually edit rooms, doors, chests, spawn points, objectives, GameRule, the open platform, etc.

### 命令一览 · Commands

主命令 `/himdungeons`，别名 `/dungeon`、`/dg`。

Main command `/himdungeons`, aliases `/dungeon`, `/dg`.

| 命令 / Command | 说明 / Description | 权限 / Permission |
|---|---|---|
| `/dg start <地牢名> [single\|multi\|party]` | 启动地牢（默认 `single`）；多人加入需确认 / Start a dungeon (default `single`); multiplayer joining needs confirmation | `himdungeons.start` |
| `/dg party confirm` | 确认以当前队伍进入待启动地牢 / Confirm entering the pending dungeon with the current party | `himdungeons.start` |
| `/dg leave` | 离开当前地牢 / Leave the current dungeon | `himdungeons.leave` |
| `/dg edit [地牢名]` | 打开管理 GUI 编辑器（含商店/配方与各页面子命令，如 `/dg edit <地牢> shop|recipe ...`） / Open the admin GUI editor (including shop/recipe and page subcommands) | `himdungeons.admin` |
| `/dg shop [商店ID]` | 在地牢内打开商店；管理员 `/dg shop <地牢> <商店ID>` 预览 / Open a dungeon shop; admin preview with `/dg shop <dungeon> <shopId>` | `himdungeons.start`（管理员预览 `himdungeons.admin`） |
| `/dg create <地牢名>` | 创建地牢目录与默认配置 / Create a dungeon directory and default config | `himdungeons.admin` |
| `/dg reload [地牢名]` | 重载全局/地牢配置与语言 / Reload global/dungeon config and language | `himdungeons.admin` |
| `/dg list` | 列出全部地牢 / List all dungeons | `himdungeons.admin` |
| `/dg kick <玩家>` | 将指定玩家踢出地牢 / Kick the specified player from the dungeon | `himdungeons.admin` |
| `/dg forceend <地牢名>` | 强制结束运行中的地牢 / Force-end a running dungeon | `himdungeons.admin.world` |
| `/dg instances` | 运行实例管理 GUI / Open the running instances management GUI | `himdungeons.admin` |
| `/dg validate [地牢名]` | 校验地牢配置与房间 / Validate dungeon config and rooms | `himdungeons.admin` |
| `/dg lang <zh_CN\|en_US>` | 切换默认语言 / Switch the default language | `himdungeons.admin` |
| `/dg setlobby` | 将当前位置设为大厅 / Set the current position as the lobby | `himdungeons.admin` |
| `/dg leaderboard [地牢名]` | 打开排行榜 GUI / Open the leaderboard GUI | `himdungeons.start` |
| `/dg stats me [地牢名]` / `admin <地牢名>` / `export <地牢名>` | 个人统计 / 地牢汇总 / 导出统计 / Personal stats / dungeon summary / export stats | 个人 `himdungeons.start`，管理 `himdungeons.admin` / personal `himdungeons.start`, admin `himdungeons.admin` |
| `/dg party <join\|leave\|list\|kick\|transfer>` | 自带队伍管理 / Built-in party management | `himdungeons.start` |
| `/dg script <run\|list\|level\|reload\|debug\|code>` | HimDSL 脚本管理 / HimDSL script management | `himdungeons.admin` |
| `/dg pool regen` | 重建世界池 / Rebuild the world pool | `himdungeons.admin` |
| `/dg debug clear` | 清除调试可视化 / Clear debug visualization | `himdungeons.admin` |
| `/dg blockpos` | 调试模式显示选区坐标 / Show selection coordinates in debug mode | `himdungeons.admin` |
| `/dg migrate` | 手动执行配置迁移 / Manually run config migration | `himdungeons.admin` |
| `/dg help` | 显示帮助 / Show help | `himdungeons.start` |

### 权限节点 · Permissions

| 节点 / Node | 默认 / Default | 说明 / Description |
|---|---|---|
| `himdungeons.start` | true | 启动地牢 / 使用排行榜 / Start dungeons / use leaderboard |
| `himdungeons.leave` | true | 离开地牢 / Leave dungeons |
| `himdungeons.admin` | op | 管理父节点 / Admin parent node |
| `himdungeons.admin.gui` | op | 打开只读管理 GUI / Open the read-only admin GUI |
| `himdungeons.admin.edit` | op | 修改配置、增删房间/门/箱子等 / Modify config, add/remove rooms/doors/chests, etc. |
| `himdungeons.admin.world` | op | 世界池、生成测试、强制结束 / World pool, generation tests, force end |
| `himdungeons.script.edit` | op | 编辑/运行脚本（还需 OP + 创造 + `himdungeons.admin`） / Edit/run scripts (also requires OP + creative + `himdungeons.admin`) |
| `himdungeons.*` | op | 包含以上全部权限 / Includes all permissions above |

---

## 配置文件示例 · Configuration Sample

### 全局配置 `plugins/HimDungeons/config.yml`

```yaml
configVersion: 5
lang: en_US                 # zh_CN / en_US 或 lang/ 下的其他文件
language:
  useClientLocale: false    # 按玩家客户端 locale 自动选语言
msgPrefix: "&b[HimDungeons] &r"
generateCooldown: 0
scanAndRegisterNewRooms: true
keepTestWorld: false
worldPool:
  size: 2                   # 预创建世界池数量，0 = 关闭
pasteSpeed: 2000            # 每 tick 粘贴方块数
entityCleanupInterval: 300  # 掉落物/箭矢/经验球清理间隔（秒）
debugLogToFile: false
metrics: true
updateCheck: true
schematic:
  readFormat: auto          # auto / sponge_v2 / sponge_v3
  saveFormat: sponge_v3
fastPaste:
  enabled: false            # NMS LevelChunkSection 直写，不稳定时自动回退
platform:
  download-threads: 8       # 1~32
editor:
  dialog-gui: true          # Paper 1.21.7+ 且客户端 1.21.6+ 启用 Dialog 编辑器
  highlight:                # 脚本编辑器高亮颜色（0-9 / a-f）
    comment: "7"
    string: "a"
    number: "6"
    keyword: "d"
    type: "b"
    call: "e"
    plain: "f"
himdsl:
  book:
    page-mode: safe         # safe / compact
```

```
# zh_CN / en_US or other files under lang/
# auto-select language by player client locale
# number of pre-created pool worlds, 0 = disabled
# blocks pasted per tick
# drop/arrow/XP orb cleanup interval (seconds)
# NMS LevelChunkSection direct write, auto-fallback when unstable
# 1~32
# Paper 1.21.7+ and client 1.21.6+ enables the Dialog editor
# script editor highlight colors (0-9 / a-f)
# safe / compact
```

### 地牢配置 `plugins/HimDungeons/<地牢>/config.yml`

```yaml
dungeonInstance:
  enable: true
  displayName: 示例地牢
  fileName: ExampleDungeon
  msgPrefix: '&a[示例地牢] &r'
  minRoomAmount: 20
  maxRoomAmount: 40
  dfsMaxDeep: 6
  branchLookahead: 0        # >0 开启分支前瞻+有限回溯
  deadEndFix: false
  corridor:
    enabled: false
    theme: stone            # stone/mossy/deepslate/nether/end/custom/schematic
    maxDistance: 64
    height: 3
    lightInterval: 6
  useBfsCheck: false
  useAabb: true
  structureChoose:
    start/start: 50
    combat1: 30
    boss1: 20
    fallback/fallback_wallx: 10
  allowRoomReuse: true
  allowDoorReuse: false
  startToBossRoomAmmount: "10 20"
  allowParties: true
  allowSlimefun: true
  bossType: [skeleton]
  bossNbt: ['{Health:80.0f}']
  gameRules:
    keepInventory: true
    doDaylightCycle: false
    doMobSpawning: true
  objective:
    parallel: false
    logic: AND
    conditions:
      - type: BOSS
        spawnRoom: boss
  deepCloneInventory: true
  time: 0                   # 实例存在时长；0 = 不自动回收
  dungeonTime: 1200         # 通关时限（秒）
  weather: clear
  difficulty: hard
  lobby: "world,0,64,0,0,0"
  respawnMode: checkpoint
  rewards:
    vault: {}
    playerPoints: {}
    consoleCommands: []
    shareMode: each
  scaleByPartySize: true
  bossHealthMultiplierPerPlayer: 1.5
  timeoutAction: forceEnd
  actionBarBossDistance: false
  actionBarObjectiveDistance: false
  compassToBoss: false
  compassToObjective: false
  # 商店（编辑后无需热重载，重新打开商店即生效）
  shops:
    main:
      title: "&a地牢商店"
      currency: vault          # vault / points / exp / item
      allow-sell: true
      bulk-discount: true
      bulk-threshold: 5
      bulk-step: 0.05
      bulk-max: 0.5
      exp-rate: 0.0
      bulk-count: 8
      entries:
        "1":
          rewards:
            "0":
              ==: org.bukkit.inventory.ItemStack
              DataVersion: 3955
              id: minecraft:bread
              Count: 1b
          buy: 10.0
          sell: 3.0
          exp-buy: 0
          exp-sell: 0
  # 地牢限定配方（编辑后无需热重载，下次进入地牢生效）
  recipes:
    "1":
      type: workbench          # workbench / furnace / smoker / blast_furnace
      shaped: true
      grid:
        "0": { ==: org.bukkit.inventory.ItemStack, id: minecraft:iron_ingot, Count: 1b }
        "4": { ==: org.bukkit.inventory.ItemStack, id: minecraft:stick, Count: 1b }
      result: { ==: org.bukkit.inventory.ItemStack, id: minecraft:iron_sword, Count: 1b }
      time: 200
      exp: 0
```

```
# >0 enables branch lookahead + limited backtracking
# instance lifetime; 0 = no auto-reclaim
# clear time limit (seconds)
```

完整字段与房间/门/箱子/装饰结构见 [WIKI.md](./WIKI.md) 与 `src/main/resources/example_dungeon/`。

See [WIKI.md](./WIKI.md) and `src/main/resources/example_dungeon/` for complete fields and room/door/chest/decoration structures.

---

## 目录结构与数据存储 · Layout & Data Storage

```
plugins/HimDungeons/
├── config.yml                  # 全局配置
├── lang/                       # zh_CN.yml / en_US.yml 等语言文件（升级自动补键）
├── <dungeon>/
│   ├── config.yml              # 地牢实例配置（dungeonInstance）
│   ├── rooms/                  # 任意层级的房间：*.schem + 同名 *.yml
│   ├── decorations/            # 装饰原理图
│   ├── corridors/              # 自定义走廊原理图（corridor.theme: schematic）
│   ├── code/                   # 地牢启动时自动执行的 *.himdsl
│   ├── stats.yml               # 胜利次数与最快纪录
│   └── exports/                # 打包向导输出（会被打包过程跳过）
├── himdsl/                     # 内置脚本根目录（onServerLoad.himdsl 等）
├── platform/
│   ├── scan-status.yml         # 开放平台核查状态
│   ├── downloads/              # 已下载 zip
│   ├── staging/                # 解压核查暂存
│   └── exports/                # 导出 zip 与 pack.yml
├── backup.db                   # 背包备份（SQLite WAL）
└── stats.db                    # 通关记录（SQLite）
```

```
# global config
# language files such as zh_CN.yml / en_US.yml (keys auto-patched on upgrade)
# dungeon instance config (dungeonInstance)
# rooms of any depth: *.schem + same-named *.yml
# decoration schematics
# custom corridor schematics (corridor.theme: schematic)
# *.himdsl auto-run on dungeon start
# wins and fastest records
# packaging wizard output (skipped during packaging)
# built-in script root directory (onServerLoad.himdsl etc.)
# open platform review status
# downloaded zips
# extraction and review staging
# exported zips and pack.yml
# inventory backups (SQLite WAL)
# run records (SQLite)
```

| 数据 / Data | 位置 / Location | 格式 / Format |
|---|---|---|
| 胜利次数与最快纪录 / Wins & fastest | `<dungeon>/stats.yml` | YAML |
| 背包备份 / Inventory backups | `plugins/HimDungeons/backup.db` | SQLite（WAL / WAL） |
| 通关记录 / Run records | `plugins/HimDungeons/stats.db` | SQLite |
| 语言版本与配置迁移 / Language version & config migration | `lang/.lang-version`、`configVersion` | 自动升级 / auto-upgrade |
| 开放平台核查状态 / Open platform review status | `platform/scan-status.yml` | YAML |

---

## 已知限制 · Known Limitations

- 仅支持 Sponge Schematic v2 / v3，不支持旧 MCEdit `.schematic`。
- 服务端版本低于 Paper 1.21.7 或客户端低于 1.21.6 时自动回退箱子 GUI，无法使用 Dialog 编辑器。
- 地牢世界使用虚空生成器，不含自然地形与自然生物。
- 内置 HimDSL 强制禁用反射、线程、进程、网络等能力；脚本异步线程中不要操作世界/实体（非线程安全）。
- 目标定位仅覆盖 `BLOCK_STATE` 与 `RETURN_SPAWN` 条件；其他条件类型不显示距离/指南针。
- 打包内置 SQLite 仅保留 Linux x86_64 与 Windows x86_64 native 库；ARM/macOS 需自行调整 `pom.xml`。
- ItemsAdder / Mimic 适配器已通过 BlockEngine 注入 NBT 数据实测，真实插件环境（含付费插件版本差异）建议上线前自测保存与还原本方块的朝向/状态。
- 平台下载依赖服务器能访问 GitHub 且 Java 信任库可校验证书（Windows 会自动合并系统根证书）。
- 世界池世界与临时世界若遇硬崩可能残留在服务端世界目录中，需手动清理。

- Only Sponge Schematic v2 / v3 is supported; the old MCEdit `.schematic` is not.
- When the server is below Paper 1.21.7 or the client is below 1.21.6, it automatically falls back to the chest GUI and the Dialog editor is unavailable.
- Dungeon worlds use a void generator and contain no natural terrain or natural mobs.
- The built-in HimDSL forcibly disables reflection, threads, processes, networking, etc.; do not touch the world/entities from script async threads (not thread-safe).
- Objective locating only covers `BLOCK_STATE` and `RETURN_SPAWN` conditions; other condition types show no distance/compass.
- The bundled SQLite keeps only Linux x86_64 and Windows x86_64 native libraries; ARM/macOS requires adjusting `pom.xml` yourself.
- The ItemsAdder / Mimic adapters have been tested with BlockEngine NBT injection; in real plugin environments (including paid plugin version differences), self-test saving and restoring local block orientation/state before going live.
- Platform downloads require the server to reach GitHub and the Java truststore to validate certificates (Windows automatically merges system root certificates).
- World-pool worlds and temporary worlds may remain in the server world directory after a hard crash and must be cleaned up manually.

---

## 许可证与致谢 · License & Credits

许可证见 [LICENSE](https://github.com/HimxhMC/HimDungeons/blob/main/LICENSE)。

See [LICENSE](https://github.com/HimxhMC/HimDungeons/blob/main/LICENSE) for the license.

感谢 PaperMC 提供高性能服务端，Querz NBT 提供 NBT 库（MIT），SQLite JDBC 提供嵌入式数据库（Apache-2.0），ANTLR 提供脚本解析运行时（BSD-3-Clause）。

Thanks to PaperMC for the high-performance server, Querz NBT for the NBT library (MIT), SQLite JDBC for the embedded database (Apache-2.0), and ANTLR for the parser runtime (BSD-3-Clause).

<p align="center"><i>Made with ❤️ by HimxhMC</i></p>
