<h1 align="center">Bustling · 熙熙攘攘</h1>

<p align="center">为 Minecraft Java 版的街道、车站和广场布置会走动、会停留的人群。</p>

<p align="center">
  <a href="docs/start.md"><strong>跟着做一条集市街</strong></a> ·
  <a href="https://github.com/UQRARA/bustling/releases">下载</a> ·
  <a href="docs/guide.md">操作速查</a> ·
  <a href="docs/build.md">源码构建</a> ·
  <a href="docs/modrinth-en.md">English</a>
</p>

[![集市街实机画面。不同装束的行人沿石板路走过彩色摊棚，头顶挂着灯笼和彩旗](docs/images/market.png)](docs/start.md)

在街上画一条路，给沿街的摊位加上兴趣点，再选几套皮肤，行人就能沿路逛集市。想让这里入夜后换个样子，可以调整夜间人数，给街口安排巡逻队，再为整条街换上夜间声轨。

## 安装与版本

> [!IMPORTANT]
> 本手册按 **0.3.0 测试版源码**编写，截图来自 NeoForge 1.21.1 的 `0.3.0-beta.5`。目前 GitHub Releases 提供的是 **0.2.0**，旧版的界面和可用功能有所不同。下表分别列出源码和可下载的发行包。

| Minecraft | 加载器与依赖 | 源码分支 | 发行包 |
| --- | --- | --- | --- |
| 1.21.1 | Java 21 · NeoForge 21.1.x | [main](https://github.com/UQRARA/bustling/tree/main) / [beta](https://github.com/UQRARA/bustling/tree/beta) · `0.3.0-beta.5` | [NeoForge 0.2.0](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-beta.5) |
| 1.20.1 | Java 17 · Forge 47.3.0 至 47.x | [forge-1.20.1](https://github.com/UQRARA/bustling/tree/forge-1.20.1) · `0.3.0-beta.6` | [Forge 0.2.0](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-forge-1.20.1-r5) |
| 1.20.1 | Java 17 · Fabric Loader 0.15.11+ · Fabric API 0.92.2+ | [fabric-1.20.1](https://github.com/UQRARA/bustling/tree/fabric-1.20.1) · `0.3.0-beta.6` | [Fabric 0.2.0](https://github.com/UQRARA/bustling/releases/tag/v0.2.0-fabric-1.20.1-r4) |

1. 选与游戏和加载器匹配的构建。将模组 JAR 放进**当前实例**的 `mods/`，Fabric 还需安装对应版本的 Fabric API。发行附件为 ZIP 时先解压取出 JAR。
2. 更新前[备份世界和本地布局](docs/guide.md#联机与备份)，移走旧版 JAR，每个实例只保留一份 Bustling。联机请统一构建。
3. 进入创造模式，在「熙熙攘攘」分页取出工具。鼠标悬停在物品上时按住 `Shift` 查看操作说明。

## 画出第一条街

1. 手持**区域编辑器**，用 `Alt + 滚轮` 切到「路径」。在路中央左键点起点，沿街约 16 格再点一次，右键收笔。
2. 瞄准刚画好的路，再次右键。宽度设为 **6 格**，密度设为 **20**。这段路的计划人数是 20 人。
3. 手持**对象编辑器**对路右键，进入「实体列表 → 实体模式 → 皮肤包」，添加内置居民。换回空手，在路边观察。

| [① 画路和停留点](docs/start.md) | [② 选择行人的外观](docs/objects.md) |
| --- | --- |
| [![石板路上的绿色路径与点位](docs/images/route.png)](docs/start.md) | [![对象编辑器中的居民和军队皮肤配比](docs/images/objects.png)](docs/objects.md) |
| **[③ 划辖区，部署巡逻队](docs/districts.md)** | **[④ 用同一频道串起沿街的声音](docs/sound.md)** |
| [![辖区管理地图与待部署的六人小队](docs/images/deployment.png)](docs/districts.md) | [![声场中控显示 A 频道的三盏灯](docs/images/sound-hub.png)](docs/sound.md) |

[完整图文教程](docs/start.md)里有每一步的参数和检查方法。基础人流可以直接使用内置外观，无需安装额外的动画模组。

## 使用手册

| 想做什么 | 从哪里开始 |
| --- | --- |
| 画支路、调圆角、圈广场、设置禁行带 | [路径与区域](docs/layouts.md) · [地图规划与楼层透切](docs/planner.md) |
| 用红石控制人流，复用一套配置 | [扩散装置](docs/layouts.md#扩散装置) · [复制工具](docs/layouts.md#复制与粘贴) |
| 让行人停留、绕行或按编号巡逻 | [五种点位与指定路线](docs/points.md) |
| 换皮肤、选 YSM 模型、配装备和坐骑 | [对象编辑器](docs/objects.md) · [自制皮肤包与示例](examples/README.md) |
| 设置辖区人口、禁止刷怪、部署编队 | [辖区管理](docs/districts.md) |
| 布置日夜音轨、警戒声和随机环境音 | [声场装置与中控](docs/sound.md) |
| 调整远景、人数、雨具、座椅和玩家互动 | [客户端设置](docs/settings.md) · [资源包动作与眨眼](docs/animations.md) |
| 联机共享布局、同步位置、开启布娃娃 | [服务器设置与权限](docs/server.md) |
| 把人流随建筑一起搬走或自然生成 | [结构方块与数据包](docs/structures.md) |

## 常见问题

- **街上没人？** 检查人流总开关、计划人数和地表。地图里白色虚线的区域仍未闭合。[按顺序检查](docs/guide.md#没有生成人流)
- **看得到人，走路却像滑行？** 先靠近行人，确认「核心与距离 → 活跃计算」已开启，再检查[动作包与近景渲染](docs/animations.md)。
- **皮肤包列表里只有内置示例？** 先解压，确认 `skin-packs/包名/pack.json` 只隔一层目录，然后点「重载本地」。[查看目录示例](examples/README.md)
- **两人看见同一条路，行人却站在不同位置？** 默认由各客户端模拟。需要同步位置时，请管理员[开启服务器计算](docs/server.md#首次联调)。

[快捷键与命令](docs/guide.md) · [提交问题](https://github.com/UQRARA/bustling/issues/new/choose) · [构建与测试](docs/build.md)
