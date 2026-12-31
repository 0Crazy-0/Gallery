-keep class org.fossify.** { *; }
-dontwarn android.graphics.Canvas
-dontwarn org.fossify.**
-dontwarn org.apache.**

# Tink refers to annotations that only matter at compile time
-dontwarn com.google.errorprone.annotations.**

# Picasso
-dontwarn javax.annotation.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase
-dontwarn org.codehaus.mojo.animal_sniffer.*
-dontwarn okhttp3.internal.platform.ConscryptPlatform

-keepclassmembers class * implements android.os.Parcelable {
    static ** CREATOR;
}

# RenderScript
-keepclasseswithmembernames class * {
native <methods>;
}
-keep class androidx.renderscript.** { *; }

# Reprint
-keep class com.github.ajalt.reprint.module.** { *; }

# FingerprintManager is no longer part of the SDK 37 android.jar
-dontwarn android.hardware.fingerprint.FingerprintManager
-dontwarn android.hardware.fingerprint.FingerprintManager$*

# Keep the fingerprint callbacks used on older Android versions
-keepclassmembers class androidx.biometric.**, androidx.core.hardware.fingerprint.** {
    public void onAuthenticationError(int, java.lang.CharSequence);
    public void onAuthenticationHelp(int, java.lang.CharSequence);
    public void onAuthenticationSucceeded(android.hardware.fingerprint.FingerprintManager$AuthenticationResult);
    public void onAuthenticationFailed();
}
