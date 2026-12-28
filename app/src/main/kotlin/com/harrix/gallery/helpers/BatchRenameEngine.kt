package com.harrix.gallery.helpers

import com.harrix.gallery.R
import java.io.File
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------------------------------------
// Rule option models
// ---------------------------------------------------------------------------------------------

data class RegexOptions(
    val enabled: Boolean = false,
    val pattern: String = "",
    val replacement: String = "",
    val includeExtension: Boolean = false,
    val simple: Boolean = false,
    val useV2: Boolean = false,
)

enum class NameMode { KEEP, REMOVE, SET_FIXED }

data class NameOptions(
    val enabled: Boolean = false,
    val mode: NameMode = NameMode.KEEP,
    val fixedName: String = "",
)

data class ReplaceOptions(
    val enabled: Boolean = false,
    val find: String = "",
    val replace: String = "",
    val matchCase: Boolean = true,
    val firstOnly: Boolean = false,
)

enum class CaseMode(val labelRes: Int) {
    SAME(R.string.case_same),
    LOWER(R.string.case_lower),
    UPPER(R.string.case_upper),
    TITLE(R.string.case_title),
    SENTENCE(R.string.case_sentence),
    CAMEL(R.string.case_camel),
    SNAKE(R.string.case_snake),
    KEBAB(R.string.case_kebab),
}

data class CaseOptions(
    val enabled: Boolean = false,
    val mode: CaseMode = CaseMode.LOWER,
    val exceptions: String = "",
)

data class RemoveOptions(
    val enabled: Boolean = false,
    val firstN: Int = 0,
    val lastN: Int = 0,
    val fromPosition: Int = 0,
    val toPosition: Int = 0,
    val chars: String = "",
    val words: String = "",
    val removeBefore: String = "",
    val removeAfter: String = "",
    val cleanDigits: Boolean = false,
    val cleanHighChars: Boolean = false,
    val cleanDoubleSpaces: Boolean = false,
    val cleanAccents: Boolean = false,
    val cleanSymbols: Boolean = false,
    val cleanLetters: Boolean = false,
    val trim: Boolean = false,
    val leadDots: Boolean = false,
)

enum class PartsMode { COPY, MOVE }

data class PartsOptions(
    val enabled: Boolean = false,
    val from: Int = 1,
    val count: Int = 1,
    val to: Int = 1,
    val mode: PartsMode = PartsMode.MOVE,
    val separator: String = "",
)

data class AddOptions(
    val enabled: Boolean = false,
    val prefix: String = "",
    val suffix: String = "",
    val insertText: String = "",
    val insertPosition: Int = 0,
    val wordSpace: Boolean = false,
)

enum class DateSource { CREATED, MODIFIED, CURRENT }

enum class DateFormatOption(val labelRes: Int, val pattern: String?) {
    YMD(R.string.date_format_ymd, "yyyy-MM-dd"),
    DMY(R.string.date_format_dmy, "dd-MM-yyyy"),
    MDY(R.string.date_format_mdy, "MM-dd-yyyy"),
    COMPACT(R.string.date_format_compact, "yyyyMMdd"),
    DMY_DOT(R.string.date_format_dmy_dot, "dd.MM.yyyy"),
    CUSTOM(R.string.date_format_custom, null),
}

enum class DatePlacement { PREFIX, SUFFIX }

data class DateOptions(
    val enabled: Boolean = false,
    val placement: DatePlacement = DatePlacement.PREFIX,
    val source: DateSource = DateSource.MODIFIED,
    val format: DateFormatOption = DateFormatOption.YMD,
    val customFormat: String = "yyyy-MM-dd",
    val separator: String = "_",
    val includeCentury: Boolean = true,
    val offsetDays: Int = 0,
)

enum class FolderPlacement { PREFIX, SUFFIX }

data class FolderOptions(
    val enabled: Boolean = false,
    val placement: FolderPlacement = FolderPlacement.PREFIX,
    val levels: Int = 1,
    val separator: String = "_",
)

