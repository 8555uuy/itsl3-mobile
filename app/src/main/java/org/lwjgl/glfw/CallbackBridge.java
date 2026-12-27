package org.lwjgl.glfw;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;

import com.movtery.zalithlauncher.bridge.NativeLibraryLoader;

/**
 * 精简版 GLFW 输入回调桥（与 ZL2 libpojavexec.so 的 RegisterNatives 方法表一一对应）。
 * 触摸 HUD 直接调用本类的 public 包装方法，把按键/鼠标/滚轮事件送进游戏 JVM 的 GLFW 回调。
 */
public final class CallbackBridge {
    private CallbackBridge() {}

    public interface UiCallback {
        void onGrabStateChanged(boolean grab);
        void onGraphicOutput();
        boolean onNotifyLauncher(int type, int[] data);
    }

    private static volatile UiCallback uiCallback;
    private static volatile ClipboardManager clipboardManager;

    public static void init(Context appContext, UiCallback callback) {
        uiCallback = callback;
        clipboardManager = (ClipboardManager) appContext.getApplicationContext()
            .getSystemService(Context.CLIPBOARD_SERVICE);
    }

    public static void sendKeyAction(int key, int action, int mods) {
        nativeSendKey(key, 0, action, mods);
    }

    public static void sendKeyPress(int key) {
        nativeSendKey(key, 0, 1, 0);
        nativeSendKey(key, 0, 0, 0);
    }

    public static void sendMouseButton(int button, boolean down) {
        nativeSendMouseButton(button, down ? 1 : 0, 0);
    }

    public static void sendCursorPos(float x, float y) {
        nativeSendCursorPos(x, y);
    }

    public static void sendScroll(double x, double y) {
        nativeSendScroll(x, y);
    }

    public static void sendChar(char c) {
        nativeSendChar(c);
    }

    public static void resetInputState() {
        nativeResetInputState();
    }

    // ---- JNI_OnLoad GetStaticMethodID 回调（签名必须与 C 层完全一致） ----
    public static String accessAndroidClipboard(int mode, String str) {
        ClipboardManager cm = clipboardManager;
        if (cm == null) return "";
        try {
            if (mode == 0) {
                // 写入剪贴板
                cm.setPrimaryClip(ClipData.newPlainText("itsl3", str != null ? str : ""));
                return "";
            } else {
                // 读取剪贴板
                ClipData clip = cm.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0 && clip.getItemAt(0).getText() != null) {
                    return clip.getItemAt(0).getText().toString();
                }
            }
        } catch (Throwable ignored) {}
        return "";
    }

    public static void onGrabStateChanged(boolean grab) {
        UiCallback cb = uiCallback;
        if (cb != null) cb.onGrabStateChanged(grab);
    }

    public static void onCursorShapeChanged(int shape) { }

    public static void onGraphicOutput() {
        UiCallback cb = uiCallback;
        if (cb != null) cb.onGraphicOutput();
    }

    public static void onDirectInputEnable() { }

    public static boolean notifyLauncher(int type, int[] data) {
        UiCallback cb = uiCallback;
        return cb == null || cb.onNotifyLauncher(type, data);
    }

    // ---- RegisterNatives 目标方法（签名与 input_bridge_v3.c fcns 完全一致） ----
    public static native void nativeSetUseInputStackQueue(boolean useInputStackQueue);
    public static native boolean nativeSendChar(char codepoint);
    public static native boolean nativeSendCharMods(char codepoint, int mods);
    public static native void nativeSendKey(int key, int scancode, int action, int mods);
    public static native void nativeSendCursorPos(float x, float y);
    public static native void nativeSendMouseButton(int button, int action, int mods);
    public static native void nativeResetInputState();
    public static native void nativeSendScroll(double xoffset, double yoffset);
    public static native void nativeSendScreenSize(int width, int height);

    // 普通 JNI 符号导出（libpojavexec.so 中按标准命名导出）
    public static native int getCurrentFps();
    public static native void nativeSetGrabbing(boolean grab);
    public static native void nativeSetWindowAttrib(int attrib, int value);

    static {
        NativeLibraryLoader.loadPojavLib();
    }
}
