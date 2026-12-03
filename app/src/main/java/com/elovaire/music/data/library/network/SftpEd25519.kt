package elovaire.music.droidbeauty.app.data.library.network

import com.hierynomus.sshj.key.BaseKeyAlgorithm
import com.hierynomus.sshj.key.KeyAlgorithm
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import net.schmizz.sshj.common.Factory
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.common.SSHRuntimeException
import net.schmizz.sshj.signature.AbstractSignature
import org.bouncycastle.jce.provider.BouncyCastleProvider

// Use a private provider instance: older Android versions lack Ed25519, and changing
// the process-wide provider order would affect unrelated cryptographic operations.
internal val sftpEd25519Provider by lazy { BouncyCastleProvider() }

internal class SftpEd25519PublicKey(val delegate: PublicKey) : PublicKey {
    override fun getAlgorithm(): String = "Ed25519"
    override fun getFormat(): String = delegate.format
    override fun getEncoded(): ByteArray = delegate.encoded
}

internal object SftpEd25519Algorithm : Factory.Named<KeyAlgorithm> {
    override fun getName(): String = "ssh-ed25519"

    override fun create(): KeyAlgorithm = BaseKeyAlgorithm("ssh-ed25519", SignatureFactory, KeyType.ED25519)

    private object SignatureFactory : Factory.Named<net.schmizz.sshj.signature.Signature> {
        override fun getName(): String = "ssh-ed25519"
        override fun create(): net.schmizz.sshj.signature.Signature = object :
            AbstractSignature(Signature.getInstance("Ed25519", sftpEd25519Provider), "ssh-ed25519") {
            override fun initVerify(key: PublicKey) {
                val compatible = try {
                    (key as? SftpEd25519PublicKey)?.delegate ?: KeyFactory
                        .getInstance("Ed25519", sftpEd25519Provider).generatePublic(X509EncodedKeySpec(key.encoded))
                } catch (failure: java.security.GeneralSecurityException) {
                    throw SSHRuntimeException(failure)
                }
                super.initVerify(compatible)
            }
            override fun encode(signature: ByteArray): ByteArray = signature
            override fun verify(signature: ByteArray): Boolean = try {
                this.signature.verify(extractSig(signature, "ssh-ed25519"))
            } catch (failure: java.security.SignatureException) {
                throw SSHRuntimeException(failure)
            }
        }
    }
}
