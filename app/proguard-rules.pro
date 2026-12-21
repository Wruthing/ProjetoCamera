# R8 full mode (AGP 9 default). No -dontoptimize, no "-keep class **" (P1.1, D22).
# kotlinx.serialization ships its own consumer rules; these only make sure the generated
# serializers of OUR @Serializable models survive (same shape as the library's official rules).
-keepattributes RuntimeVisibleAnnotations, AnnotationDefault, InnerClasses, Signature, EnclosingMethod
-if @kotlinx.serialization.Serializable class br.com.projetocamera.**
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-if @kotlinx.serialization.Serializable class br.com.projetocamera.** {
    static **$* *;
}
-keepclassmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class br.com.projetocamera.**
-keep,includedescriptorclasses class <1>$$serializer { *; }
# presets.json and other resources are read with getResourceAsStream
-keepdirectories presets
