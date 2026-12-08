# Native WebRTC + jni_zero JNI callbacks (webrtc-sdk 150 AAR ships no consumer rules)
-keep class org.webrtc.** { *; }
-keep class org.jni_zero.** { *; }
-keepclasseswithmembers class * {
    @org.jni_zero.CalledByNative <methods>;
}
-dontwarn org.webrtc.**
-dontwarn org.jni_zero.**

# BouncyCastle Ed25519 / X25519 / ChaCha20Poly1305
-keep class org.bouncycastle.crypto.** { *; }
-keep class org.bouncycastle.jcajce.** { *; }
-dontwarn org.bouncycastle.**

# OkHttp optional TLS/platform backends
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.jsse.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