enum class NumberPlacement { PREFIX, SUFFIX, INSERT }

enum class NumberType { DECIMAL, HEX, LETTERS, ROMAN }

enum class NumberCase { UPPER, LOWER }

data class NumberingOptions(
    val enabled: Boolean = false,
    val placement: NumberPlacement = NumberPlacement.SUFFIX,
    val start: Int = 1,
    val increment: Int = 1,
    val padding: Int = 0,
    val breakEvery: Int = 0,
    val perFolder: Boolean = false,
    val type: NumberType = NumberType.DECIMAL,
    val casing: NumberCase = NumberCase.UPPER,
    val separator: String = " ",
    val insertPosition: Int = 0,
)

data class BatchRenameState(
    val regex: RegexOptions = RegexOptions(),
    val name: NameOptions = NameOptions(),
    val replace: ReplaceOptions = ReplaceOptions(),
    val case: CaseOptions = CaseOptions(),
    val remove: RemoveOptions = RemoveOptions(),
    val parts: PartsOptions = PartsOptions(),
    val add: AddOptions = AddOptions(),
    val date: DateOptions = DateOptions(),
    val folder: FolderOptions = FolderOptions(),
    val numbering: NumberingOptions = NumberingOptions(),
) {
    val hasAnyRule: Boolean
        get() = regex.enabled || name.enabled || replace.enabled || case.enabled ||
            remove.enabled || parts.enabled || add.enabled || date.enabled ||
            folder.enabled || numbering.enabled
}

// ---------------------------------------------------------------------------------------------
// Items and results
// ---------------------------------------------------------------------------------------------

data class RenameItem(
    val path: String,
    val name: String,
    val baseName: String,
    val extension: String,
    val parentPath: String,
    val lastModified: Long,
    val created: Long,
    val isDirectory: Boolean,
) {
    companion object {
        fun fromPath(path: String): RenameItem {
            val file = File(path)
            val name = file.name
            val isDir = file.isDirectory
            val (base, ext) = splitName(name, isDir)
            val modified = runCatching { file.lastModified() }.getOrDefault(0L)
            val created = runCatching {
                val attributes = java.nio.file.Files.readAttributes(
                    file.toPath(),
                    java.nio.file.attribute.BasicFileAttributes::class.java
                )
                attributes.creationTime().toMillis()
            }.getOrDefault(modified)
            return RenameItem(
                path = path,
                name = name,
                baseName = base,
                extension = ext,
                parentPath = file.parent ?: "",
                lastModified = modified,
                created = if (created > 0L) created else modified,
                isDirectory = isDir,
            )
        }

        fun splitName(name: String, isDirectory: Boolean): Pair<String, String> {
            if (isDirectory) return name to ""
            val dot = name.lastIndexOf('.')
            return if (dot > 0 && dot < name.length - 1) {
                name.substring(0, dot) to name.substring(dot)
            } else {
                name to ""
            }
        }
    }
}

data class RenamePreviewItem(
    val item: RenameItem,
    val newName: String,
    val changed: Boolean,
    val error: String?,
) {
    val newPath: String
        get() = if (item.parentPath.isEmpty()) newName else "${item.parentPath}/$newName"
}

data class RenamePreview(
    val items: List<RenamePreviewItem>,
    val globalError: String? = null,
) {
    val changedCount: Int
        get() = items.count { it.changed }
    val errorCount: Int
        get() = items.count { it.error != null }
    val canApply: Boolean
        get() = globalError == null && changedCount > 0 && errorCount == 0
}

/**
 * Pure filename transformation pipeline implementing the 10 batch rename rule groups:
 * Regex, Name, Replace, Case, Remove, Move/Copy parts, Add, Auto Date, Append folder name
 * and numbering. Rules run in that fixed order; the extension is preserved unless the regex
 * rule explicitly includes it.
 */
object BatchRenameEngine {

