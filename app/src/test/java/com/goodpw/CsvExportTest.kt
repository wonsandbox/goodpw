package com.goodpw

import org.junit.Assert.assertEquals
import org.junit.Test

class CsvExportTest {
    @Test
    fun escapesSpecialCharactersAndRoundTripsThroughImporter() {
        val entries = listOf(
            Credential("site, personal", "site-id", "p\"ass", "line one\nline two"),
            Credential("other", "other-id", " secret ", "")
        )

        val csv = CsvExport.encode(entries)
        val imported = CsvImport.parse(csv, emptyList())

        assertEquals(
            entries.map { listOf(it.keyword, it.id, it.password, it.notes) },
            imported.entries.map { listOf(it.keyword, it.id, it.password, it.notes) }
        )
        assertEquals(2, imported.entries.map { it.primaryKey }.toSet().size)
    }

    @Test
    fun exportsHeaderWhenVaultIsEmpty() {
        assertEquals("\uFEFFkeyword,id,password,notes\r\n", CsvExport.encode(emptyList()))
    }
}
