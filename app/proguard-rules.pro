# Keep Kotlinx Serialization generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class app.ammusic.**$$serializer { *; }
-keepclassmembers class app.ammusic.** {
    *** Companion;
}
-keepclasseswithmembers class app.ammusic.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep NewPipe Extractor / Rhino JS engine internals
-dontwarn org.mozilla.**
-dontwarn org.schabi.newpipe.**
-keep class org.schabi.newpipe.** { *; }
-keep class org.mozilla.javascript.** { *; }

# Keep Media3 / OkHttp
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Optional jsoup RE2J regex dependency
-dontwarn com.google.re2j.**
