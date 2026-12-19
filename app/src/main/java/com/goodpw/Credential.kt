package com.goodpw

data class Credential(
    val keyword: String,
    val id: String,
    val password: String,
    val notes: String,
    val primaryKey: String = java.util.UUID.randomUUID().toString()
) {
    fun matches(query: String): Boolean =
        keyword.contains(query, ignoreCase = true) || notes.contains(query, ignoreCase = true)
}
