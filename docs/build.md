# 从源码构建 Bustling

[首页](../README.md) · [安装发行包](../README.md#安装与版本) · [联机验证](server.md#首次联调)

下列命令均从对应分支的仓库根目录执行。若只想游玩，可以在[发行页](https://github.com/UQRARA/bustling/releases)选择已发布的版本。

| 分支 | 构建环境 | 方式与输出 |
| --- | --- | --- |
| [main](https://github.com/UQRARA/bustling/tree/main)、[beta](https://github.com/UQRARA/bustling/tree/beta) | NeoForge 1.21.1 · JDK 21 · Python 3.10+ | 在指定基础 JAR 上增量构建，输出至 `build/` |
| [forge-1.20.1](https://github.com/UQRARA/bustling/tree/forge-1.20.1) | Forge 47.3.0 · JDK 17 | Gradle Wrapper，输出至 `build/libs/` |
| [fabric-1.20.1](https://github.com/UQRARA/bustling/tree/fabric-1.20.1) | Fabric Loader 0.15.11 · Fabric API 0.92.2+1.20.1 · JDK 17 | Fabric Loom，输出至 `build/libs/` |

## Forge 与 Fabric 1.20.1

在对应分支设置 `JAVA_HOME` 指向 JDK 17。首次构建会下载依赖，已有完整缓存时可追加 `--offline`。在同一台机器上构建两个分支时依次执行。

**Forge**

```sh
git clone --branch forge-1.20.1 --single-branch https://github.com/UQRARA/bustling.git bustling-forge
cd bustling-forge
bash gradlew clean build --no-daemon
```

**Fabric**（另开终端，从上级目录开始）

```sh
git clone --branch fabric-1.20.1 --single-branch https://github.com/UQRARA/bustling.git bustling-fabric
cd bustling-fabric
bash gradlew clean validateAccessWidener build --no-daemon
```

在 Windows PowerShell 中把 `bash gradlew` 换成 `.\gradlew.bat`。版本号来自各分支的 `gradle.properties`。从 `build/libs/` 选可安装的成品 JAR，跳过源码和开发用 JAR。分支中的 `tests/` 另有独立回归用例，Gradle 构建成功只说明其本次执行的任务已完成。

## NeoForge 1.21.1

> [!IMPORTANT]
> 当前 `0.3.0-beta.5` 构建依赖特定的 `anim2-soundv3-fix2` 基础 JAR。该文件未随仓库分发，GitHub Releases 中的 0.2.0 不能替代它。只有公开仓库的副本时，无法独立重建这份 NeoForge 成品。

准备以下输入。

- `bustling-neoforge-1.21.1-0.2.6-anim2-soundv3-fix2.jar`，SHA-256 必须为 `bc63954c085c1c84b945b9e19f7eea3229b8c24e097c3273222d2295d752b457`。
- 具有 [neo-libs.txt](../tools/neo-libs.txt) 所列依赖的游戏根目录，包含 NeoForge 21.1.252。传入包含 `libraries/` 的上级目录，脚本只读这些依赖。
- JDK 21 和 Python 3.10 或更新版本。运行下方可选的 JVM 回归时另需与 NeoForge 1.21.1 匹配的 YSM 2.6.5 JAR。

将命令中的示意路径替换为本机路径。下面两条任选一条。

```sh
# 仅构建
python tools/build_neo.py /path/to/fix2.jar /path/to/game --jdk /path/to/jdk-21

# 构建并执行三个 JVM 测试套件
python tools/build_neo.py /path/to/fix2.jar /path/to/game --jdk /path/to/jdk-21 --test-ysm /path/to/ysm.jar
```

[构建脚本](../tools/build_neo.py)只重新编译 `OWNERS` 中的 13 个源文件，合并资源与元数据，检查压缩包条目、双语键和光影覆层 Mixin。其余类沿用基础 JAR。修改清单外的 Java 文件时，先核对它是否被纳入构建。基础 JAR 已含历史字节码补丁，请勿重复应用。

带 `--test-ysm` 时，脚本以 `-Xverify:all -ea` 运行 [SoundDeviceV3SelfTest](../tests/SoundDeviceV3SelfTest.java)、[CombatTacticsSuite](../tests/CombatTacticsSuite.java) 和 [VerifyBeta5NeoTest](../tests/VerifyBeta5NeoTest.java)。成功后会打印成品的 SHA-256 与文件路径。

## 安装前验证

用独立实例和空白世界测试。先完成[集市街教程](start.md)，再检查一次资源重载、存档重进、[日夜音轨](sound.md)和[近景人物动作](animations.md)。准备联机发布时，另用两名客户端验证[布局共享和位置同步](server.md#首次联调)。
