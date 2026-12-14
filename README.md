<img width="891" height="302" alt="image" src="https://github.com/user-attachments/assets/4c83dea1-6c1e-4ac9-b67c-61585115bf3c" /># Bustling（熙熙攘攘）使用手册

Bustling 是 Minecraft Java 版的人流编辑模组。你可以在世界中画出道路和活动范围，指定行人的外观、数量、行走路线和停留位置。默认由客户端模拟行人。联机时可选择由服务器统一计算位置。

本手册对应 **Minecraft 1.21.1、NeoForge 21.1.x、Bustling 0.2.0 测试版**。下文的「布局」指一条路径、一个区域或一台扩散装置管理的人流。「组」指在对象编辑器中编在一起的成员。

[下载 NeoForge 版 JAR](https://github.com/UQRARA/bustling/releases/download/v0.2.0-beta.3/bustling-0.2.0.jar) · [全部版本](https://github.com/UQRARA/bustling/releases) · [English](docs/modrinth-en.md) · [反馈问题](https://github.com/UQRARA/bustling/issues)

## 安装与版本

| 游戏版本 | 运行环境 | 下载 | 联机方式 |
| --- | --- | --- | --- |
| 1.21.1 | Java 21，NeoForge 21.1.x | [NeoForge 0.2.0 Beta](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-beta.3) | 共享布局，可选服务端计算 |
| 1.20.1 | Java 17，Forge 47.3.0 至 47.x | [Forge 0.2.0](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-forge-1.20.1-r2) | 共享布局，可选服务端计算 |
| 1.20.1 | Java 17，Fabric Loader 0.15.11+，Fabric API 0.92.2+ | [Fabric 0.2.0](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-fabric-1.20.1-r2) | 共享布局，客户端独立计算 |

1. 按游戏版本和加载器下载一个 JAR，放入对应游戏实例的 `mods/`。如果下载了发行附件里的 ZIP，先解压取出 JAR。
2. 升级时先备份世界，再移除旧 JAR。同为 0.2.0 的文件也可能来自不同构建，联机请从同一发行页下载。
3. 启动游戏，进入创造模式，在「熙熙攘攘」分页取出工具。将鼠标移到物品上，按住 `Shift` 可查看操作说明。

1.20.1 的功能与界面有差异，详见 [Forge 分支](https://github.com/UQRARA/bustling/tree/forge-1.20.1) 和 [Fabric 分支](https://github.com/UQRARA/bustling/tree/fabric-1.20.1)。

## 第一次使用

先在一块开阔的平地上画一条路。完成后，你应该能看到行人沿路移动。

1. 手持**区域编辑器**，按住 `Alt` 滚动鼠标滚轮，切到「路径」。
2. 左键点击地面放置起点，沿路走约 16 格，再左键放置终点。右键结束绘制。
3. 瞄准刚画好的路径，再次右键打开设置。试着把宽度调到 4 格、密度调到 16。对一条 16 格长的直路，未计环境和人数限制时，计划人数约为 16 人。
4. 换成**点工具**，用 `Alt + 滚轮` 选「兴趣点」。在路径中段左键放置，瞄准点位右键，将停留时长设为 5 秒。观察经过的行人是否会停留。
5. 换成**对象编辑器**，对路径右键。选择「实体模式」→「皮肤包」，添加一个内置示例，查看行人的外观变化。

如果只想在广场内自由散步，使用「区域」模式沿外沿放至少三个不共线的点，再右键闭合。如果希望用红石控制一处人流，直接放置扩散装置，空手右键设置。

## 工具与面板索引

| 要做的事 | 从哪里打开 | 详细教程 |
| --- | --- | --- |
| 画路、圈区域、设置禁行范围 | 区域编辑器，`Alt + 滚轮` 切换模式 | [绘制与区域参数](docs/layouts.md) |
| 移动节点、调整圆角、接续和分支 | 区域编辑器 → 节点类型 | [节点与支路](docs/layouts.md#节点与支路) |
| 用红石启停圆形人流 | 放置扩散装置，空手右键 | [扩散装置](docs/layouts.md#扩散装置) |
| 设置聚集、绕行、经过或定点生成 | 点工具，瞄准点位右键 | [五种点位与指定路线](docs/points.md) |
| 更换模型、限定可走地面 | 对象编辑器，瞄准布局右键 | [实体列表与地表](docs/objects.md) |
| 编组、调整队形、配置坐骑与装备 | 对象编辑器 → 实体列表 | [组与编队](docs/objects.md#组与编队) · [装备](docs/objects.md#装备) |
| 导入本地与服务器皮肤 | 实体模式 → 皮肤包 | [皮肤包制作](examples/README.md) · [YSM 模型](docs/objects.md#皮肤包与外部模型) |
| 把一处设置应用到另一处 | 复制工具，`Alt + 右键` 选择属性 | [复制与粘贴](docs/layouts.md#复制与粘贴) |
| 俯视绘制、批量选择、透切楼层 | 客户端设置 → 地图规划 | [地图规划与图层](docs/planner.md) |
| 控制人数、显示距离、流畅度 | 客户端设置 → 核心与距离 | [性能与预设](docs/settings.md) |
| 设置靠拢、避让、天气、座椅和雨伞 | 客户端设置 → 表现与互动，或顶部「人流行为」 | [互动与环境](docs/settings.md#互动与环境) · [人流行为](docs/settings.md#人流行为) |
| 检查兼容模组和当前状态 | 客户端设置左侧第三个齿轮 | [模组兼容](docs/settings.md#模组兼容) |
| 同步位置、启用布娃娃、检查负载 | 表现与互动，或服务端命令 | [联机与权限](docs/server.md) |
| 随建筑保存、放置或生成布局 | 结构方块或数据包 | [结构与自然生成](docs/structures.md) |

## 常见问题

- **为什么没有行人？** 先看客户端设置的总开关，再检查布局人数、边界是否闭合和地表筛选。[逐项排查](docs/guide.md#没有生成人流)
- **两个玩家看到的位置不同？** 默认共享布局，各客户端分别模拟。需要位置一致时，管理员可开启[服务器同步](docs/server.md#首次联调)。
- **只想隐藏编辑线？** 打开「布局筛选」，关闭对应图层。删除布局会影响人流本身。
- **修改前如何备份？** 先阅读[世界存档与备份](docs/guide.md#联机与备份)，尤其是运行中的服务器。

[快捷键、取用命令与故障排查](docs/guide.md) · [源码构建与回归测试](docs/build.md) · [开发分支 beta](https://github.com/UQRARA/bustling/tree/beta)
