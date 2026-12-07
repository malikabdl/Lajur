# Class yang dipanggil dari native (.so vendor) via JNI — nama, field, dan
# method TIDAK boleh di-rename/di-strip, kalau tidak: UnsatisfiedLinkError /
# NoSuchFieldError di JNI_OnLoad.
-keep class com.huiying.cameramjpeg.** { *; }
-keep class com.serenegiant.usb.** { *; }
-keep class com.adasplus.** { *; }
-keepclasseswithmembernames class * { native <methods>; }