    fun sortItems(items: List<RenameItem>): List<RenameItem> {
        return items.sortedWith(
            compareBy<RenameItem> { it.parentPath.lowercase(Locale.ROOT) }
                .thenBy { it.name.lowercase(Locale.ROOT) }
                .thenBy { it.name }
        )
    }

    fun computePreview(
        items: List<RenameItem>,
        state: BatchRenameState,
        existingNamesByFolder: Map<String, Set<String>> = emptyMap(),
        forbiddenChars: String = FORBIDDEN_CHARS,
    ): RenamePreview {
        val sorted = sortItems(items)
        val results = ArrayList<RenamePreviewItem>(sorted.size)

        // Compile regex rule once so an invalid pattern is reported to the whole dialog.
        var regex: Regex? = null
        if (state.regex.enabled && state.regex.pattern.isNotEmpty()) {
            val pattern = if (state.regex.simple) simpleToRegex(state.regex.pattern) else state.regex.pattern
            regex = runCatching {
                val options = if (state.regex.useV2) {
                    setOf(RegexOption.MULTILINE, RegexOption.DOT_MATCHES_ALL, RegexOption.CANON_EQ)
                } else {
                    emptySet()
                }
                Regex(pattern, options)
            }.getOrNull()
            if (regex == null) {
                return RenamePreview(
                    items = sorted.map { RenamePreviewItem(it, it.name, false, null) },
                    globalError = "INVALID_REGEX"
                )
            }
        }

        var numberingPosition = 0
        var itemsInGroup = 0
        var lastFolder: String? = null

        sorted.forEach { item ->
            var base = item.baseName
            var extension = item.extension

            // 1. Regex
            if (state.regex.enabled && regex != null) {
                val replacement = if (state.regex.simple) {
                    simpleReplacementToRegex(state.regex.replacement)
                } else {
                    state.regex.replacement
                }
                if (state.regex.includeExtension) {
                    val full = base + extension
                    val replaced = runCatching { regex.replace(full, replacement) }.getOrElse { full }
                    val split = RenameItem.splitName(replaced, item.isDirectory)
                    base = split.first
                    extension = split.second
                } else {
                    base = runCatching { regex.replace(base, replacement) }.getOrElse { base }
                }
            }

            // 2. Name
            if (state.name.enabled) {
                when (state.name.mode) {
                    NameMode.KEEP -> Unit
                    NameMode.REMOVE -> base = ""
                    NameMode.SET_FIXED -> base = state.name.fixedName
                }
            }

            // 3. Replace
            if (state.replace.enabled && state.replace.find.isNotEmpty()) {
                base = replaceLiteral(
                    base,
                    state.replace.find,
                    state.replace.replace,
                    state.replace.matchCase,
                    state.replace.firstOnly,
                )
            }

            // 4. Case
            if (state.case.enabled && state.case.mode != CaseMode.SAME) {
                base = applyCase(base, state.case.mode, parseExceptions(state.case.exceptions))
            }

            // 5. Remove
            if (state.remove.enabled) {
                base = applyRemove(base, state.remove)
            }

            // 6. Move / copy parts
            if (state.parts.enabled) {
                base = applyParts(base, state.parts)
            }

            // 7. Add
            if (state.add.enabled) {
                base = applyAdd(base, state.add)
            }

            // 8. Auto date
            if (state.date.enabled) {
                val dateText = formatDate(item, state.date)
                if (dateText.isNotEmpty()) {
                    base = if (state.date.placement == DatePlacement.PREFIX) {
                        dateText + state.date.separator + base
                    } else {
                        base + state.date.separator + dateText
                    }
                }
            }

            // 9. Append folder name
            if (state.folder.enabled) {
                val folderText = folderNames(item.parentPath, state.folder.levels, state.folder.separator)
                if (folderText.isNotEmpty()) {
                    base = if (state.folder.placement == FolderPlacement.PREFIX) {
                        folderText + state.folder.separator + base
                    } else {
                        base + state.folder.separator + folderText
                    }
                }
            }

            // 10. Numbering
            if (state.numbering.enabled) {
                val opts = state.numbering
                if (opts.perFolder) {
                    if (lastFolder != item.parentPath) {
                        numberingPosition = 0
                        itemsInGroup = 0
                    }
                    lastFolder = item.parentPath
                }
                if (opts.breakEvery > 0 && itemsInGroup >= opts.breakEvery) {
                    numberingPosition = 0
                    itemsInGroup = 0
                }
                val value = opts.start + numberingPosition * opts.increment
                val token = formatNumber(value, opts)
                base = when (opts.placement) {
                    NumberPlacement.PREFIX -> token + opts.separator + base
                    NumberPlacement.SUFFIX -> base + opts.separator + token
                    NumberPlacement.INSERT -> {
                        val index = (opts.insertPosition.coerceAtLeast(0)).coerceAtMost(base.length)
                        val left = base.substring(0, index)
                        val right = base.substring(index)
                        val leftSep = if (opts.separator.isNotEmpty() && left.isNotEmpty()) opts.separator else ""
                        val rightSep = if (opts.separator.isNotEmpty() && right.isNotEmpty()) opts.separator else ""
                        left + leftSep + token + rightSep + right
                    }
                }
                numberingPosition++
                itemsInGroup++
            }

            val newName = base + extension
            val changed = newName != item.name
            val error = validateName(newName, forbiddenChars)
            results.add(RenamePreviewItem(item, newName, changed, error))
        }

        // Duplicate targets within the same folder.
        val targetGroups = results.filter { it.changed && it.error == null }
            .groupBy { it.newPath.lowercase(Locale.ROOT) }
        targetGroups.forEach { (_, group) ->
            if (group.size > 1) {
                group.forEach { entry ->
                    val idx = results.indexOf(entry)
                    if (idx >= 0) {
                        results[idx] = entry.copy(error = "DUPLICATE_TARGET")
                    }
                }
            }
        }

        // Conflicts with existing files that are not part of this rename batch.
        val changedSourceKeys = results.filter { it.changed }.map { it.item.path.lowercase(Locale.ROOT) }.toHashSet()
        results.forEachIndexed { index, entry ->
            if (entry.changed && entry.error == null) {
                val existing = existingNamesByFolder[entry.item.parentPath.lowercase(Locale.ROOT)]
                val targetKey = entry.newPath.lowercase(Locale.ROOT)
                if (existing != null && existing.contains(entry.newName.lowercase(Locale.ROOT)) && !changedSourceKeys.contains(targetKey)) {
                    results[index] = entry.copy(error = "TARGET_EXISTS")
                }
            }
        }

        return RenamePreview(results)
    }

