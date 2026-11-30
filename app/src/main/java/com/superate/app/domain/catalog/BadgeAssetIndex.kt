package com.superate.app.domain.catalog

/** Resolves bundled badge assets strictly by their official specialty code. */
class BadgeAssetIndex(
    specialtyCodes: Set<String>,
    assetFileNames: Set<String>
) {
    private val availableFiles = assetFileNames.toSet()
    private val validCodes = specialtyCodes.filter { CODE_PATTERN.matches(it) }.toSet()

    fun assetPathFor(code: String): String? {
        if (code !in validCodes) return null
        val fileName = "$code.jpg"
        return if (fileName in availableFiles) "badges/$fileName" else null
    }

    fun missingCodes(): Set<String> = validCodes.filterNot { "$it.jpg" in availableFiles }.toSet()

    fun unassignedFiles(): Set<String> =
        availableFiles.filter { file -> file !in validCodes.map { "$it.jpg" }.toSet() }.toSet()

    private companion object {
        val CODE_PATTERN = Regex("[A-Z]{2}[0-9]{3}")
    }
}
