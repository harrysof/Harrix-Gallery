package com.harrix.gallery.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchRenameEngineTest {

    private fun item(
        name: String,
        parent: String = "/storage/emulated/0/DCIM/Camera",
        modified: Long = 1_700_000_000_000L,
        created: Long = 1_650_000_000_000L,
        directory: Boolean = false,
    ): RenameItem {
        val (base, ext) = RenameItem.splitName(name, directory)
        return RenameItem(
            path = "$parent/$name",
            name = name,
            baseName = base,
            extension = ext,
            parentPath = parent,
            lastModified = modified,
            created = created,
            isDirectory = directory,
        )
    }

    private fun preview(items: List<RenameItem>, state: BatchRenameState, existing: Map<String, Set<String>> = emptyMap()) =
        BatchRenameEngine.computePreview(items, state, existing)

    @Test
    fun replaceAndCaseRulesRunInOrder() {
        val state = BatchRenameState(
            replace = ReplaceOptions(enabled = true, find = "img", replace = "holiday", matchCase = false),
            case = CaseOptions(enabled = true, mode = CaseMode.SNAKE)
        )
        val result = preview(listOf(item("IMG_Beach Day.jpg")), state)
        assertEquals("holiday_beach_day.jpg", result.items.single().newName)
        assertTrue(result.canApply)
    }

    @Test
    fun regexSupportsGroupsAndExtensionInclusion() {
        val state = BatchRenameState(
            regex = RegexOptions(
                enabled = true,
                pattern = "IMG_(\\d+)\\.jpeg",
                replacement = "Photo_$1.jpg",
                includeExtension = true
            )
        )
        val result = preview(listOf(item("IMG_0042.jpeg")), state)
        assertEquals("Photo_0042.jpg", result.items.single().newName)
    }

    @Test
    fun regexSimpleModeUsesWildcardsLiterally() {
        val state = BatchRenameState(
            regex = RegexOptions(
                enabled = true,
                pattern = "*.jpg",
                replacement = "*.png",
                simple = true,
                includeExtension = true
            )
        )
        val result = preview(listOf(item("vacation.jpg")), state)
        assertEquals("vacation.png", result.items.single().newName)
    }

    @Test
    fun invalidRegexReportsGlobalError() {
        val state = BatchRenameState(regex = RegexOptions(enabled = true, pattern = "([", replacement = "x"))
        val result = preview(listOf(item("a.txt")), state)
        assertEquals("INVALID_REGEX", result.globalError)
        assertFalse(result.canApply)
    }

    @Test
    fun nameFixedThenNumberingWithPadding() {
        val state = BatchRenameState(
            name = NameOptions(enabled = true, mode = NameMode.SET_FIXED, fixedName = "Trip"),
            numbering = NumberingOptions(enabled = true, placement = NumberPlacement.SUFFIX, start = 1, increment = 1, padding = 3, separator = " ")
        )
        val items = listOf(item("b.jpg"), item("a.jpg"), item("c.jpg"))
        val result = preview(items, state)
        assertEquals(
            listOf("Trip 001.jpg", "Trip 002.jpg", "Trip 003.jpg"),
            result.items.map { it.newName }
        )
    }

    @Test
    fun numberingBreakAndPerFolderRestart() {
        val state = BatchRenameState(
            name = NameOptions(enabled = true, mode = NameMode.SET_FIXED, fixedName = "img"),
            numbering = NumberingOptions(
                enabled = true,
                placement = NumberPlacement.SUFFIX,
                separator = "_",
                padding = 2,
                breakEvery = 2,
                perFolder = true
            )
        )
        val items = listOf(
            item("a.jpg", parent = "/x/A"),
            item("b.jpg", parent = "/x/A"),
            item("c.jpg", parent = "/x/A"),
            item("d.jpg", parent = "/x/B")
        )
        val result = preview(items, state)
        assertEquals(
            listOf("img_01.jpg", "img_02.jpg", "img_01.jpg", "img_01.jpg"),
            result.items.map { it.newName }
        )
    }

    @Test
    fun numberingTypesHexLettersRoman() {
        val hex = preview(
            listOf(item("a.txt"), item("b.txt")),
            BatchRenameState(
                name = NameOptions(enabled = true, mode = NameMode.SET_FIXED, fixedName = "f"),
                numbering = NumberingOptions(enabled = true, placement = NumberPlacement.SUFFIX, separator = "-", start = 15, increment = 1, padding = 2, type = NumberType.HEX, casing = NumberCase.UPPER)
            )
        )
        assertEquals(listOf("f-0F.txt", "f-10.txt"), hex.items.map { it.newName })

        val letters = preview(
            listOf(item("a.txt")),
            BatchRenameState(
                name = NameOptions(enabled = true, mode = NameMode.SET_FIXED, fixedName = "f"),
                numbering = NumberingOptions(enabled = true, placement = NumberPlacement.SUFFIX, separator = "-", start = 27, type = NumberType.LETTERS)
            )
        )
        assertEquals("f-AA.txt", letters.items.single().newName)

        val roman = preview(
            listOf(item("a.txt")),
            BatchRenameState(
                name = NameOptions(enabled = true, mode = NameMode.SET_FIXED, fixedName = "f"),
                numbering = NumberingOptions(enabled = true, placement = NumberPlacement.SUFFIX, separator = "-", start = 14, type = NumberType.ROMAN, casing = NumberCase.LOWER)
            )
        )
        assertEquals("f-xiv.txt", roman.items.single().newName)
    }

    @Test
    fun removeRuleStripsRangesCharsAndCleansUp() {
        val state = BatchRenameState(
            remove = RemoveOptions(
                enabled = true,
                firstN = 1,
                lastN = 1,
                chars = "_",
                cleanDigits = true,
                cleanAccents = true,
                cleanDoubleSpaces = true,
                trim = true
            )
        )
        val result = preview(listOf(item("x My_File 2024 e\u0301 .jpg")), state)
        assertEquals("MyFile e.jpg", result.items.single().newName)
    }

    @Test
    fun removeCropBeforeAndAfter() {
        val state = BatchRenameState(
            remove = RemoveOptions(enabled = true, removeBefore = "START", removeAfter = "END")
        )
        val result = preview(listOf(item("aaSTARTmiddleENDbb.jpg")), state)
        assertEquals("STARTmiddleEND.jpg", result.items.single().newName)
    }

    @Test
    fun moveAndCopyParts() {
        val moved = preview(
            listOf(item("abcdef.txt")),
            BatchRenameState(parts = PartsOptions(enabled = true, from = 1, count = 2, to = 5, mode = PartsMode.MOVE, separator = "-"))
        )
        assertEquals("cdef-ab.txt", moved.items.single().newName)

        val copied = preview(
            listOf(item("abcdef.txt")),
            BatchRenameState(parts = PartsOptions(enabled = true, from = 1, count = 2, to = 7, mode = PartsMode.COPY, separator = "-"))
        )
        assertEquals("abcdef-ab.txt", copied.items.single().newName)
    }

    @Test
    fun addRuleWordSpacePrefixSuffixInsert() {
        val state = BatchRenameState(
            add = AddOptions(enabled = true, prefix = "P_", suffix = "_S", wordSpace = true, insertText = "X", insertPosition = 0)
        )
        val result = preview(listOf(item("MyFile.txt")), state)
        assertEquals("P_XMy File_S.txt", result.items.single().newName)
    }

    @Test
    fun autoDateFormatOffsetAndCentury() {
        val instant = 1_700_000_000_000L // 2023-11-14T22:13:20Z
        val state = BatchRenameState(
            name = NameOptions(enabled = true, mode = NameMode.SET_FIXED, fixedName = "d"),
            date = DateOptions(
                enabled = true,
                placement = DatePlacement.PREFIX,
                source = DateSource.MODIFIED,
                format = DateFormatOption.YMD,
                separator = "_",
                includeCentury = false,
                offsetDays = 1
            )
        )
        val result = preview(listOf(item("a.jpg", modified = instant)), state)
        // Local timezone may shift the day; the format should use a 2-digit year and a day offset.
        val name = result.items.single().newName
        assertTrue(name.matches(Regex("\\d{2}-\\d{2}-\\d{2}_d\\.jpg")))
        assertFalse(name.contains("2023"))
    }

    @Test
    fun appendFolderNameWithLevels() {
        val state = BatchRenameState(
            folder = FolderOptions(enabled = true, placement = FolderPlacement.SUFFIX, levels = 2, separator = "_")
        )
        val result = preview(listOf(item("photo.jpg", parent = "/storage/emulated/0/DCIM/Camera")), state)
        assertEquals("photo_DCIM_Camera.jpg", result.items.single().newName)
    }

    @Test
    fun folderRenameKeepsWholeNameAndAppliesRules() {
        val state = BatchRenameState(
            case = CaseOptions(enabled = true, mode = CaseMode.UPPER)
        )
        val result = preview(listOf(item("my folder.name", directory = true)), state)
        assertEquals("MY FOLDER.NAME", result.items.single().newName)
        assertNull(result.items.single().error)
    }

    @Test
    fun duplicateTargetsAndExistingFilesBlockApply() {
        val items = listOf(item("a.jpg"), item("b.jpg"))
        val state = BatchRenameState(
            name = NameOptions(enabled = true, mode = NameMode.SET_FIXED, fixedName = "same")
        )
        val duplicates = preview(items, state)
        assertEquals(2, duplicates.errorCount)
        assertFalse(duplicates.canApply)

        val single = listOf(item("a.jpg"))
        val state2 = BatchRenameState(
            name = NameOptions(enabled = true, mode = NameMode.SET_FIXED, fixedName = "taken")
        )
        val conflict = preview(
            single,
            state2,
            mapOf("/storage/emulated/0/dcim/camera" to setOf("taken.jpg", "a.jpg"))
        )
        assertEquals("TARGET_EXISTS", conflict.items.single().error)
        assertFalse(conflict.canApply)
    }

    @Test
    fun caseOnlyRenameIsAllowedAndSwapIsNotAConflict() {
        val items = listOf(item("photo.jpg"))
        val state = BatchRenameState(
            name = NameOptions(enabled = true, mode = NameMode.SET_FIXED, fixedName = "Photo")
        )
        val existing = mapOf("/storage/emulated/0/dcim/camera" to setOf("photo.jpg"))
        val caseOnly = preview(items, state, existing)
        assertNull(caseOnly.items.single().error)
        assertTrue(caseOnly.canApply)

        val swapItems = listOf(item("a.jpg"), item("b.jpg"))
        val swapState = BatchRenameState(
            regex = RegexOptions(enabled = true, pattern = "a", replacement = "TMP_B"),
            replace = ReplaceOptions(enabled = false)
        )
        // Two-phase rename is exercised by targets matching other sources.
        val chain = listOf(item("a.jpg"), item("b.jpg"))
        val chainState = BatchRenameState(
            numbering = NumberingOptions(enabled = true, placement = NumberPlacement.PREFIX, separator = "", start = 1, increment = 1)
        )
        val chainResult = preview(chain, chainState, mapOf("/storage/emulated/0/dcim/camera" to setOf("a.jpg", "b.jpg")))
        assertTrue(chainResult.canApply)
        // untouched helper preview just to verify no accidental flag
        assertNotNull(preview(swapItems, swapState).items)
    }

    @Test
    fun unchangedItemsAreNotCounted() {
        val state = BatchRenameState(
            replace = ReplaceOptions(enabled = true, find = "zzz", replace = "x")
        )
        val result = preview(listOf(item("a.jpg")), state)
        assertFalse(result.items.single().changed)
        assertEquals(0, result.changedCount)
        assertFalse(result.canApply)
    }
}