    /** Snapshot of the existing names per parent folder, used to detect target conflicts. */
    fun collectExistingNames(items: List<RenameItem>): Map<String, Set<String>> {
        val result = HashMap<String, Set<String>>()
        items.map { it.parentPath }.distinct().forEach { parent ->
            val names = runCatching {
                File(parent).list()?.map { it.lowercase(Locale.ROOT) }?.toSet()
            }.getOrNull() ?: emptySet()
            result[parent.lowercase(Locale.ROOT)] = names
        }
        return result
    }

    // -----------------------------------------------------------------------------------------
    // Rule implementations
    // -----------------------------------------------------------------------------------------

    private fun simpleToRegex(pattern: String): String {
        val builder = StringBuilder()
        pattern.forEach { ch ->
            when (ch) {
                '*' -> builder.append("(.*)")
                '?' -> builder.append("(.)")
                else -> builder.append(Regex.escape(ch.toString()))
            }
        }
        return builder.toString()
    }

    /** In simple mode `*` and `?` in the replacement stand for the matched wildcards in order. */
    private fun simpleReplacementToRegex(replacement: String): String {
        val builder = StringBuilder()
        var group = 1
        replacement.forEach { ch ->
            when (ch) {
                '*', '?' -> {
                    builder.append('$').append(group)
                    group++
                }
                '\\', '$' -> builder.append('\\').append(ch)
                else -> builder.append(ch)
            }
        }
        return builder.toString()
    }

