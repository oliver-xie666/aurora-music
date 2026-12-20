# ============================================================================
# Aurora Music release 混淆规则
# ============================================================================

# --- QuickJS 音源桥接（最高风险点）-----------------------------------------
# quickjs-kt 的 runtime.define("nativeBridge", NativeBridge::class.java, ...) 通过
# 反射读取接口方法并暴露给 JS 脚本。R8 一旦改写接口/实现类的方法名，脚本里
# nativeBridge.log/send/httpRequest/httpCancel/scheduleTimer/cancelTimer/onResolve
# 的调用会全部失效，五平台取链与歌词解析随之崩塌。必须连方法签名一起保留。
-keep interface cn.toside.music.nativeapp.data.engine.NativeBridge { *; }
-keep class * implements cn.toside.music.nativeapp.data.engine.NativeBridge { *; }

# quickjs-kt 库自身的 consumer rules 已保留 QuickJs / binding 注解类，此处不重复。

# --- 反射与序列化通用保护 ---------------------------------------------------
# 持久化数据均为手写 org.json.JSONObject，无 Gson/Moshi 字段反射依赖。
# 保留注解与泛型签名，避免 Compose / 协程 / androidx 依赖的运行时元数据丢失。
-keepattributes *Annotation*
-keepattributes Signature
-keepattributes InnerClasses, EnclosingMethod

# 枚举的 values()/valueOf() 可能被反射调用（音质/平台标识读取）。
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Parcelable / Serializable 由 android 默认规则保留，此处显式化以防裁剪。
-keepclassmembers class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator CREATOR;
}

# JNI native 方法名不可改写（quickjs-kt 通过 JNI 调用 .so）。
-keepclasseswithmembernames class * {
    native <methods>;
}
