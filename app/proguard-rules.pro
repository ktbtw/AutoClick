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
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# Keep application class and entry points
-keep class com.xy.autoclick.MainActivity { *; }
-keep class com.xy.autoclick.SettingsActivity { *; }
-keep class com.xy.autoclick.service.OverlayService { *; }
-keep class com.xy.autoclick.service.AutoClickService { *; }

# Keep model classes and parcelables if any
-keepclassmembers class com.xy.autoclick.model.** { *; }
-keep class com.xy.autoclick.model.** { *; }

# Keep classes with native methods
-keepclasseswithmembernames class * { native <methods>; }

# Keep annotations and runtime-retained attributes often used by libraries
-keepattributes *Annotation*

# Material Components and support libraries (usually safe but explicit keep)
-dontwarn com.google.android.material.**
-dontwarn androidx.**

# RecyclerView ViewHolder pattern (keep inner classes)
-keepclassmembers class * extends androidx.recyclerview.widget.RecyclerView$ViewHolder { *; }