    private fun replaceLiteral(text: String, find: String, replace: String, matchCase: Boolean, firstOnly: Boolean): String {
        if (find.isEmpty()) return text
        if (matchCase) {
            return if (firstOnly) {
                val index = text.indexOf(find)
                if (index < 0) text else text.substring(0, index) + replace + text.substring(index + find.length)
            } else {
                text.replace(find, replace)
            }
        }
        val lowerText = text.lowercase(Locale.ROOT)
        val lowerFind = find.lowercase(Locale.ROOT)
        if (firstOnly) {
            val index = lowerText.indexOf(lowerFind)
            return if (index < 0) text else text.substring(0, index) + replace + text.substring(index + find.length)
        }
        val builder = StringBuilder()
        var cursor = 0
        while (true) {
            val index = lowerText.indexOf(lowerFind, cursor)
            if (index < 0) {
                builder.append(text, cursor, text.length)
                break
            }
            builder.append(text, cursor, index)
            builder.append(replace)
            cursor = index + find.length
        }
        return builder.toString()
    }

    private fun parseExceptions(raw: String): Set<String> {
        if (raw.isBlank()) return emptySet()
        return raw.split(',', ';', '\n')
            .flatMap { it.split(Regex("\\s+")) }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { it.lowercase(Locale.ROOT) }
            .toSet()
    }

    private fun applyCase(text: String, mode: CaseMode, exceptions: Set<String>): String {
        if (text.isEmpty()) return text
        val tokens = Regex("[\\p{L}\\p{N}]+|[^\\p{L}\\p{N}]+").findAll(text).map { it.value }.toList()
        return when (mode) {
            CaseMode.SAME -> text
            CaseMode.LOWER, CaseMode.UPPER, CaseMode.TITLE -> tokens.joinToString("") { token ->
                if (!token.first().isLetterOrDigit()) return@joinToString token
                if (exceptions.contains(token.lowercase(Locale.ROOT))) return@joinToString token
                when (mode) {
                    CaseMode.LOWER -> token.lowercase(Locale.ROOT)
                    CaseMode.UPPER -> token.uppercase(Locale.ROOT)
                    else -> token.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
                }
            }
            CaseMode.SENTENCE -> {
                var startOfSentence = true
                tokens.joinToString("") { token ->
                    if (!token.first().isLetterOrDigit()) {
                        if (token.any { it == '.' || it == '!' || it == '?' } || token.contains('\n')) {
                            startOfSentence = true
                        }
                        return@joinToString token
                    }
                    if (exceptions.contains(token.lowercase(Locale.ROOT))) {
                        startOfSentence = false
                        return@joinToString token
                    }
                    val result = if (startOfSentence) {
                        token.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
                    } else {
                        token.lowercase(Locale.ROOT)
                    }
                    startOfSentence = false
                    result
                }
            }
            CaseMode.CAMEL, CaseMode.SNAKE, CaseMode.KEBAB -> {
                val words = tokens.filter { it.first().isLetterOrDigit() }
                words.mapIndexed { index, word ->
                    val isException = exceptions.contains(word.lowercase(Locale.ROOT))
                    when (mode) {
                        CaseMode.CAMEL -> if (index == 0) {
                            if (isException) word else word.lowercase(Locale.ROOT)
                        } else {
                            if (isException) word else word.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
                        }
                        else -> if (isException) word else word.lowercase(Locale.ROOT)
                    }
                }.joinToString(if (mode == CaseMode.SNAKE) "_" else if (mode == CaseMode.KEBAB) "-" else "")
            }
        }
    }

