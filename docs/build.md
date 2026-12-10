# 构建 Bustling

当前源码以 **Bustling 0.1.0-beta.4** 的基础 JAR 提供历史类和资源。覆盖编译使用 Java 21、Python 3、NeoForge 21.1.x 客户端的 `libraries` 目录，以及 `ecj.jar`、`asm.jar`、`asm-tree.jar`。回归检查还需要 `gson.jar`。

1. 从构建依赖 ZIP 解压基础 JAR，放到 `deps/`。该 JAR 的 SHA-256 为 `65cdc71988b4b0efb366c2f227e13dc39097a47d345c679689d32fc9ebd55bb3`。[构建依赖](https://files.catbox.moe/ylx3eg.zip)
2. 将 JEI 公共 API 保存为构建工具目录中的 `jei-common-api.jar`。它只参与编译。游戏里安装 JEI 后才会显示工具条目。[JEI 19.25.1.334 公共 API](https://maven.blamejared.com/mezz/jei/jei-1.21.1-common-api/19.25.1.334/jei-1.21.1-common-api-19.25.1.334.jar)
3. 在仓库根目录运行下列命令，替换客户端依赖和构建工具的路径。

```sh
python3 tools/compile_skin_packs.py deps/bustling-0.1.0-beta.4.jar /path/to/libraries /path/to/build-tools
python3 tools/package_release.py deps/bustling-0.1.0-beta.4.jar
version=$(sed -n 's/^mod_version=//p' gradle.properties)
python3 tests/run.py classes "build/bustling-$version.jar" /path/to/build-tools
python3 tools/export_bb_models.py validate
```

发行版本号以 `gradle.properties` 为准。构建产物写入 `build/`。

服务端分支的回归会使用上一步编译记录的游戏类路径，直接用 Minecraft 的缓冲区验证协议。请在同一台机器先编译，再运行回归。归档使用固定的条目时间；使用相同的基础 JAR、编译器、游戏依赖和压缩实现，可以比较两次构建的 SHA-256。

Linux 环境可另外运行真实维度与服务端配额回归。将第一个参数指向已安装且已接受 EULA 的 NeoForge 21.1.x 服务端。脚本借用其 libraries，在临时世界内启动专用服并向测试 JAR 副本加入探针，结束后清理。

```sh
python3 tests/run_dedicated.py /path/to/server build/bustling-0.18.0.jar /path/to/build-tools
```
