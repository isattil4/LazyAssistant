# ProGuard / R8 keep rules for Lazy Assistant Android app
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve domain models and enums used in state/reflection
-keep class satti.ibraheem.model.** { *; }
-keep class satti.ibraheem.util.QrConnectionPayload { *; }

# Keep OkHttp / Conscrypt / Room / Coroutines internals clean if R8 shrinking is enabled
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
