# Vexron R8 / ProGuard Configuration

# Keep WebView @JavascriptInterface bridge methods used by the local chess engine
-keepattributes JavascriptInterface
-keepclassmembers class com.example.engine.WebViewStockfishEngine$StockfishJsBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Preserve Compose & AndroidX runtime components
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

# Strip verbose debug logs in release builds while retaining stack safety
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
