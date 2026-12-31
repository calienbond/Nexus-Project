# Nexus Project R8 / ProGuard Hardening Rules
# Preserves stack trace line numbers safely for diagnostics without leaking source paths.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# Llamatik JNI native llama.cpp bridge
-keep class com.llamatik.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# WebRTC P2P engine (JNI callbacks & reflection)
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**

# Bundled ML Kit (on-device, zero play-services-mlkit)
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**

# Room entities, DAOs, and database subclasses
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-dontwarn androidx.room.paging.**

# OkHttp optional platform classes
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# App models & JSON bridge helpers
-keep class com.example.data.model.** { *; }
-keep class com.example.engine.** { *; }
-keep class com.example.BuildConfig { *; }
