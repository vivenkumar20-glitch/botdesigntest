# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.vaultguard.applocker.**$$serializer { *; }
-keepclassmembers class com.vaultguard.applocker.** {
    *** Companion;
}
-keepclasseswithmembers class com.vaultguard.applocker.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room entities and database
-keep class com.vaultguard.applocker.data.local.db.** { *; }

# Keep AndroidX Biometric callbacks
-keepclassmembers class * extends androidx.biometric.BiometricPrompt$AuthenticationCallback { *; }

# Prevent R8 from stripping CameraX service/config classes
-keep class androidx.camera.camera2.Camera2Config$DefaultProvider { *; }
