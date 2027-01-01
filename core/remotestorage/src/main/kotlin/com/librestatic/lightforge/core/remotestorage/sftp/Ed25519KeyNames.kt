package com.librestatic.lightforge.core.remotestorage.sftp

import com.hierynomus.sshj.key.KeyAlgorithm
import net.schmizz.sshj.common.Factory
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.signature.Signature
import net.schmizz.sshj.userauth.keyprovider.KeyProvider
import java.security.Key
import java.security.PrivateKey
import java.security.PublicKey

/**
 * Android 17 names its Ed25519 keys by their object identifier, "1.3.101.112". SSHJ tells key types apart
 * by the algorithm name and only knows "Ed25519" and "EdDSA", so without this it can neither identify a
 * server that offers such a key nor sign in with one.
 */
private const val Ed25519Oid = "1.3.101.112"
private const val Ed25519Name = "Ed25519"

internal class NamedPublicKey(private val key: PublicKey) : PublicKey {
    override fun getAlgorithm() = Ed25519Name
    override fun getFormat(): String? = key.format
    override fun getEncoded(): ByteArray? = key.encoded
}

internal class NamedPrivateKey(val key: PrivateKey) : PrivateKey {
    override fun getAlgorithm() = Ed25519Name
    override fun getFormat(): String? = key.format
    override fun getEncoded(): ByteArray? = key.encoded
}

private fun Key.needsName() = algorithm == Ed25519Oid

internal fun PublicKey.withSshName(): PublicKey = if (needsName()) NamedPublicKey(this) else this

internal fun PrivateKey.withSshName(): PrivateKey = if (needsName()) NamedPrivateKey(this) else this

internal class NamedKeyProvider(private val provider: KeyProvider) : KeyProvider {
    override fun getPublic(): PublicKey = provider.public.withSshName()
    override fun getPrivate(): PrivateKey = provider.private.withSshName()
    override fun getType(): KeyType = KeyType.fromKey(public)
}

/** The platform signs only with its own key objects, so the original one goes back in before signing. */
internal class NamedKeyAlgorithmFactory(
    private val factory: Factory.Named<KeyAlgorithm>,
) : Factory.Named<KeyAlgorithm> {
    override fun getName(): String = factory.name
    override fun create(): KeyAlgorithm {
        val algorithm = factory.create()
        return object : KeyAlgorithm by algorithm {
            override fun newSignature(): Signature {
                val signature = algorithm.newSignature()
                return object : Signature by signature {
                    override fun initSign(key: PrivateKey) =
                        signature.initSign((key as? NamedPrivateKey)?.key ?: key)
                }
            }
        }
    }
}
