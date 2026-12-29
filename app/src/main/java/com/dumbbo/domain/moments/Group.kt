package com.dumbbo.domain.moments

class GroupMember(val id: String, val username: String, val name: String, val publicKey: ByteArray)

class Group(val id: String, val name: String, val adminId: String, val members: List<GroupMember>) {
    fun isAdmin(userId: String) = userId == adminId

    companion object {
        const val MAX_MEMBERS = 25
        private const val MAX_NAME = 30

        fun sanitizeName(raw: String): String = raw.trim().replace(Regex("\\s+"), " ").take(MAX_NAME).trim()
    }
}
