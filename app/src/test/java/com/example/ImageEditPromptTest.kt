package com.example

import com.example.imageedit.EditSize
import com.example.imageedit.ImageEditPromptBuilder
import com.example.imageedit.EditPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageEditPromptTest {

    @Test
    fun enhanceWithoutUserPromptUsesPresetInstructionOnly() {
        val out = ImageEditPromptBuilder.build(EditPreset.ENHANCE, "")
        assertEquals(EditPreset.ENHANCE.instructionEn, out)
    }

    @Test
    fun bengaliUserPromptIsPassedThroughVerbatim() {
        val out = ImageEditPromptBuilder.build(EditPreset.BACKGROUND_REMOVE, "ব্যাকগ্রাউন্ড সাদা করে দিন")
        assertTrue(out.contains("ব্যাকগ্রাউন্ড সাদা করে দিন"))
        assertTrue(out.contains("white background"))
    }

    @Test
    fun customPresetKeepsSubjectInstruction() {
        val out = ImageEditPromptBuilder.build(EditPreset.CUSTOM, "make it sunset")
        assertTrue(out.contains("make it sunset"))
        assertTrue(out.contains("recognizable"))
    }

    @Test
    fun targetPresetsRequireUserPrompt() {
        assertTrue(ImageEditPromptBuilder.requiresUserPrompt(EditPreset.BACKGROUND_REPLACE))
        assertTrue(ImageEditPromptBuilder.requiresUserPrompt(EditPreset.OBJECT_REMOVE))
        assertTrue(ImageEditPromptBuilder.requiresUserPrompt(EditPreset.STYLE))
        assertTrue(ImageEditPromptBuilder.requiresUserPrompt(EditPreset.OUTFIT_CHANGE))
        assertTrue(ImageEditPromptBuilder.requiresUserPrompt(EditPreset.OBJECT_ADD))
        assertFalse(ImageEditPromptBuilder.requiresUserPrompt(EditPreset.ENHANCE))
        assertFalse(ImageEditPromptBuilder.requiresUserPrompt(EditPreset.BACKGROUND_REMOVE))
        assertFalse(ImageEditPromptBuilder.requiresUserPrompt(EditPreset.CUSTOM))
    }

    @Test
    fun sizeLabelsRoundTrip() {
        EditSize.entries.forEach { assertEquals(it, EditSize.fromLabel(it.label)) }
        assertEquals(EditSize.AUTO, EditSize.fromLabel("nonsense"))
        assertEquals("", EditSize.AUTO.openAiSize)
    }

    @Test
    fun presetIdsRoundTrip() {
        EditPreset.entries.forEach { assertEquals(it, EditPreset.fromId(it.id)) }
        assertEquals(EditPreset.CUSTOM, EditPreset.fromId(null))
    }
}
