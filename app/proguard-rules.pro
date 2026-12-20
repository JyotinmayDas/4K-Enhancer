# R8 Full-Mode DEX Code Optimization & Shrinking Rules

# Enable aggressive class merging, inlining, and repackaging for compact DEX
-allowaccessmodification
-repackageclasses 'o'

# Strip debug/verbose logging calls from release DEX bytecode
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Preserve Room database & DAO implementations
-keep class * extends androidx.room.RoomDatabase
-keep class * extends androidx.room.RoomDatabase$Callback
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>(...);
}
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao class * { *; }
-keep class com.example.data.local.** { *; }

# Keep Media3 Transformer, ExoPlayer, GL effects, and audio DSP hooks
-keepclassmembers class * implements androidx.media3.effect.GlEffect { *; }
-keepclassmembers class * implements androidx.media3.effect.GlShaderProgram { *; }
-keepclassmembers class * implements androidx.media3.common.audio.AudioProcessor { *; }
-dontwarn androidx.media3.**

# Kotlin Coroutines & Flow
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.**

# Preserve ViewModel constructors invoked by AndroidViewModelFactory
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    public <init>(android.app.Application);
}
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    public <init>();
}
