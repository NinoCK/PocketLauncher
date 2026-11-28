package io.github.ninock.pocketlauncher.core.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextReflowTest {
    @Test fun joinsWrappedLines_andSplitsOnBlankLines() {
        val text = "MIT License\n\nCopyright (c) 2026 Someone\n\nPermission is hereby granted, free of charge,\nto any person\n"
        assertEquals(
            listOf("MIT License", "Copyright (c) 2026 Someone", "Permission is hereby granted, free of charge, to any person"),
            reflowParagraphs(text),
        )
    }

    @Test fun windowsLineEndings_indentation_andRunsOfBlankLines() {
        val text = "   Apache License\r\n   Version 2.0\r\n\r\n  \r\n\r\n   1. Definitions.\r\n"
        assertEquals(listOf("Apache License Version 2.0", "1. Definitions."), reflowParagraphs(text))
    }

    @Test fun emptyText_hasNoParagraphs() {
        assertTrue(reflowParagraphs("").isEmpty())
        assertTrue(reflowParagraphs("\n\n  \n").isEmpty())
    }
}
