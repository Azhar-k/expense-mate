# Keep rules for the release build, which R8 shrinks and obfuscates.
# Room, WorkManager, AppCompat and Material ship their own rules inside their AARs.

# Readable stack traces in crash reports: keep line numbers, hide the source file names
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# The Google API client fills model classes by reflection over fields marked @Key,
# and reads generic types from signatures
-keepattributes Signature,*Annotation*,EnclosingMethod,InnerClasses
-keepclassmembers class * {
    @com.google.api.client.util.Key <fields>;
}
-keep class com.google.api.services.drive.** { *; }
-keep class com.google.api.client.googleapis.json.GoogleJsonError { *; }
-keep class com.google.api.client.googleapis.json.GoogleJsonError$ErrorInfo { *; }
-keep class com.google.api.client.googleapis.json.GoogleJsonErrorContainer { *; }
-keep class com.google.api.client.json.GenericJson { *; }
-keep class com.google.api.client.util.GenericData { *; }

# Optional dependencies of the Google API client that are not on Android
-dontwarn com.google.api.client.extensions.android.**
-dontwarn com.google.api.client.googleapis.extensions.android.**
-dontwarn com.google.android.gms.**
-dontwarn javax.annotation.**
-dontwarn javax.naming.**
-dontwarn org.ietf.jgss.**
-dontwarn org.apache.http.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn org.checkerframework.**
-dontwarn sun.misc.Unsafe

