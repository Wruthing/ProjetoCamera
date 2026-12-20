# Keep kotlinx.serialization metadata for our models (rules for the runtime ship with the library).
-keepattributes *Annotation*, InnerClasses, Signature
-keep,includedescriptorclasses class br.com.projetocamera.**$$serializer { *; }
-keepclassmembers class br.com.projetocamera.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
# presets.json and other resources are read with getResourceAsStream
-keepdirectories presets
