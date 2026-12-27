package com.itsl3.mobile

import android.app.Application
import android.content.Context
import com.movtery.zalithlauncher.bridge.ZLNativeInvoker

class ItsL3Application : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        ZLNativeInvoker.appContext = applicationContext
    }

    companion object {
        lateinit var instance: ItsL3Application
            private set
    }
}

/** 所有共享文件根目录（Minecraft、组件、实例均位于应用私有目录下） */
object AppPaths {
    fun mcRoot(context: Context) = java.io.File(context.filesDir, "mc").apply { mkdirs() }
    fun bundleRoot(context: Context) = java.io.File(context.filesDir, "bundled-components").apply { mkdirs() }
    fun cacheTmp(context: Context) = java.io.File(context.cacheDir, "jvm-tmp").apply { mkdirs() }
    fun nativeLibDir(context: Context): String = context.applicationInfo.nativeLibraryDir
    fun defaultLogFile(context: Context) = java.io.File(context.filesDir, "logs/latest-game.log").apply {
        parentFile?.mkdirs()
    }
}
