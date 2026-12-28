-keep class com.harrix.gallery.** { *; }
-keep class org.fossify.** { *; }
-dontwarn android.graphics.Canvas
-dontwarn org.fossify.**
-dontwarn org.apache.**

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
# Reprint's legacy Marshmallow module references FingerprintManager, which is no longer
# present in the compile SDK 37 boot classpath. It is only loaded on API 26-27 devices.
-dontwarn android.hardware.fingerprint.**

# AndroidX Test's runner references Trace from the target process classpath.
-keep class androidx.tracing.** { *; }

# HarrixViewPager uses this framework method to finish a pending page settle so the
# next touch can immediately reach the newly selected page.
-keepclassmembers class androidx.viewpager.widget.ViewPager {
    private void scrollToItem(int, boolean, int, boolean);
}
