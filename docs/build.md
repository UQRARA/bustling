# 构建 Bustling

本分支面向 Minecraft Java 版 1.20.1 和 Fabric Loader 0.15.11。使用 JDK 17，在仓库根目录运行以下命令。

```sh
bash gradlew clean validateAccessWidener build --no-daemon
```

Windows 使用 `.\gradlew.bat clean validateAccessWidener build --no-daemon`。首次构建需要下载 Gradle、Fabric Loom 和 Fabric API 依赖。

可发布的重映射 JAR 输出至 `build/libs/`。运行时需要对应 Minecraft 1.20.1 的 Fabric API，构建使用 0.92.2+1.20.1。版本号以 `gradle.properties` 中的 `mod_version` 为准。安装时将 JAR 放入游戏实例的 `mods/` 目录。

[分支首页](../README.md) · [三端构建说明](https://github.com/UQRARA/bustling/blob/main/docs/build.md) · [实机检查示例](https://github.com/UQRARA/bustling/blob/main/docs/start.md)
