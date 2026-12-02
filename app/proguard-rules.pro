# Keep WebKit JS interfaces / reflection safe
-keepattributes *Annotation*
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-dontwarn org.chromium.**
-dontwarn com.google.errorprone.annotations.**
