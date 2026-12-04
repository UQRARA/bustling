# 构建 Bustling

本分支面向 Minecraft Java 版 1.20.1 和 Fabric Loader 0.15.11。使用 JDK 17，在仓库根目录执行：

```sh
./gradlew build
```

Windows 使用 `gradlew.bat build`。首次构建需要下载 Gradle、Fabric Loom 和 Fabric API 依赖。

可发布的重映射 JAR 输出至 `build/libs/`。运行时需要对应 Minecraft 1.20.1 的 Fabric API，构建使用 0.92.2+1.20.1。版本号以 `gradle.properties` 中的 `mod_version` 为准。安装时将 JAR 放入游戏实例的 `mods/` 目录。
