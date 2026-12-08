# Keep kotlinx.serialization generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.exerciseinstructor.data.**$$serializer { *; }
-keepclassmembers class com.exerciseinstructor.data.** {
    *** Companion;
}
-keepclasseswithmembers class com.exerciseinstructor.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}
