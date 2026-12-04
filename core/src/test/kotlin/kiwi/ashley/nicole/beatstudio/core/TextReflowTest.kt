package kiwi.ashley.nicole.beatstudio.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class TextReflowTest {
    private fun texts(blocks: List<ReflowedBlock>) = blocks.map { b -> b.map { it.text } }

    @Test
    fun `joins hard-wrapped lines and keeps paragraph breaks`() {
        val text = """
            |  The first paragraph is wrapped by hand at a fixed width so that
            |it reads well in a terminal.  It goes on for a while.
            |
            |The second paragraph has only one line but it is long enough here.
        """.trimMargin()
        assertEquals(
            listOf(
                listOf("The first paragraph is wrapped by hand at a fixed width so that it reads well in a terminal. It goes on for a while."),
                listOf("The second paragraph has only one line but it is long enough here."),
            ),
            texts(reflowText(text)),
        )
    }

    @Test
    fun `keeps short lines, centred titles and list items apart`() {
        val text = """
            |                    A CENTRED TITLE
            |                       Version 1
            |
            |Copyright 2026 Someone
            |All rights reserved.
            |
            |Redistribution and use in source and binary forms, with or without
            |modification, are permitted provided that these conditions are met:
            |    * Redistributions of source code must retain the above copyright
            |notice, this list of conditions and the following disclaimer.
            |    * Redistributions in binary form must reproduce the above notice.
            |
            |Section heading
            |==============
        """.trimMargin()
        val blocks = reflowText(text)
        assertEquals(
            listOf(
                listOf("A CENTRED TITLE", "Version 1"),
                listOf("Copyright 2026 Someone", "All rights reserved."),
                listOf(
                    "Redistribution and use in source and binary forms, with or without modification, are permitted provided that these conditions are met:",
                    "* Redistributions of source code must retain the above copyright notice, this list of conditions and the following disclaimer.",
                    "* Redistributions in binary form must reproduce the above notice.",
                ),
                listOf("Section heading"),
            ),
            texts(blocks),
        )
        assertTrue(blocks[0].all { it.centred })
        assertEquals(listOf(0, 1, 1), blocks[2].map { it.level })
    }

    @Test
    fun `hanging indents join into one item`() {
        val text = """
            |1.5. "Incompatible With Secondary Licenses"
            |    means
            |
            |    (a) that the initial Contributor has attached the notice described
            |        in Exhibit B to the Covered Software; or
        """.trimMargin()
        val blocks = reflowText(text)
        assertEquals(
            listOf(
                listOf("1.5. \"Incompatible With Secondary Licenses\"", "means"),
                listOf("(a) that the initial Contributor has attached the notice described in Exhibit B to the Covered Software; or"),
            ),
            texts(blocks),
        )
        assertEquals(listOf(0, 1), blocks[0].map { it.level })
        assertEquals(1, blocks[1][0].level)
    }

    @Test
    fun `reflows the GPL`() {
        val blocks = reflowText(File("../LICENSE").readText())
        val first = blocks.first()
        assertEquals(listOf("GNU GENERAL PUBLIC LICENSE", "Version 3, 29 June 2007"), first.map { it.text })
        assertTrue(first.all { it.centred })
        val item = blocks.flatten().first { it.text.startsWith("c) Convey individual copies of the object code") }
        assertEquals(1, item.level)
        assertTrue(item.text.endsWith("in accord with subsection 6b."), item.text)
    }
}
