package com.itsl3.mobile.core.account

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

enum class AccountType { OFFLINE, MICROSOFT }

@Serializable
data class Account(
    val id: String,
    val username: String,
    val uuid: String,
    val type: AccountType,
    val accessToken: String = "",
    val refreshToken: String = "",
    val lastLoginAt: Long = System.currentTimeMillis(),
)

class AccountRepository(private val storeFile: File) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    @Synchronized
    fun list(): List<Account> {
        if (!storeFile.isFile) return emptyList()
        return runCatching {
            json.decodeFromString(AccountListHolder.serializer(), storeFile.readText()).accounts
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun currentId(): String? {
        if (!storeFile.isFile) return null
        return runCatching {
            json.decodeFromString(AccountListHolder.serializer(), storeFile.readText()).currentId
        }.getOrNull()
    }

    @Synchronized
    fun current(): Account? {
        val all = list()
        val cid = currentId()
        return all.firstOrNull { it.id == cid } ?: all.firstOrNull()
    }

    @Synchronized
    fun save(account: Account, select: Boolean = true) {
        val all = list().filterNot { it.id == account.id } + account
        writeAll(all, if (select) account.id else currentId() ?: all.firstOrNull()?.id)
    }

    @Synchronized
    fun select(id: String) {
        val all = list()
        if (all.none { it.id == id }) return
        writeAll(all, id)
    }

    @Synchronized
    fun remove(id: String) {
        val all = list().filterNot { it.id == id }
        val cid = currentId()?.takeIf { c -> all.any { it.id == c } } ?: all.firstOrNull()?.id
        writeAll(all, cid)
    }

    private fun writeAll(accounts: List<Account>, currentId: String?) {
        storeFile.parentFile?.mkdirs()
        storeFile.writeText(json.encodeToString(AccountListHolder.serializer(), AccountListHolder(currentId, accounts)))
    }

    @Serializable
    private data class AccountListHolder(val currentId: String? = null, val accounts: List<Account> = emptyList())

    companion object {
        fun offlineUuid(username: String): String =
            UUID.nameUUIDFromBytes("OfflinePlayer:$username".toByteArray(Charsets.UTF_8)).toString()

        fun createOffline(username: String): Account {
            val clean = username.trim()
            require(clean.matches(Regex("[A-Za-z0-9_]{3,16}"))) { "离线昵称需为 3~16 位字母、数字或下划线" }
            return Account(
                id = "offline:$clean",
                username = clean,
                uuid = offlineUuid(clean),
                type = AccountType.OFFLINE,
            )
        }
    }
}
