# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# ===== ADB Armor Specific Rules =====

# Keep LibSU classes (Root operations)
-keep class com.topjohnwu.superuser.** { *; }
-keepclassmembers class * {
    @com.topjohnwu.superuser.* <methods>;
}

# Keep data classes
-keep class com.adbmore.secure.CommandResult { *; }
-keep class com.adbmore.secure.NetworkInterface { *; }
-keep class com.adbmore.secure.ConnectionLog { *; }

# Keep Kotlin Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# Keep ViewBinding classes
-keep class com.adbmore.secure.databinding.** { *; }

# Keep RecyclerView Adapter
-keep class com.adbmore.secure.IpAddressAdapter { *; }
-keep class com.adbmore.secure.ConnectionLogAdapter { *; }

# AndroidX Security (Encrypted SharedPreferences)
-keep class androidx.security.crypto.** { *; }
-keepclassmembers class androidx.security.crypto.** { *; }

# Keep Gson (if used for JSON)
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.google.gson.** { *; }

# Keep enum classes
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
