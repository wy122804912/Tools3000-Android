# Tools3000-Android ProGuard / R8 rules
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# kotlinx.serialization
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.tools3000.android.**$$serializer { *; }
-keepclassmembers class com.tools3000.android.** {
    *** Companion;
}
-keepclasseswithmembers class com.tools3000.android.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class com.tools3000.android.** { *; }

# Room entities / DAOs / database
-keep class com.tools3000.android.data.db.** { *; }

# Vault serialization models
-keep class com.tools3000.android.feature.vault.VaultBackupEntry { *; }
-keep class com.tools3000.android.feature.vault.VaultBackupPayload { *; }
-keep class com.tools3000.android.feature.vault.PasswordVaultStore$* { *; }

# OkHttp / Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
