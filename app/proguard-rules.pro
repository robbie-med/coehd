# kotlinx.serialization: keep generated serializers.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class org.robbiemed.coderecorder.** {
    *** Companion;
}
-keepclasseswithmembers class org.robbiemed.coderecorder.** {
    kotlinx.serialization.KSerializer serializer(...);
}
