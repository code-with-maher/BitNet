# Keep BitNet native JNI methods and streaming callback contract
-keep class com.bitnet.mobile.data.BitNetEngine {
    native <methods>;
}

-keep interface com.bitnet.mobile.data.BitNetEngine$TokenCallback {
    public void onToken(byte[]);
}

-keepclassmembers class * implements com.bitnet.mobile.data.BitNetEngine$TokenCallback {
    public void onToken(byte[]);
}

# Preserve line numbers and file names for readable crash stack traces with R8 mapping
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Remove verbose debug logs in R8-optimized builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
