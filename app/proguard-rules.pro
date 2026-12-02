# kotlinx.serialization and OkHttp ship their own R8 rules. These keep the app's own
# @Serializable classes and their generated serializers.
-keepclassmembers @kotlinx.serialization.Serializable class io.github.aislopworks.tvremote.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.github.aislopworks.tvremote.**$$serializer { *; }

# OkHttp optional platform integrations that aren't on Android.
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
