# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.kts.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Keep kotlinx.serialization generated serializers (reflection is not used,
# but keep the rule for safety when minification is enabled).
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.lewapcloud.client.data.remote.dto.** {
    *** Companion;
}
-keepclasseswithmembers class com.lewapcloud.client.data.remote.dto.** {
    kotlinx.serialization.KSerializer serializer(...);
}