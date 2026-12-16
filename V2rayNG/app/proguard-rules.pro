# Cypher hardening (Phase 2, owner order 2026-12-15): aggressive R8.
# Release builds obfuscate + shrink; the rules below keep ONLY the
# surfaces that break under renaming: Gson-persisted field names, JNI
# entry points, enum name() round-trips, Parcelable CREATORs and
# WorkManager worker construction. Everything else — including all
# closed logic — is renamed, repackaged and stripped of source-file
# names. Decoy material in the closed module carries its own @Keep
# annotations, so nothing here names it.
#
# Honest limit: R8 raises decompilation cost; it does not make the
# APK unopenable (an APK is a zip) and it does not hide behaviour
# from anyone who runs/traces the app.

# --- Aggressive obfuscation -------------------------------------------
-allowaccessmodification
# NOTE: -overloadaggressively was tried first (2026-12-15) and made
# the Build APK CI step run >38 min (vs ~17 min without R8) on this
# app; it is deliberately omitted. Repackaging + renaming already
# remove the readable structure; overload reuse adds little.
-repackageclasses ''
# Hide original source file names in stack traces.
-renamesourcefileattribute SourceFile

# Attributes reflection/serialization genuinely need. SourceFile and
# LineNumberTable are deliberately NOT kept.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# --- Gson DTOs ---------------------------------------------------------
# Field names are persisted in MMKV (profiles, subscriptions) and are
# the Xray config JSON keys sent to the core. Renaming a field breaks
# stored data and the core protocol. The dto tree is upstream-public,
# so keeping its names costs no secrecy.
-keep class com.v2ray.ang.dto.** { *; }
# Enum constants are serialized by name() inside those DTOs.
-keep class com.v2ray.ang.enums.** { *; }
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
# Gson itself: generic signatures + Unsafe allocation paths.
-keep class com.google.gson.** { *; }

# --- Native / JNI ------------------------------------------------------
# gomobile (libv2ray.aar): Go runtime resolves these by name.
-keep class go.** { *; }
-keep class libv2ray.** { *; }
# MMKV JNI.
-keep class com.tencent.mmkv.** { *; }
# Any class declaring a native method keeps its name and the method
# name (hev tun2socks, the closed crypto fragment, ...).
-keepclasseswithmembernames class * {
    native <methods>;
}

# --- Android framework contracts --------------------------------------
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}
# WorkManager instantiates workers by class name (also across app
# updates, from its own database), so worker names must be stable.
-keep class * extends androidx.work.ListenableWorker {
    <init>(android.content.Context, androidx.work.WorkerParameters);
}
