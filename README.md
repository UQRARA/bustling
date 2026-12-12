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

## 当前分支 · NeoForge 1.21.1 联机开发版

本分支提供可选的服务端人流模拟、新版设置界面和雨具行为。单人世界仍可独立运行。服务器开启位置同步后，客户端会在相邻快照间平滑播放移动。布娃娃由另一个开关控制。

**开发构建沿用 0.18.0 版本号。** 下面的发行包对应已发布版本，未包含本分支的最新修改。请按[构建步骤](docs/build.md)从当前分支生成 JAR，在客户端和服务器上安装同一份文件。

[启动同步与查看性能](docs/server.md) · [运行双端回归](docs/build.md) · [返回主分支](https://github.com/UQRARA/bustling)

## 已发布版本

| Minecraft Java 版 | 加载器 | 发行包 | 源码 |
| --- | --- | --- | --- |
| 1.21.1 | NeoForge 21.1.x | [下载 0.18.0](https://github.com/UQRARA/bustling/releases/tag/v0.18.0) | [main](https://github.com/UQRARA/bustling/tree/main) |
| 1.20.1 | Forge 47.3.0 至 47.x | [下载 Forge 版](https://github.com/UQRARA/bustling/releases/tag/v0.18.0-forge-1.20.1) | [forge-1.20.1](https://github.com/UQRARA/bustling/tree/forge-1.20.1) |
| 1.20.1 | Fabric（Beta 27 功能基线） | [下载 Fabric 版](https://github.com/UQRARA/bustling/releases/tag/v0.18.0-fabric-1.20.1) | [fabric-1.20.1](https://github.com/UQRARA/bustling/tree/fabric-1.20.1) |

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
