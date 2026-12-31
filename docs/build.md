# 构建 Bustling

本分支面向 Minecraft Java 版 1.20.1 和 Forge 47.3.0。使用 JDK 17，在仓库根目录运行以下命令。

```sh
bash gradlew clean build --no-daemon
```

Windows 使用 `.\gradlew.bat clean build --no-daemon`。首次构建需要下载 Gradle 和 Forge 依赖。

JAR 输出至 `build/libs/`。版本号以 `gradle.properties` 中的 `mod_version` 为准。安装时将 JAR 放入游戏实例的 `mods/` 目录。

[分支首页](../README.md) · [三端构建说明](https://github.com/UQRARA/bustling/blob/main/docs/build.md) · [实机检查示例](https://github.com/UQRARA/bustling/blob/main/docs/start.md)
