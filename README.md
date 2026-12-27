# itsl3 手机版（itsl3-mobile）

itsl3 的 Android 原生手机版启动器（**GPL-3.0** 开源）。运行底座参考并复用 [Zalith Launcher 2](https://github.com/ZalithLauncher/ZalithLauncher2) / PojavLauncher 的原生桥与补丁组件，**界面与业务交互完全采用 Kotlin + Jetpack Compose（Material 3）为触屏重新设计**（不复用桌面端 Qt/QML）。

## 已实现功能

- **账号**：离线账号（UUID 规则与 Mojang 一致）、微软 OAuth 设备码登录（支持自填 `clientId`）。
- **实例与版本**：Mojang 版本清单 / JSON / 客户端 / 库 / 资源下载（SHA-1 校验，BMCLAPI 镜像与回退）、独立实例目录隔离、Fabric Loader 安装、`.mrpack` 整合包导入。
- **Java 运行时**：JRE 8 / 17 / 21 按需从官方签名源下载，Ed25519 信封验签 + 每文件 SHA-256 校验 + 双层 `tar.xz` 合并解压 + `libunpack200` 解包 + 严格防 zip-slip / 符号链接逃逸。
- **游戏启动**：独立 `:game` 进程通过 JNI（`libpojavexec.so` + `VMLauncher.launchJVM`）拉起内嵌 HotSpot JVM；内置补丁版 LWJGL 3.3.3 / 3.4.1 与 Cacio（支持 Java 8 与 Java 17+ 界面菜单）；渲染器支持 **MobileGlues**、**GL4ES**、**NG-GL4ES（Krypton）**。
- **触控 HUD**：虚拟摇杆、可自定义按键与鼠标键、视角滑动与鼠标模式、聊天/键盘文字输入、4 套预设 + 拖拽布局编辑器（支持 JSON 导入/导出）。
- **实用工具**：Modrinth 搜索与自动前置依赖下载、实例 Mod 启停与本地导入、崩溃日志自动诊断（规则与桌面版 CrashDoctor 对齐）、**实例分享码**（`ITSL3-` Base32 + CRC32，与桌面版互通）、插件包权限收敛审查（预留接口）。

## 架构说明

- `:core`：纯 Kotlin JVM 模块（无 Android 依赖），包含下载、账号、实例、Fabric、Modrinth、JRE 组件管理、启动计划组装、触控布局模型、分享码与崩溃诊断，可独立运行 JUnit 测试。
- `:app`：Android 应用模块。主进程负责 Compose UI 与下载管理；`:game` 进程运行 `GameActivity` 并加载 `libpojavexec.so` 拉起子 JVM。
- **为什么用 Kotlin 启动器不影响游戏性能**：Minecraft 本身运行在独立的 HotSpot JVM 中，图形渲染走 `libmobileglues.so` / `libgl4es_114.so` 等 C/C++ 原生库（通过 JNI 调用）。启动器语言只负责准备参数与拉起进程，不决定游戏帧率；纯 Kotlin 还避免了为整套 C 桥维护复杂 NDK 交叉编译链，APK 体积与冷启动更可控。
- 详细原生契约与目录结构见 [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)。

## 构建要求

- JDK 17（需含 `javac`，推荐完整 OpenJDK 17 JDK）
- Android SDK Platform 35、Build-Tools 35（本工程构建时会按需补 Build-Tools 34）
- 只打包 `arm64-v8a`，真机需为 arm64（AArch64）设备

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./gradlew :core:test :app:assembleDebug --console=plain
# 若沙箱/机器的 ~/.gradle/init.gradle 与当前 Gradle 版本不兼容，可指定独立用户目录：
# ./gradlew -g ~/.gradle-itsl3 :core:test :app:assembleDebug
```

APK 输出：`app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`。

## 微软登录 clientId 说明

本仓库不硬编码任何第三方启动器的 OAuth `clientId`。离线账号开箱即用；如需微软正版登录，请在 Azure Portal 注册公共客户端应用并开启「允许公共客户端流」，然后在「我的 → 微软账号登录」中填入你的 Client ID（会自动持久化保存）。

## 运行时组件源

JRE 包托管在本仓库 GitHub Releases 的 `runtime-components-v1` 标签下（`catalog.json` 为 Ed25519 签名信封，内嵌公钥指纹见 `core/.../runtime/ComponentManager.kt`）。预置的补丁 LWJGL、Cacio 与原生桥 `.so` 随 APK 分发，安装时会解压到应用私有目录并做清单 SHA-1 校验。

## 许可证与上游致谢

本工程整体按 **GNU GPL-3.0** 发布（见 `LICENSE`）。因原生桥（`libpojavexec`、部分桥接 Java 类）与运行时组件来自或派生自 Zalith Launcher 2 / PojavLauncher 等 GPL 项目，上游版权与源码获取方式详见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。

本项目与 Mojang、Microsoft 无关。Minecraft 是 Mojang Synergies AB 的商标。
