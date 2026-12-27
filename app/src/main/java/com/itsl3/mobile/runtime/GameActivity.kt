package com.itsl3.mobile.runtime

import com.itsl3.mobile.AppPaths
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import com.itsl3.mobile.core.diagnostic.CrashAnalyzer
import com.itsl3.mobile.core.diagnostic.Diagnosis
import com.itsl3.mobile.core.launch.RendererOption
import com.itsl3.mobile.core.touch.TouchLayoutCodec
import com.itsl3.mobile.core.touch.TouchPreset
import com.itsl3.mobile.core.touch.TouchPresets
import com.itsl3.mobile.touch.TouchInputSink
import com.itsl3.mobile.touch.TouchOverlayHost
import com.itsl3.mobile.ui.ItsL3Theme
import com.movtery.zalithlauncher.bridge.LoggerBridge
import com.movtery.zalithlauncher.bridge.ZLBridge
import com.movtery.zalithlauncher.bridge.ZLNativeInvoker
import com.oracle.dalvik.VMLauncher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.lwjgl.glfw.CallbackBridge
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class GameActivity : ComponentActivity() {
    private val logFlow = MutableSharedFlow<String>(extraBufferCapacity = 1000)
    private val logLines = mutableStateListOf<String>()
    private val surfaceDeferred = CompletableDeferred<Surface>()
    private var surfaceView: SurfaceView? = null

    private var phaseText by mutableStateOf("正在准备启动…")
    private var progress by mutableStateOf(0f)
    private var failedReason by mutableStateOf<String?>(null)
    private var exitInfo by mutableStateOf<String?>(null)
    private var diagnoses by mutableStateOf<List<Diagnosis>>(emptyList())
    private var gameRendering by mutableStateOf(false)
    private var showLog by mutableStateOf(false)
    private var showExitConfirm by mutableStateOf(false)
    private var inputReady = false

    private val jvmExited = AtomicBoolean(false)
    private val loggerStarted = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lockObject = Any()

    private val touchSink = object : TouchInputSink {
        override fun key(key: Int, down: Boolean) {
            if (inputReady || gameRendering) CallbackBridge.sendKeyAction(key, if (down) 1 else 0, 0)
        }
        override fun mouse(button: Int, down: Boolean) {
            if (inputReady || gameRendering) CallbackBridge.sendMouseButton(button, down)
        }
        override fun cursorPos(x: Float, y: Float) {
            if (inputReady || gameRendering) CallbackBridge.sendCursorPos(x, y)
        }
        override fun char(c: Char) { CallbackBridge.sendChar(c) }
        override fun scroll(dx: Double, dy: Double) { CallbackBridge.sendScroll(dx, dy) }
        override fun reset() { CallbackBridge.resetInputState() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        hideSystemBars()

        val instanceId = intent.getStringExtra("instanceId") ?: run { finish(); return }
        val renderer = runCatching { RendererOption.valueOf(intent.getStringExtra("renderer") ?: "MOBILE_GLUES") }.getOrDefault(RendererOption.MOBILE_GLUES)
        val prefs = getSharedPreferences("itsl3_mobile_settings", Context.MODE_PRIVATE)
        val sourceMode = if (prefs.getString("sourceMode", "BMCLAPI") == "OFFICIAL") com.itsl3.mobile.core.download.DownloadSourceMode.OFFICIAL else com.itsl3.mobile.core.download.DownloadSourceMode.BMCLAPI

        lifecycleScope.launch {
            logFlow.collect { line ->
                logLines.add(line)
                while (logLines.size > 300) logLines.removeAt(0)
            }
        }

        val sv = SurfaceView(this)
        sv.setZOrderMediaOverlay(true)
        sv.holder.setFormat(PixelFormat.RGB_888)
        sv.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                holder.surface?.let { if (!surfaceDeferred.isCompleted) surfaceDeferred.complete(it) }
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
            override fun surfaceDestroyed(holder: SurfaceHolder) {}
        })
        surfaceView = sv

        setContent {
            ItsL3Theme {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    AndroidView(factory = { sv }, modifier = Modifier.fillMaxSize())

                    // 触控 HUD：在游戏未退出且未报错时显示
                    if (exitInfo == null && failedReason == null) {
                        val preset = rememberTouchPreset()
                        TouchOverlayHost(
                            preset = preset,
                            sensitivity = prefs.getFloat("touchSensitivity", 1.4f),
                            sink = touchSink,
                            onPresetChange = { np -> saveTouchPreset(np) },
                            editMode = false,
                            onExitGame = { confirmAndExit() },
                            onToggleLog = { showLog = !showLog },
                            showLogState = showLog,
                        )
                    }

                    // 启动进度浮层
                    if (exitInfo == null && failedReason == null && !gameRendering) {
                        Surface(
                            modifier = Modifier.align(Alignment.Center).padding(24.dp).widthIn(max = 460.dp),
                            color = Color(0xE61B222B), shape = RoundedCornerShape(18.dp),
                        ) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("正在启动 Minecraft", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                                Text(phaseText, color = Color(0xFFB0BEC5), fontSize = 13.sp)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { showLog = !showLog }) { Text(if (showLog) "隐藏实时日志" else "显示实时日志") }
                                    TextButton(onClick = { confirmAndExit() }) { Text("取消并退出", color = MaterialTheme.colorScheme.error) }
                                }
                            }
                        }
                    }

                    // 实时日志浮层（顶部左侧）
                    if (showLog) {
                        Surface(
                            modifier = Modifier.align(Alignment.TopStart).padding(12.dp).widthIn(max = 520.dp).heightIn(max = 240.dp),
                            color = Color(0xB8000000), shape = RoundedCornerShape(10.dp),
                        ) {
                            Column(Modifier.verticalScroll(rememberScrollState()).padding(10.dp)) {
                                Text("实时日志（最近 ${logLines.size} 行）", color = Color(0xFF80CBC4), fontSize = 11.sp)
                                logLines.takeLast(24).forEach { line ->
                                    Text(line, color = Color(0xFFE0E0E0), fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 2)
                                }
                            }
                        }
                    }

                    // 错误 / 退出总结面板
                    val err = failedReason
                    val exit = exitInfo
                    if (err != null || exit != null) {
                        Surface(
                            modifier = Modifier.align(Alignment.Center).padding(20.dp).fillMaxWidth(0.85f).heightIn(max = 420.dp),
                            color = Color(0xF21A2129), shape = RoundedCornerShape(18.dp),
                        ) {
                            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(if (err != null) "游戏启动失败" else "游戏已退出", color = if (err != null) MaterialTheme.colorScheme.error else Color(0xFF81C784), fontWeight = FontWeight.Bold, fontSize = 20.sp)
                                if (err != null) Text(err!!, color = Color(0xFFECEFF1), fontSize = 13.sp)
                                if (exit != null) Text(exit!!, color = Color(0xFFB0BEC5), fontSize = 13.sp)
                                if (diagnoses.isNotEmpty()) {
                                    diagnoses.forEach { d ->
                                        Surface(color = Color(0x33795548), shape = RoundedCornerShape(10.dp)) {
                                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text("诊断 [${d.ruleId}]：${d.summary}", color = Color(0xFFFFCC80), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                                d.suggestions.forEach { s -> Text("• $s", color = Color(0xFFE0E0E0), fontSize = 12.sp) }
                                            }
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(onClick = { copyLogToClipboard() }) { Text("复制日志") }
                                    OutlinedButton(onClick = {
                                        showLog = !showLog
                                    }) { Text(if (showLog) "收起日志" else "查看完整日志") }
                                    Button(onClick = { closeGameProcess() }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("返回启动器") }
                                }
                            }
                        }
                    }

                    if (showExitConfirm) {
                        AlertDialog(
                            onDismissRequest = { showExitConfirm = false },
                            title = { Text("结束当前游戏？") },
                            text = { Text("将终止 :game 进程中的 Java 游戏（未保存的世界内操作请先退出到主菜单）。") },
                            confirmButton = {
                                Button(onClick = { showExitConfirm = false; closeGameProcess() }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("结束游戏") }
                            },
                            dismissButton = { TextButton(onClick = { showExitConfirm = false }) { Text("继续游玩") } },
                        )
                    }
                }
            }
        }

        lifecycleScope.launch(Dispatchers.IO) {
            runGame(instanceId, renderer, sourceMode)
        }
    }

    private fun confirmAndExit() {
        runOnUiThread { showExitConfirm = true }
    }

    private fun rememberTouchPreset(): TouchPreset {
        val presetId = intent.getStringExtra("touchPresetId") ?: getSharedPreferences("itsl3_mobile_settings", Context.MODE_PRIVATE).getString("touchPresetId", "default") ?: "default"
        val customFile = File(File(filesDir, "touch-layouts"), "${presetId}_custom.json")
        val base = TouchPresets.byId(presetId)
        return TouchLayoutCodec.loadFromFile(customFile, base)
    }

    private fun saveTouchPreset(p: TouchPreset) {
        val f = File(File(filesDir, "touch-layouts"), "${p.id}_custom.json")
        TouchLayoutCodec.saveToFile(f, p)
    }

    private fun appendLogLine(line: String) {
        runOnUiThread {
            logLines.add(line)
            while (logLines.size > 300) logLines.removeAt(0)
        }
    }

    private suspend fun runGame(instanceId: String, renderer: RendererOption, sourceMode: com.itsl3.mobile.core.download.DownloadSourceMode) {
        try {
            val runner = AndroidGameRunner(this, OkHttpTransport())
            val widthPx = resources.displayMetrics.widthPixels
            val heightPx = resources.displayMetrics.heightPixels
            val prepared = runner.prepare(instanceId, renderer, sourceMode, widthPx, heightPx) { f, msg ->
                runOnUiThread { progress = f; phaseText = msg }
            }

            // 准备 Surface
            withContext(Dispatchers.Main) {
                surfaceDeferred.await()
            }

            val logFile = com.itsl3.mobile.AppPaths.defaultLogFile(this)
            LoggerBridge.start(logFile.absolutePath)
            loggerStarted.set(true)
            LoggerBridge.setListener(LoggerBridge.EventLogListener { line ->
                // C 管道读取线程回调；记录崩溃证据并转发 UI
                appendLogLine(line)
            })

            CallbackBridge.init(applicationContext, object : CallbackBridge.UiCallback {
                override fun onGrabStateChanged(grab: Boolean) {}
                override fun onGraphicOutput() {
                    runOnUiThread { gameRendering = true; inputReady = true }
                }
                override fun onNotifyLauncher(type: Int, data: IntArray?): Boolean = true
            })
            ZLNativeInvoker.hostCallback = object : ZLNativeInvoker.HostCallback {
                override fun onJvmExit(exitCode: Int, isSignal: Boolean) {
                    jvmExited.set(true)
                    runOnUiThread {
                        exitInfo = "Java 返回码：$exitCode" + (if (isSignal) "（收到信号终止）" else "")
                        runCrashDiagnosis()
                    }
                }
            }

            withContext(Dispatchers.Main) {
                LoggerBridge.appendTitle("itsl3 mobile env")
                for ((k, v) in prepared.plan.env) {
                    runCatching { android.system.Os.setenv(k, v, true) }
                }
                // ZL2 环境补充（用于游戏 JVM attach 回 Dalvik）
                runCatching { android.system.Os.setenv("DALVIK_JAVAVM", ZLBridge.getJavaVMPointer().toString(), true) }
                runCatching { android.system.Os.setenv("DALVIK_APPLICATION", ZLBridge.jObjectToString(applicationContext), true) }

                val surface = surfaceDeferred.getCompleted()
                ZLBridge.setupBridgeWindow(surface)
                runCatching { CallbackBridge.nativeSendScreenSize(widthPx, heightPx) }

                withContext(Dispatchers.IO) {
                    ZLBridge.setLdLibraryPath(prepared.plan.ldLibraryPath)
                    LoggerBridge.appendTitle("DLOPEN Java Runtime")
                    val dlSet = LinkedHashSet<String>()
                    dlSet.addAll(prepared.plan.dlopenPaths)
                    prepared.jreDir.walkTopDown().maxDepth(6)
                        .filter { it.isFile && it.name.endsWith(".so") }.forEach { dlSet.add(it.absolutePath) }
                    for (path in dlSet) {
                        if (File(path).exists()) {
                            val ok = ZLBridge.dlopen(path)
                            if (!ok) LoggerBridge.appendInfo("WARN dlopen returned false: $path")
                        }
                    }
                    ZLBridge.dlopen("${AppPaths.nativeLibDir(this@GameActivity)}/libopenal.so")
                    ZLBridge.dlopen("${AppPaths.nativeLibDir(this@GameActivity)}/libjsound.so")

                    LoggerBridge.appendTitle("JVM Args")
                    val it = prepared.plan.jniArgs.iterator()
                    while (it.hasNext()) {
                        val a = it.next()
                        if (a == "--accessToken" && it.hasNext()) {
                            it.next()
                            LoggerBridge.appendInfo(a); LoggerBridge.appendInfo("***")
                            continue
                        }
                        LoggerBridge.appendInfo(a)
                    }

                    runOnUiThread { phaseText = "正在创建游戏 Java 虚拟机…" }
                    ZLBridge.setupExitMethod(applicationContext)
                    ZLBridge.initializeGameExitHook()
                    ZLBridge.chdir(prepared.gameDir.absolutePath)

                    inputReady = true
                    runCatching { CallbackBridge.nativeSetUseInputStackQueue(false) }

                    val exitCode = VMLauncher.launchJVM(prepared.plan.jniArgs.toTypedArray())
                    LoggerBridge.append("Java Exit code: $exitCode")
                    if (jvmExited.compareAndSet(false, true)) {
                        runOnUiThread {
                            exitInfo = "Java 返回码：$exitCode"
                            runCrashDiagnosis(exitCode)
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            runCatching { LoggerBridge.append("FATAL: ${t.stackTraceToString()}") }
            withContext(Dispatchers.Main) {
                failedReason = t.message ?: t.javaClass.simpleName
                runCrashDiagnosis()
            }
        }
    }

    private fun runCrashDiagnosis(exitCode: Int? = null) {
        runCatching {
            val logFile = com.itsl3.mobile.AppPaths.defaultLogFile(this)
            val text = if (logFile.isFile) logFile.readText().takeLast(180_000) else logLines.joinToString("\n")
            val found = CrashAnalyzer.analyze(text).filter { d ->
                // 正常退出码 0 且没有明显错误时不弹崩溃规则
                (exitCode ?: -1) != 0 || "GL" in d.ruleId || "OOM" in d.ruleId
            }
            diagnoses = found
            // 保存给主进程首页展示
            val root = JSONObject()
            root.put("time", System.currentTimeMillis())
            root.put("exitCode", exitCode ?: -999)
            val arr = JSONArray()
            for (d in found) {
                arr.put(JSONObject().put("ruleId", d.ruleId).put("summary", d.summary).put("suggestions", JSONArray(d.suggestions)))
            }
            root.put("items", arr)
            File(filesDir, "last-crash.json").writeText(root.toString())
        }
    }

    private fun copyLogToClipboard() {
        runCatching {
            val logFile = com.itsl3.mobile.AppPaths.defaultLogFile(this)
            val text = if (logFile.isFile) logFile.readText().takeLast(200_000) else logLines.joinToString("\n")
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("itsl3-log", text))
            phaseText = "日志已复制到剪贴板"
        }
    }

    private fun closeGameProcess() {
        jvmExited.set(true)
        finish()
        // :game 进程独立，结束 Activity 后彻底杀掉该进程内的游戏 JVM，避免僵尸进程占用内存
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    override fun onBackPressed() {
        showExitConfirm = true
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.hide(android.view.WindowInsets.Type.systemBars())
            window.insetsController?.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing && !jvmExited.get() && failedReason == null) {
            runCatching { android.os.Process.killProcess(android.os.Process.myPid()) }
        }
    }
}
