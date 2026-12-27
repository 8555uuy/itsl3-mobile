# 第三方组件声明与源码对应说明

itsl3 手机版（`itsl3-mobile`）整体以 **GNU General Public License v3.0** 开源发布。
本工程使用、修改或链接了以下第三方开源项目与组件。相应组件的版权仍归原作者所有。

## 1. Zalith Launcher 2（GPL-3.0）

- 上游仓库：https://github.com/ZalithLauncher/ZalithLauncher2
- 许可证：GPL-3.0（含附加条款；本项目不使用其品牌名 Zalith / ZalithLauncher / ZL 作为产品名，界面与品牌均为独立实现）
- 本工程使用的部分：
  - `app/src/main/jniLibs/arm64-v8a/` 中的预编译原生库（从 Zalith Launcher 2 官方发布包 v2.9.3 时期提取的 arm64-v8a `.so`，未做二进制修改，仅选择性保留启动必需库），SHA-256 见 `docs/native-libs-sha256.txt`。
  - `app/src/main/java/com/movtery/zalithlauncher/bridge/` 中的 `ZLBridge.java`、`LoggerBridge.java` 保留原 GPL 版权头；`ZLNativeInvoker.kt` 与 `NativeLibraryLoader.java` 为适配本工程包名与加载顺序编写的兼容实现。
  - `com/oracle/dalvik/VMLauncher.java`（源自 PojavLauncher 项目约定接口）。
  - `app/src/main/assets/components/` 中的补丁版 LWJGL（3.3.3、3.4.1）、Cacio / Cacio17 与 `MioLaunchWrapper.jar`，均提取自上述官方发布包的运行时资产。

## 2. PojavLauncher（GPL-3.0 / LGPL 部分组件）

- 上游仓库：https://github.com/PojavLauncherTeam/PojavLauncher
- 原生桥 `libpojavexec.so` / `libpojavexec_awt.so`、`CallbackBridge` 接口约定、`VMLauncher.launchJVM` 调用方式源自 PojavLauncher / ZalithLauncher 技术体系。

## 3. 图形与声音转译 / 桥接库

- **MobileGlues**（LGPL / 上游指定开源许可）：https://github.com/Swung0x48/MobileGlues —— `libmobileglues.so`，将桌面 OpenGL 调用转换到 GLES 3.x。
- **GL4ES / NG-GL4ES**：https://github.com/ptitSeb/gl4es 与 ZalithLauncher 分支 —— `libgl4es_114.so`、`libng_gl4es.so`。
- **ANGLE**（BSD-3-Clause）：https://github.com/google/angle —— `libEGL_angle.so`、`libGLESv2_angle.so`。
- **bytehook**（MIT）：https://github.com/bytedance/bite-hook —— `libbytehook.so`。
- **libc++_shared.so**（Apache-2.0 WITH LLVM-exception）：LLVM libc++ 运行时。

## 4. Java 运行时与 GUI 组件

- **OpenJDK / JRE（arm64 Android 移植）**：GPL-2.0 with Classpath Exception。运行时按需下载，来源与哈希由签名清单 `catalog.json` 指定；打包配置为 JRE 8 / 17 / 21 的 universal + bin-arm64 组合。
- **LWJGL（补丁版）**：https://github.com/LWJGL/lwjgl3 —— BSD-3-Clause（部分子组件 MIT），适配 Android / Pojav 环境构建。
- **Cacio / Cacio17**：OpenJDK 生态的无头 / 兼容 AWT 工具包（GPL-2.0 with Classpath Exception），用于在 Android Surface 上提供桌面 Swing/AWT 支持。

## 5. 源码获取对应说明

按照 GPL-3.0 第 6 条「对应源码（Corresponding Source）」要求：

- 本仓库源码即为其自身 Kotlin/Java 桥接层、Compose UI 与 `:core` 模块的完整对应源码（见 GitHub 仓库对应 Release 的 tag）。
- 未修改的第三方预编译 `.so` 与补丁 jar 的对应源码位于上列上游项目官方仓库；提取来源包为 Zalith Launcher 2 官方 Release（https://github.com/ZalithLauncher/ZalithLauncher2/releases）。原始提取文件及 SHA-256 清单已公开记录于 `docs/native-libs-sha256.txt`，保证来源可追溯。
