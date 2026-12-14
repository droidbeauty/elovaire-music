# Project-specific ProGuard rules.

-dontwarn java.awt.image.BufferedImage
-dontwarn javax.imageio.ImageIO
-dontwarn javax.imageio.stream.ImageInputStream

# SMBJ keeps optional desktop expression-language and GSS authentication paths
# in the same artifact. Elovaire uses its SMB2/3 NTLM path on Android.
-dontwarn javax.el.**
-dontwarn org.ietf.jgss.**

# The private SFTP Bouncy Castle provider loads algorithm mappings and JCA service
# implementations by name. Preserve the algorithms used for encrypted PKCS#8 and Ed25519.
-keep,allowoptimization class org.bouncycastle.jcajce.provider.digest.SHA1
-keep,allowoptimization class org.bouncycastle.jcajce.provider.digest.SHA1$* { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.AES
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.AES$Mappings { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.AES$ECB { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.AES$CBC* { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.AES$AlgParams { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.AES$AlgParamGen { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.PBEPBKDF2
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.PBEPBKDF2$* { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.PBEPBKDF1
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.PBEPBKDF1$* { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.PBEPKCS12
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.PBEPKCS12$* { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.SCRYPT
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.SCRYPT$* { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.DES
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.DES$* { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.DESede
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.DESede$* { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.RC2
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.RC2$* { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.ARC4
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.ARC4$* { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.SM4
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.SM4$* { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.symmetric.util.IvAlgorithmParameters { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.asymmetric.RSA$Mappings { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.asymmetric.rsa.KeyFactorySpi { public <init>(); }
-keepnames class net.schmizz.sshj.SSHClient
-keep,allowoptimization class org.bouncycastle.jcajce.provider.asymmetric.EdEC$Mappings { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.asymmetric.edec.KeyFactorySpi$* { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.asymmetric.edec.SignatureSpi$* { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.asymmetric.edec.KeyPairGeneratorSpi$Ed25519 { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.asymmetric.edec.KeyPairGeneratorSpi$X25519 { public <init>(); }
-keep,allowoptimization class org.bouncycastle.jcajce.provider.asymmetric.edec.KeyAgreementSpi$X25519 { public <init>(); }

# jaudiotagger clones tag frame/data objects through public copy constructors.
# R8 cannot see those reflective calls, so keep constructors while allowing normal obfuscation.
-keepclassmembers,allowobfuscation class org.jaudiotagger.** {
    public <init>(...);
}

# WavTag initializes its logger from WavTag.class.getPackage().getName().
-keepnames class org.jaudiotagger.tag.wav.WavTag

# Frame creation builds these class names from ID3 frame IDs at runtime.
-keep,allowoptimization class org.jaudiotagger.tag.id3.framebody.FrameBody* {
    public <init>(...);
}
