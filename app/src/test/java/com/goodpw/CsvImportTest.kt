package com.goodpw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CsvImportTest {
    @Test
    fun parsesReorderedColumnsAndKeepsDuplicateKeywords() {
        val existing = listOf(Credential("Mail", "mail-id", "old", ""))
        val csv = "notes,keyword,id,password\r\n\"개인, 주계정\",Mail,new-id,new\r\n\"두 번째 줄\n메모\",Bank,bank-id,\"p,ass\""

        val result = CsvImport.parse(csv, existing)

        assertEquals(2, result.entries.size)
        assertEquals("Mail", result.entries.first().keyword)
        assertEquals("new-id", result.entries.first().id)
        assertEquals("Bank", result.entries.last().keyword)
        assertEquals("bank-id", result.entries.last().id)
        assertEquals("p,ass", result.entries.last().password)
        assertEquals("두 번째 줄\n메모", result.entries.last().notes)
        assertEquals(2, result.entries.map { it.primaryKey }.toSet().size)
        assertNotEquals(existing.single().primaryKey, result.entries.first().primaryKey)
    }

    @Test
    fun preservesDuplicateSourceIdsAndAssignsUniqueInternalPrimaryKeys() {
        val result = CsvImport.parse(
            "keyword,id,password,notes\nsite,id-1,first,\nSITE,id-2,second,\nsite,id-1,third,\n",
            emptyList()
        )

        assertEquals(3, result.entries.size)
        assertEquals("id-1", result.entries.first().id)
        assertEquals("id-2", result.entries[1].id)
        assertEquals("id-1", result.entries.last().id)
        assertEquals("site", result.entries.last().keyword)
        assertEquals(3, result.entries.map { it.primaryKey }.toSet().size)
    }

    @Test
    fun preservesSourceIdWhenItMatchesAnExistingEntry() {
        val existing = listOf(Credential("old", "same-id", "old-password", ""))

        val result = CsvImport.parse(
            "keyword,id,password,notes\nnew,same-id,new-password,",
            existing
        )

        assertEquals(1, result.entries.size)
        assertEquals("same-id", result.entries.single().id)
        assertNotEquals(existing.single().primaryKey, result.entries.single().primaryKey)
    }

    @Test
    fun preservesOriginalKeywordWhileAssigningAnInternalId() {
        val result = CsvImport.parse(
            "keyword,id,password,notes\n  Original Keyword  ,provided-id,secret,original notes",
            emptyList()
        )

        assertEquals("  Original Keyword  ", result.entries.single().keyword)
        assertEquals("provided-id", result.entries.single().id)
    }

    @Test
    fun acceptsEnglishColumnNames() {
        val result = CsvImport.parse("keyword,id,password,notes\nsite,site-id,secret,personal", emptyList())

        assertEquals("site", result.entries.single().keyword)
        assertEquals("site-id", result.entries.single().id)
        assertEquals("secret", result.entries.single().password)
        assertEquals("personal", result.entries.single().notes)
    }

    @Test
    fun generatesUniqueIdsWhenImportingLegacyThreeColumnCsv() {
        val result = CsvImport.parse("키워드,암호,메모\nsite,secret,personal", emptyList())

        assertEquals("site", result.entries.single().keyword)
        assertEquals("secret", result.entries.single().password)
        assertEquals("personal", result.entries.single().notes)
        assertEquals("", result.entries.single().id)
        assertEquals(36, result.entries.single().primaryKey.length)
    }

    @Test
    fun acceptsTrailingEmptyColumnsInHeaderAndRows() {
        val csv = "keyword,id,password,notes,,\nservice-key,test-id,example-secret,,\n"

        val result = CsvImport.parse(csv, emptyList())

        assertEquals("service-key", result.entries.single().keyword)
        assertEquals("test-id", result.entries.single().id)
        assertEquals("example-secret", result.entries.single().password)
    }

    @Test
    fun acceptsOneTrailingHeaderColumnAndExtraEmptyValueColumn() {
        val csv = "keyword,id,password,notes,\r\nservice-key,test-id,example-secret,,\r\n"

        val result = CsvImport.parse(csv, emptyList())

        assertEquals("service-key", result.entries.single().keyword)
        assertEquals("test-id", result.entries.single().id)
        assertEquals("example-secret", result.entries.single().password)
    }

    @Test
    fun preservesEmptyFieldsAndAssignsUniqueIdsToBlankIds() {
        val csv = "keyword,id,password,notes\nsite,,secret,\n,id-2,,notes\nshort,id-3\n,,,\n"

        val result = CsvImport.parse(csv, emptyList())

        assertEquals(4, result.entries.size)
        assertEquals("site", result.entries[0].keyword)
        assertEquals("secret", result.entries[0].password)
        assertEquals("", result.entries[0].notes)
        assertEquals("", result.entries[0].id)
        assertEquals(36, result.entries[0].primaryKey.length)
        assertEquals("", result.entries[1].keyword)
        assertEquals("id-2", result.entries[1].id)
        assertEquals("", result.entries[1].password)
        assertEquals("notes", result.entries[1].notes)
        assertEquals("short", result.entries[2].keyword)
        assertEquals("id-3", result.entries[2].id)
        assertEquals("", result.entries[2].password)
        assertEquals("", result.entries[2].notes)
        assertEquals("", result.entries[3].keyword)
        assertEquals("", result.entries[3].id)
        assertEquals("", result.entries[3].password)
        assertEquals("", result.entries[3].notes)
        assertEquals(36, result.entries[3].primaryKey.length)
        assertEquals(4, result.entries.map { it.primaryKey }.toSet().size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsRowsWithNonEmptyExtraColumns() {
        CsvImport.parse("keyword,id,password,notes\nsite,site-id,secret,,unexpected", emptyList())
    }
}
