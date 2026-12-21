package dev.dsmnh.horizon.clear.util;

import java.lang.reflect.Method;

import org.bukkit.Bukkit;

/**
 * 把本服播报同步到其它子服。
 *
 * <p>Crucible 混合端里插件与模组同进程，但类加载器隔离，插件不能直接引用模组类。
 * 这里用反射调用 AEMobileChat 的 {@code bridge.BroadcastBridge.publish(String)}：
 * 模组没装、版本过旧或调用失败时只记一次日志，本地播报照常。
 */
public final class CrossServerBroadcast {

    private static final String TARGET = "com.huaxidesu.gtnchat.bridge.BroadcastBridge";
    private static final String METHOD = "publish";

    private static Method method;
    private static boolean resolved;
    private static boolean warned;

    private CrossServerBroadcast() {}

    /** 转发一条公开播报。接收端会去掉颜色码、统一灰化并加来源服前缀。 */
    public static void publish(String text) {
        if (text == null || text.isEmpty()) return;
        Method m = resolve();
        if (m == null) return;
        try {
            m.invoke(null, text);
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                Bukkit.getLogger().warning("[HorizonClear] 跨服播报失败（不影响本服播报）：" + t);
            }
        }
    }

    private static synchronized Method resolve() {
        if (resolved) return method;
        resolved = true;
        try {
            Class<?> bridge = Class.forName(TARGET);
            method = bridge.getMethod(METHOD, String.class);
        } catch (Throwable t) {
            method = null;
        }
        return method;
    }
}
