package com.goodpw

internal object CsvExport {
    fun encode(entries: List<Credential>): String = buildString {
        append('\uFEFF')
        append("keyword,id,password,notes\r\n")
        entries.forEach { entry ->
            append(
                listOf(entry.keyword, entry.id, entry.password, entry.notes)
                    .joinToString(",") { it.escape() }
            )
            append("\r\n")
        }
    }

    private fun String.escape(): String {
        if (none { it == ',' || it == '"' || it == '\r' || it == '\n' }) return this
        return "\"${replace("\"", "\"\"")}\""
    }
}
