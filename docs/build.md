# 构建 Bustling

[首页](../README.md) · [使用指南](guide.md)

## 仓库目录

| 目录 | 内容 |
| --- | --- |
| [src/dev/bustling](../src/dev/bustling) | 布局编辑、人流模拟、网络同步与客户端界面 |
| [resources](../resources) | 模组元数据、语言、界面贴图与内置皮肤包 |
| [Blockbench](../Blockbench) | 工具模型工程与贴图 |
| [examples](../examples) | 可直接放入配置目录的示例皮肤包 |
| [tools](../tools) | 覆盖编译、资源校验与打包脚本 |
| [tests](../tests) | 布局、寻路、数据与工具回归测试 |

## NeoForge 1.21.1 构建步骤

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

[三端构建与验证](https://github.com/UQRARA/bustling/blob/main/docs/build.md) · [本分支联机说明](server.md)
