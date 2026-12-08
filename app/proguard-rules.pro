# LocalHost flavor reflection entry and Android runtime components
-keep class cn.onepersonlab.opl.link.LocalRuntimeManagerAdapter {
    public <init>(android.content.Context, cn.onepersonlab.opl.link.transport.LinkRepository);
}
-keep class cn.onepersonlab.opl.link.LocalRuntimeForegroundService { *; }
-keep class cn.onepersonlab.opl.link.runtime.WorkspaceActivity { *; }
-keep class cn.onepersonlab.opl.link.runtime.RuntimeImportActivity { *; }
-keep class cn.onepersonlab.opl.link.runtime.WorkspaceDocumentsProvider { *; }

# Keep Android WebView JavaScript/reflection callbacks & OS reflection
-keepclassmembers class cn.onepersonlab.opl.link.runtime.AndroidRuntimeArtifactVerifier { *; }
-keep class android.system.Os { *; }

# Native WebRTC JNI callbacks
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**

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
