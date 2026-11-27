# SMBJ uses reflection in a few protocol helpers.
-keep class com.hierynomus.smbj.** { *; }
-dontwarn com.hierynomus.smbj.**
-dontwarn javax.el.**
-dontwarn java.rmi.UnmarshalException

# Media3 extensions are loaded by class name when present.
-keep class androidx.media3.extractor.** { *; }
