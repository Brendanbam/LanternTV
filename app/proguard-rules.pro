# Manifest-declared entry points & system-instantiated components
-keep class tv.lantern.Main { *; }
-keep class tv.lantern.GuideJob { *; }
-keep class tv.lantern.GameReminderReceiver { *; }
-keep class androidx.core.content.FileProvider { *; }

# Google Cast & MediaRouter
-keep class tv.lantern.CastOptionsProvider { *; }
-keep public class * implements com.google.android.gms.cast.framework.OptionsProvider {
    public <init>();
    public <methods>;
}
-keep class com.google.android.gms.cast.** { *; }
-dontwarn com.google.android.gms.cast.**
-dontwarn com.google.auto.value.**

# Media3 / ExoPlayer & custom playback/stream adapters
-keep class androidx.media3.** { *; }
-keep class tv.lantern.SlowSource { *; }
-keep class tv.lantern.LanternLoadErrorHandlingPolicy { *; }
-dontwarn androidx.media3.decoder.**
-dontwarn androidx.media3.datasource.rtmp.**

# Jetpack Compose runtime & UI reflection targets
-keep,allowshrinking class * extends androidx.compose.ui.node.ModifierNodeElement
-keepclassmembers class androidx.compose.ui.platform.AndroidComposeView {
    android.view.View findViewByAccessibilityIdTraversal(int);
}
-keepclassmembers class androidx.compose.ui.platform.ViewLayerContainer {
    protected void dispatchGetDisplayList();
}
-dontwarn android.view.RenderNode
-dontwarn android.view.DisplayListCanvas
-dontwarn android.view.HardwareCanvas

# OkHttp & Okio
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase
-dontwarn okhttp3.internal.platform.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn javax.annotation.**

# XML (SAX / DOM) & JSON parsing attributes / handlers
-keepattributes AnnotationDefault,
                EnclosingMethod,
                InnerClasses,
                RuntimeVisibleAnnotations,
                RuntimeVisibleParameterAnnotations,
                RuntimeVisibleTypeAnnotations,
                Signature
-keep class * extends org.xml.sax.helpers.DefaultHandler {
    <init>(...);
    void startElement(...);
    void endElement(...);
    void characters(...);
}

# Kotlin Coroutines
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-keepclassmembers class kotlin.coroutines.SafeContinuation {
    volatile <fields>;
}
-keepnames class kotlinx.coroutines.android.AndroidDispatcherFactory
-keepnames class kotlinx.coroutines.android.AndroidExceptionPreHandler
-dontwarn java.lang.instrument.**
-dontwarn sun.misc.Signal*
-dontwarn java.lang.ClassValue
