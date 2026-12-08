-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keep class com.openhear.sync.** { *; }
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
