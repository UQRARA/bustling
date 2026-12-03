# 构建 Bustling

本分支面向 Minecraft Java 版 1.20.1 和 Forge 47.4.0。使用 JDK 17，在仓库根目录执行：

```sh
./gradlew build
```

Windows 使用 `gradlew.bat build`。首次构建需要下载 Gradle 和 Forge 依赖。

JAR 输出至 `build/libs/`。版本号以 `gradle.properties` 中的 `mod_version` 为准。安装时将 JAR 放入游戏实例的 `mods/` 目录。
