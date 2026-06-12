# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Preserve line number info for debugging crash stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ---- Firebase Auth ----
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.google.firebase.** { *; }
-keep class com.google.android.gms.** { *; }

# ---- Firebase Realtime Database ----
# Keep all model classes used for deserialization so R8 doesn't strip their fields
-keep class com.example.application.** { *; }
-keepclassmembers class com.example.application.** {
    public <init>();
    public <fields>;
}

# ---- MPAndroidChart ----
-keep class com.github.mikephil.charting.** { *; }

# ---- WorkManager ----
-keep class androidx.work.** { *; }
-keep class * extends androidx.work.Worker { *; }
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}