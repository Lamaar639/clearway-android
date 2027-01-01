# Keep MapLibre native callbacks and models
-keep class org.maplibre.android.** { *; }
-dontwarn org.maplibre.android.**

# Keep Kotlinx Serialization generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.clearway.nav.**$$serializer { *; }
-keepclassmembers class com.clearway.nav.** {
    *** Companion;
}
-keepclasseswithmembers class com.clearway.nav.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Android Auto Car App Library and Clearway auto package
-keep class com.clearway.nav.auto.** { *; }
-keep class androidx.car.app.** { *; }
-dontwarn androidx.car.app.**
