# =============================================================================
# DynamicCore — ProGuard / R8 Rules
# =============================================================================

# Preserve line numbers, source file names, generics and annotation metadata
# for readable crash reports (CrashReportActivity / AppPreferences.installCrashLogger),
# Compose, Coroutines, and reflection.
-keepattributes SourceFile,LineNumberTable
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

# -----------------------------------------------------------------------------
# @androidx.annotation.Keep
# -----------------------------------------------------------------------------
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

# -----------------------------------------------------------------------------
# Cross-module reflection: BitChordListenerService -> Weather module
# See: features/lyrics/.../BitChordListenerService.kt (onListenerConnected)
#   Class.forName("com.dynamiccore.weather.data.weather.WeatherRepository")
#   Class.forName("com.dynamiccore.weather.ui.weather.WeatherIslandNotifier")
#   notifierClass.getMethod("publishWeather", cached.javaClass)
# -----------------------------------------------------------------------------
-keep class com.dynamiccore.weather.data.weather.WeatherRepository {
    public static final com.dynamiccore.weather.data.weather.WeatherRepository INSTANCE;
    public kotlinx.coroutines.flow.StateFlow getState();
    public void refreshAsync(android.content.Context, boolean);
}
-keep class com.dynamiccore.weather.ui.weather.WeatherIslandNotifier {
    public <init>(android.content.Context);
    public void publishWeather(com.dynamiccore.weather.data.weather.WeatherState);
}
-keep class com.dynamiccore.weather.data.weather.WeatherState { *; }

# -----------------------------------------------------------------------------
# Android Framework Services & WorkManager Workers (instantiated by reflection)
# -----------------------------------------------------------------------------
-keep public class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep public class * extends android.service.notification.NotificationListenerService
-keep public class * extends android.accessibilityservice.AccessibilityService
-keep public class * extends android.service.media.MediaBrowserService
-keep public class * extends android.content.ContentProvider
-keep public class com.dynamiccore.** extends android.app.Service
-keep public class com.dynamiccore.** extends android.content.BroadcastReceiver
-keep public class com.bitchord.** extends android.content.BroadcastReceiver
-keep public class com.livematch.** extends android.app.Service
-keep public class com.livematch.** extends android.content.BroadcastReceiver

# Preserve Parcelable CREATOR fields for IPC / RemoteViews / Wearable bundles
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

# -----------------------------------------------------------------------------
# Enums persisted via .name / .valueOf(String) or .values()[ordinal]
# - MatchStateRepository JSON persistence (MatchPeriod, EventSide, MatchEventType)
# - WeatherIslandNotifier / WeatherFrameAnimator picKey & cache keys
# - LyricsRepository persisted vocal role ordinal (VocalRole)
# -----------------------------------------------------------------------------
-keep enum com.livematch.island.model.MatchPeriod { *; }
-keep enum com.livematch.island.model.EventSide { *; }
-keep enum com.livematch.island.model.MatchEventType { *; }
-keep enum com.dynamiccore.weather.data.weather.WeatherConditionCategory { *; }
-keep enum com.bitchord.island.VocalRole { *; }

# -----------------------------------------------------------------------------
# Third-party libraries (OkHttp / Okio optional JVM platform references)
# -----------------------------------------------------------------------------
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement

# Play Services Wearable listeners (if added or resolved dynamically)
-keep class * extends com.google.android.gms.wearable.WearableListenerService { *; }
