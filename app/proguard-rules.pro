# The hidden Telecel page calls back into the app through this JavaScript bridge.
-keepclassmembers class com.mavetech.telecelrelay.Portal$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
