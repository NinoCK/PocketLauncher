package io.github.ninock.pocketlauncher.core.settings

/**
 * Splits a plain-text document hard-wrapped for 80 columns (a license file, say) into paragraphs that can wrap to any
 * width: paragraphs are separated by blank lines, and the lines inside one are joined with single spaces. Any line
 * endings are accepted; empty paragraphs are dropped.
 */
fun reflowParagraphs(text: String): List<String> =
    text.replace("\r\n", "\n").replace('\r', '\n')
        .split(BLANK_LINE)
        .map { paragraph -> paragraph.lines().map(String::trim).filter(String::isNotEmpty).joinToString(" ") }
        .filter { it.isNotEmpty() }

private val BLANK_LINE = Regex("\n[ \t]*\n")
