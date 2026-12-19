package com.goodpw

import java.util.Locale

internal object CsvImport {
    data class Result(val entries: List<Credential>)

    fun parse(text: String, existing: List<Credential>): Result {
        val rows = parseRows(text.removePrefix("\uFEFF"))
            .filterNot { row -> row.size == 1 && row[0].isBlank() }
        require(rows.isNotEmpty()) { "CSV 파일이 비어 있습니다." }

        val rawHeaders = rows.first().toMutableList()
        while (rawHeaders.lastOrNull()?.isBlank() == true) rawHeaders.removeAt(rawHeaders.lastIndex)
        val headers = rawHeaders.map { header ->
            when (header.trim().lowercase(Locale.ROOT)) {
                "keyword", "키워드" -> "keyword"
                "id", "아이디" -> "id"
                "password", "암호" -> "password"
                "notes", "note", "memo", "메모" -> "notes"
                else -> header.trim().lowercase(Locale.ROOT)
            }
        }
        val hasIdColumn = headers.size == 4 && headers.toSet() == setOf("keyword", "id", "password", "notes")
        val isLegacyFormat = headers.size == 3 && headers.toSet() == setOf("keyword", "password", "notes")
        require(hasIdColumn || isLegacyFormat) {
            "CSV 첫 줄에는 keyword,id,password,notes 열이 있어야 합니다."
        }
        val keywordColumn = headers.indexOf("keyword")
        val idColumn = headers.indexOf("id")
        val passwordColumn = headers.indexOf("password")
        val notesColumn = headers.indexOf("notes")

        val seenPrimaryKeys = existing.mapTo(mutableSetOf()) { it.primaryKey }
        val imported = mutableListOf<Credential>()
        rows.drop(1).forEachIndexed { index, row ->
            val line = index + 2
            val cells = row.toMutableList()
            while (cells.size > headers.size && cells.last().isBlank()) {
                cells.removeAt(cells.lastIndex)
            }
            require(cells.size <= headers.size) { "$line 번째 줄에 비어 있지 않은 추가 열이 있습니다." }
            while (cells.size < headers.size) cells += ""
            val keyword = cells[keywordColumn]
            val id = if (idColumn == -1) "" else cells[idColumn]
            val primaryKey = CredentialIds.assign("", seenPrimaryKeys)
            val password = cells[passwordColumn]
            imported += Credential(keyword, id, password, cells[notesColumn], primaryKey.id)
        }
        return Result(imported)
    }

    private fun parseRows(csv: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var closedQuote = false
        var index = 0

        fun finishField() {
            row += field.toString()
            field.setLength(0)
            closedQuote = false
        }

        fun finishRow() {
            finishField()
            rows += row.toList()
            row.clear()
        }

        while (index < csv.length) {
            val char = csv[index]
            if (inQuotes) {
                when {
                    char == '"' && index + 1 < csv.length && csv[index + 1] == '"' -> {
                        field.append('"')
                        index += 2
                    }
                    char == '"' -> {
                        inQuotes = false
                        closedQuote = true
                        index++
                    }
                    else -> {
                        field.append(char)
                        index++
                    }
                }
                continue
            }

            when {
                closedQuote && char.isWhitespace() && char != '\r' && char != '\n' -> index++
                closedQuote && char != ',' && char != '\r' && char != '\n' ->
                    throw IllegalArgumentException("CSV 따옴표 뒤에 예상하지 못한 문자가 있습니다.")
                char == '"' && field.isEmpty() -> {
                    inQuotes = true
                    index++
                }
                char == '"' -> throw IllegalArgumentException("CSV 따옴표 위치가 올바르지 않습니다.")
                char == ',' -> {
                    finishField()
                    index++
                }
                char == '\r' || char == '\n' -> {
                    finishRow()
                    if (char == '\r' && index + 1 < csv.length && csv[index + 1] == '\n') index++
                    index++
                }
                else -> {
                    field.append(char)
                    index++
                }
            }
        }

        require(!inQuotes) { "CSV 따옴표가 닫히지 않았습니다." }
        if (field.isNotEmpty() || row.isNotEmpty() || closedQuote) finishRow()
        return rows
    }
}
