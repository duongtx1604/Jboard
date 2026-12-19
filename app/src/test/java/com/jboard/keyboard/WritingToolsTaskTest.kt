package com.jboard.keyboard

import com.jboard.keyboard.writingtools.WritingToolsTask
import org.junit.Assert.assertTrue
import org.junit.Test

class WritingToolsTaskTest {

    @Test
    fun testWritingToolsTaskCoverage() {
        val tasks = WritingToolsTask.entries.toTypedArray()
        assertTrue(tasks.contains(WritingToolsTask.PROOFREAD))
        assertTrue(tasks.contains(WritingToolsTask.REWRITE))
        assertTrue(tasks.contains(WritingToolsTask.FRIENDLY))
        assertTrue(tasks.contains(WritingToolsTask.PROFESSIONAL))
        assertTrue(tasks.contains(WritingToolsTask.CONCISE))
        assertTrue(tasks.contains(WritingToolsTask.SUMMARY))
        assertTrue(tasks.contains(WritingToolsTask.KEY_POINTS))
        assertTrue(tasks.contains(WritingToolsTask.LIST))
        assertTrue(tasks.contains(WritingToolsTask.TABLE))
        assertTrue(tasks.contains(WritingToolsTask.COMPOSE))
        assertTrue(tasks.contains(WritingToolsTask.CUSTOM))
    }
}