    private fun applyRemove(text: String, opts: RemoveOptions): String {
        var result = text

        // Crop: removes everything before / after a given text.
        if (opts.removeBefore.isNotEmpty()) {
            val idx = result.indexOf(opts.removeBefore)
            if (idx >= 0) result = result.substring(idx)
        }
        if (opts.removeAfter.isNotEmpty()) {
            val idx = result.indexOf(opts.removeAfter)
            if (idx >= 0) result = result.substring(0, idx + opts.removeAfter.length)
        }

        // First n / last n characters.
        if (opts.firstN > 0) {
            result = result.drop(opts.firstN.coerceAtMost(result.length))
        }
        if (opts.lastN > 0) {
            result = result.dropLast(opts.lastN.coerceAtMost(result.length))
        }

        // From / to positions (1-based, inclusive).
        if (opts.fromPosition > 0 && opts.toPosition >= opts.fromPosition) {
            val start = (opts.fromPosition - 1).coerceIn(0, result.length)
            val end = opts.toPosition.coerceIn(start, result.length)
            if (end > start) {
                result = result.removeRange(start, end)
            }
        }

        // Characters.
        if (opts.chars.isNotEmpty()) {
            val removalSet = opts.chars.toSet()
            result = result.filterNot { removalSet.contains(it) }
        }

        // Words (case-insensitive literal removal).
        if (opts.words.isNotBlank()) {
            val words = opts.words.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
            val lower = result.lowercase(Locale.ROOT)
            val ranges = ArrayList<IntRange>()
            words.forEach { word ->
                val lowerWord = word.lowercase(Locale.ROOT)
                var from = 0
                while (from <= lower.length - lowerWord.length) {
                    val index = lower.indexOf(lowerWord, from)
                    if (index < 0) break
                    ranges.add(index until index + word.length)
                    from = index + word.length
                }
            }
            if (ranges.isNotEmpty()) {
                val removeMask = BooleanArray(result.length)
                ranges.forEach { range -> range.forEach { if (it in result.indices) removeMask[it] = true } }
                result = result.filterIndexed { index, _ -> !removeMask[index] }
            }
        }

        // Cleanup boxes.
        if (opts.cleanDigits) {
            result = result.filterNot { it.isDigit() }
        }
        if (opts.cleanHighChars) {
            result = result.filter { ch -> ch.code in 0x20..0x7E }
        }
        if (opts.cleanDoubleSpaces) {
            result = result.replace(Regex(" {2,}"), " ")
        }
        if (opts.cleanAccents) {
            val normalized = Normalizer.normalize(result, Normalizer.Form.NFD)
            result = normalized.replace(Regex("\\p{M}+"), "")
        }
        if (opts.cleanSymbols) {
            result = result.filter { ch -> ch.isLetterOrDigit() || ch.isWhitespace() }
        }
        if (opts.cleanLetters) {
            result = result.filterNot { it.isLetter() }
        }
        if (opts.trim) {
            result = result.trim()
        }
        if (opts.leadDots) {
            result = result.trimStart('.')
        }
        return result
    }

    private fun applyParts(text: String, opts: PartsOptions): String {
        if (text.isEmpty() || opts.count <= 0) return text
        val fromIndex = (opts.from - 1).coerceIn(0, text.length)
        if (fromIndex >= text.length) return text
        val endIndex = (fromIndex + opts.count).coerceAtMost(text.length)
        val part = text.substring(fromIndex, endIndex)
        if (part.isEmpty()) return text

        val working = if (opts.mode == PartsMode.MOVE) {
            text.removeRange(fromIndex, endIndex)
        } else {
            text
        }
        val dest = (opts.to - 1).coerceIn(0, working.length)
        val left = working.substring(0, dest)
        val right = working.substring(dest)
        val sep = opts.separator
        val leftPart = if (sep.isNotEmpty() && left.isNotEmpty() && !left.endsWith(sep)) sep else ""
        val rightPart = if (sep.isNotEmpty() && right.isNotEmpty() && !right.startsWith(sep)) sep else ""
        return left + leftPart + part + rightPart + right
    }

