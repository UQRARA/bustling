<p align="center">
  <img src="resources/assets/bustling/icon.png" width="112" alt="Bustling">
</p>

<h1 align="center">Bustling · 熙熙攘攘</h1>

<p align="center">在 Minecraft 里画出行人走的路、停留的广场和经过的路口。</p>
<p align="center">
  <a href="https://github.com/UQRARA/bustling/releases">下载</a> ·
  <a href="docs/guide.md">使用指南</a> ·
  <a href="docs/modrinth-en.md">English</a> ·
  <a href="docs/build.md">构建</a> ·
  <a href="https://github.com/UQRARA/bustling/issues">反馈</a>
</p>

Bustling 为街道、车站和建筑群添加可编辑的人流。你可以让乘客沿站台行走，让游客在摊位前停留，也可以用红石控制一处入口的人数。默认的人流由客户端模拟和绘制，无需为每个行人生成一个原版实体。

## 0.2.0 联机测试版 · NeoForge 1.21.1

**[下载测试版 JAR](https://github.com/UQRARA/bustling/releases/download/v0.2.0-beta.3/bustling-0.2.0.jar)** · [测试版说明](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-beta.3) · [联机设置与命令](docs/server.md)

想让多名玩家在同一个路口看到同一支队伍，可以开启服务器同步。如果只需共享路线和外观，继续使用本地计算即可。

| 功能 | 测试版支持的行为 |
| --- | --- |
| 服务端模拟 | 按距离分为 20、10、5 Hz 三档（20 TPS 时），客户端平滑播放位置更新。 |
| 路线和编队 | 主支路换线、窄路会车、拥堵疏散、移动结构避让，以及单纵队、双纵队、楔形和菱形编队。 |
| 日常行为 | 玩家吸引与避让、兴趣点停留、避开厌恶点、经过引导点、落座、夜间就寝和雨天撑伞。 |
| 可选布娃娃 | 普通行人遇险逃跑、蹲下观望，编队可反击和追击，危险解除后归队。倒地时保留装备，击杀消息显示组名。 |
| 性能和兼容 | 远景简化、装备显示开关、侧栏兼容设置和性能面板。 |

**首次联机前请备份存档。** 在服务器和参与测试的客户端安装同一份 `bustling-0.2.0.jar`。管理员使用 `/bustling servercompute on` 开启同步，再用 `/bustling servercompute status` 查看负载。建议先用虚影模式，确认位置同步后再按需开启布娃娃。

[运行双端回归](docs/build.md) · [开发分支 beta](https://github.com/UQRARA/bustling/tree/beta)

## 按加载器下载 0.2.0

| Minecraft Java 版 | 加载器 | 发行包 | 源码 |
| --- | --- | --- | --- |
| 1.21.1 | NeoForge 21.1.x | [下载 0.2.0 Beta](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-beta.3) | [main](https://github.com/UQRARA/bustling/tree/main) |
| 1.20.1 | Forge 47.3.0 至 47.x | [下载 Forge 版](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-forge-1.20.1-r2) | [forge-1.20.1](https://github.com/UQRARA/bustling/tree/forge-1.20.1) |
| 1.20.1 | Fabric Loader 0.15.11+ 和 Fabric API | [下载 Fabric 版](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-fabric-1.20.1-r2) | [fabric-1.20.1](https://github.com/UQRARA/bustling/tree/fabric-1.20.1) |

各版本的联机功能有差异。Forge 1.20.1 支持可选服务端计算，Fabric 1.20.1 由客户端模拟人流。上面的联机测试说明适用于 NeoForge 1.21.1。

## 试着布置一座车站

1. **画出站台上的动线。** 把对应加载器的 JAR 放进 `mods/`，进入创造模式，从「熙熙攘攘」分页取出区域编辑器。按住 `Alt` 滚动至路径模式，沿站台左键放置至少两个节点，右键完成。
2. **给候车大厅添加人群。** 切换到区域模式，沿大厅边缘放点并闭合。右键打开设置，调整人数和行走速度。想让人群集中在入口附近，也可以直接放置扩散装置。
3. **让行人停在售票处。** 用点工具在区域内放一个兴趣点，右键调整影响半径、权重和停留时间。只想让人经过检票口时，改用引导点。
4. **更换乘客外观。** 用对象编辑器右键选中人流，切到实体模式，打开皮肤包。可以混合多种外观，为同行的队伍配置编队和装备。

## 继续编辑

| 想做什么 | 从哪里开始 |
| --- | --- |
| 调整转角、连接支路、从俯视图修改节点 | [路径与地图规划](docs/guide.md) |
| 自定义居民外观，给服务器分发皮肤 | [皮肤包说明](examples/README.md) · [运河市集示例](examples/canal_market) |
| 让建筑在放置或自然生成时自带人流 | [结构方块与数据包](docs/structures.md) |
| 调整计算距离、排查联机差异、备份布局 | [设置与存档](docs/guide.md#联机与备份) |
| 修改源码、模型或运行回归测试 | [仓库目录与构建方法](docs/build.md) |

使用指南以 NeoForge 1.21.1 为准。其他加载器的安装要求请查看相应发行页。
