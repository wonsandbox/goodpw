package com.goodpw

import java.util.UUID

internal object CredentialIds {
    data class Assignment(val id: String, val generated: Boolean)

    fun assign(candidate: String, usedIds: MutableSet<String>): Assignment {
        if (candidate.isNotBlank() && usedIds.add(candidate)) {
            return Assignment(candidate, generated = false)
        }
        var id: String
        do {
            id = UUID.randomUUID().toString()
        } while (!usedIds.add(id))
        return Assignment(id, generated = true)
    }
}
