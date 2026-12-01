# ProGuard / R8 keep rules for Lazy Assistant Android app
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve domain models and enums used in state/reflection
-keep class satti.ibraheem.model.** { *; }
-keep class satti.ibraheem.util.QrConnectionPayload { *; }

# Preserve Room database & entities
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }

# Keep OkHttp / Conscrypt / Room / Coroutines / ZXing / CameraX internals clean under R8 shrinking
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
