package com.dumbbo.domain.moments

/** A friend: opaque user id, local nickname, 32-byte X25519 public key, and the `close` flag. */
class Friend(val id: String, val nickname: String, val publicKey: ByteArray, val close: Boolean = false) {
    fun copy(nickname: String = this.nickname, close: Boolean = this.close) = Friend(id, nickname, publicKey, close)

    override fun equals(other: Any?): Boolean =
        other is Friend && id == other.id && nickname == other.nickname && close == other.close &&
            publicKey.contentEquals(other.publicKey)

    override fun hashCode(): Int = ((id.hashCode() * 31 + nickname.hashCode()) * 31 + publicKey.contentHashCode()) * 31 + close.hashCode()

    /** Never prints the key. */
    override fun toString(): String = "Friend(id=$id, nickname=$nickname, close=$close)"
}