    private fun applyAdd(text: String, opts: AddOptions): String {
        var result = text
        if (opts.wordSpace) {
            result = result.replace(
                Regex("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])"),
                " "
            )
        }
        if (opts.insertText.isNotEmpty()) {
            val index = opts.insertPosition.coerceIn(0, result.length)
            result = result.substring(0, index) + opts.insertText + result.substring(index)
        }
        if (opts.prefix.isNotEmpty()) {
            result = opts.prefix + result
        }
        if (opts.suffix.isNotEmpty()) {
            result = result + opts.suffix
        }
        return result
    }

    private fun formatDate(item: RenameItem, opts: DateOptions): String {
        val baseMillis = when (opts.source) {
            DateSource.CREATED -> item.created
            DateSource.MODIFIED -> item.lastModified
            DateSource.CURRENT -> System.currentTimeMillis()
        }
        if (baseMillis <= 0L) return ""
        val millis = baseMillis + opts.offsetDays * 86_400_000L
        var pattern = opts.format.pattern ?: opts.customFormat
        if (pattern.isBlank()) return ""
        if (!opts.includeCentury) {
            pattern = pattern.replace("yyyy", "yy").replace("YYYY", "YY")
        }
        return runCatching {
            SimpleDateFormat(pattern, Locale.US).format(Date(millis))
        }.getOrDefault("")
    }

    private fun folderNames(parentPath: String, levels: Int, separator: String): String {
        if (parentPath.isBlank() || levels <= 0) return ""
        val segments = parentPath.split('/', '\\').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return ""
        val count = levels.coerceAtMost(segments.size)
        return segments.takeLast(count).joinToString(separator)
    }

    private fun formatNumber(value: Int, opts: NumberingOptions): String {
        return when (opts.type) {
            NumberType.DECIMAL -> padNumber(value.coerceAtLeast(0).toString(), opts.padding)
            NumberType.HEX -> padNumber(value.coerceAtLeast(0).toString(16), opts.padding)
                .let { if (opts.casing == NumberCase.UPPER) it.uppercase(Locale.ROOT) else it.lowercase(Locale.ROOT) }
            NumberType.LETTERS -> toLetters(value.coerceAtLeast(1))
                .let { if (opts.casing == NumberCase.LOWER) it.lowercase(Locale.ROOT) else it }
            NumberType.ROMAN -> toRoman(value.coerceAtLeast(1))
                .let { if (opts.casing == NumberCase.LOWER) it.lowercase(Locale.ROOT) else it }
        }
    }

    private fun padNumber(text: String, padding: Int): String {
        if (padding <= 0 || text.length >= padding) return text
        return text.padStart(padding, '0')
    }

    /** Bijective base-26: 1 -> A, 26 -> Z, 27 -> AA. */
    private fun toLetters(value: Int): String {
        var n = value
        val builder = StringBuilder()
        while (n > 0) {
            n -= 1
            builder.insert(0, ('A' + (n % 26)))
            n /= 26
        }
        return builder.toString().ifEmpty { "A" }
    }

    private fun toRoman(value: Int): String {
        var n = value.coerceIn(1, 3999)
        val values = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
        val symbols = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
        val builder = StringBuilder()
        for (i in values.indices) {
            while (n >= values[i]) {
                n -= values[i]
                builder.append(symbols[i])
            }
        }
        return builder.toString()
    }

    private fun validateName(name: String, forbiddenChars: String): String? {
        if (name.isEmpty()) return "EMPTY_NAME"
        if (name == "." || name == "..") return "INVALID_NAME"
        if (name.any { it.code < 0x20 || forbiddenChars.contains(it) }) return "INVALID_CHARS"
        if (name.length > 255) return "NAME_TOO_LONG"
        return null
    }

    const val FORBIDDEN_CHARS = "/\\:*?\"<>|\u0000"
}
