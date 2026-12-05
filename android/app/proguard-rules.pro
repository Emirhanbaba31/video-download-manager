# VDM Mobile R8 / ProGuard rules

# Preserve youtubedl-android reflection, Jackson deserialization, and ZIP unpacking
-keep class com.yausername.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keep class org.apache.commons.compress.archivers.zip.** { *; }
-keep class org.apache.commons.io.** { *; }

-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

-dontwarn com.fasterxml.jackson.**
-dontwarn org.apache.commons.compress.**
-dontwarn org.apache.commons.io.**
-dontwarn javax.xml.**
-dontwarn java.beans.**
-dontwarn java.awt.**
-dontwarn org.w3c.dom.**

# kotlinx.serialization models
-keepattributes RuntimeVisibleAnnotations, AnnotationDefault
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.vdm.mobile.data.**$$serializer { *; }
-keepclassmembers class com.vdm.mobile.data.** {
    *** Companion;
}
-keepclasseswithmembers class com.vdm.mobile.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}
