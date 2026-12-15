# APK engine libraries use reflection / service lookups internally; keep them whole.
-keep class com.reandroid.** { *; }
-keep class com.android.apksig.** { *; }
-keep class org.bouncycastle.** { *; }
-dontwarn com.reandroid.**
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**

# Shizuku user service is instantiated by class name in another process.
-keep class dev.alge.mikage.install.ShellService { *; }
-keep class dev.alge.mikage.install.IShellService** { *; }
-keep class rikka.shizuku.** { *; }

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-keepclassmembers @kotlinx.serialization.Serializable class dev.alge.mikage.** {
    *** Companion;
    *** serializer(...);
    <fields>;
}
-keep,includedescriptorclasses class dev.alge.mikage.**$$serializer { *; }

# Launcher aliases reference MainActivity by name.
-keep class dev.alge.mikage.MainActivity
