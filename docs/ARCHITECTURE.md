# itsl3 手机版架构说明

## 1. 模块划分

```
:core  (纯 Kotlin/JVM, Kotlinx Serialization, Commons Compress, XZ)
  ├─ account/       离线账号（UUID 规则与 Mojang 一致）+ 微软设备码 OAuth
  ├─ mojang/        版本清单、继承合并、Library 规则与 native classifier 解析
  ├─ download/      SHA-1 校验下载、BMCLAPI 镜像重写与回退、桌面 LWJGL 库过滤
  ├─ instance/      实例隔离目录、Mod 启停、.mrpack 导入与 overrides 解压
  ├─ runtime/       Ed25519 信封验签、JRE tar.xz 双层合并解压、符号链接逃逸防护
  ├─ launch/        LaunchPlanBuilder（LWJGL 替换、Cacio、环境变量、渲染器参数）
  ├─ touch/         触控布局模型、4 套预设、坐标/尺寸归一化与 JSON 编解码
  ├─ modrinth/      Modrinth 搜索、前置依赖递归解析与文件哈希校验下载
  ├─ diagnostic/    崩溃日志规则匹配（与桌面 CrashDoctor 规则对齐）
  ├─ share/         ITSL3- Base32 + CRC32 实例分享码（跨端互通）
  └─ plugin/        .itslpack 清单解析、版本兼容与手机权限白名单审查

:app   (Kotlin + Jetpack Compose Material 3)
  ├─ 主进程 MainActivity：5 Tab（首页 / 实例 / 资源 / 运行时 / 我的）+ MainViewModel
  ├─ :game 进程 GameActivity：SurfaceView 渲染底面 + 触控 HUD 叠加 + 日志浮层 + 崩溃总结
  └─ 原生桥：libpojavexec.so 通过 JNI_OnLoad 反射查找指定类名与方法签名
```

## 2. 原生桥 JNI 契约

`libpojavexec.so` 的 `JNI_OnLoad` 会反射查找：

1. `org.lwjgl.glfw.CallbackBridge` 的 6 个静态方法：
   - `accessAndroidClipboard(ILjava/lang/String;)Ljava/lang/String;`
   - `onGrabStateChanged(Z)V`
   - `onCursorShapeChanged(I)V`
   - `onGraphicOutput()V`（首帧回调，用于关闭启动遮罩）
   - `onDirectInputEnable()V`
   - `notifyLauncher(I[I)Z`
   并通过 `RegisterNatives` 注册 9 个 native 输入方法（见 `CallbackBridge.java` 中 `native` 方法声明）。
2. `com.movtery.zalithlauncher.bridge.ZLNativeInvoker`：
   - `jvmExit(IZ)V`（游戏退出回调）、`openLink(Ljava/lang/String;)V`、`querySystemClipboard()V`、`putClipboardData(Ljava/lang/String;Ljava/lang/String;)V`。
3. 可选 `com.movtery.zalithlauncher.game.input.CriticalNativeTest`（`@CriticalNative`），用于优化高频输入 JNI 开销。

游戏子 JVM 内的 GLFW 桥由 `egl_bridge.c` 在首帧渲染时自动调用补丁 LWJGL jar 中的桥类完成绑定。

## 3. 打包与文件系统关键约束

- 单 ABI `arm64-v8a`（`splits.abi`），`packaging.jniLibs.useLegacyPackaging = true` 且合并清单 `extractNativeLibs="true"`，确保所有 `.so` 真实解压到 `applicationInfo.nativeLibraryDir`（不能从 APK zip 内 mmap，因为 `dlopen` / `LD_LIBRARY_PATH` / 外部进程都需要真实文件路径）。
- 预置组件（`assets/components`）在首次运行时解压到 `filesDir/bundled-components`（约 45MB），LWJGL native 库按上游 `manifest.json` 做 SHA-1 校验。
- JRE 下载到 `filesDir/mc/components/<componentId>/`，安装后运行 `postPrepare` 处理：
  - JDK 8 `.pack` 文件调用原生目录下可执行二进制 `libunpack200.so`（文件名以 `./libunpack200.so` 执行）解包；
  - 复制 `libawt_xawt.so`、`libjsound.so` 至 JRE 对应 lib 目录，处理 `libfreetype.so.6` 名称；
  - 写入 `.post-ok` 标记后视为可用。

## 4. 进程隔离与日志

- 游戏运行在独立 `:game` 进程，崩溃或退出（`killProcess`）不会杀掉主启动器界面。
- `LoggerBridge.start(path)` 将子进程 stdout/stderr 重定向至 `filesDir/logs/latest-game.log`。
- 异常退出时 `:game` 进程通过 `CrashAnalyzer` 生成诊断摘要写入 `filesDir/last-crash.json`，主进程首页在 `onResume` 时读取展示。

## 5. 插件安全模型（第一阶段预留）

第二阶段计划接入 QuickJS。`PluginBridge` 已实现与电脑版一致的 `.itslpack` 格式读取和权限白名单：

- 允许：实例只读信息、Mod 启停、实例沙箱内文件读写、UI 声明式卡片/表单、白名单域名网络请求等 15 项。
- 拒绝：`process.manage`（任意子进程 / shell）、`files.fullAccess`（全盘任意文件访问）等桌面高危权限。

权限审查功能已集成在「我的 → 插件接口」页面，可直接选包测试。
