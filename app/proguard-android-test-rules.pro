-dontwarn com.google.errorprone.annotations.CanIgnoreReturnValue
-dontwarn com.google.errorprone.annotations.MustBeClosed
# Error Prone's CLASS-retained annotation references this JDK compiler-only type.
-dontwarn javax.lang.model.element.Modifier
# SSHJ exposes an optional desktop GSSAPI method in its public API. The tested
# Android paths authenticate with passwords or public keys, not desktop JAAS.
-dontwarn javax.security.auth.login.LoginContext
-dontwarn org.ietf.jgss.Oid
