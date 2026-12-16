package elovaire.music.droidbeauty.app.ui.theme

import androidx.compose.material3.Typography
import elovaire.music.droidbeauty.app.domain.model.TextSizePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class TypographyTest {
    @Test
    fun eachRoleUsesTheAppFamilyAndAppliesThePresetOnce() {
        val base = elovaireTypography(1f)
        assertNotNull(base.bodyLarge.fontFamily)
        for (preset in TextSizePreset.entries) {
            val scale = preset.scaleFactor
            val actual = elovaireTypography(scale)
            for ((before, after) in roles(base).zip(roles(actual))) {
                assertEquals(base.bodyLarge.fontFamily, after.fontFamily)
                assertEquals(before.fontWeight, after.fontWeight)
                assertEquals(before.fontSize * scale, after.fontSize)
                if (before.lineHeight.isSp) assertEquals(before.lineHeight * scale, after.lineHeight)
                if (before.letterSpacing.isSp) assertEquals(before.letterSpacing * scale, after.letterSpacing)
            }
        }
    }

    private fun roles(t: Typography) = listOf(
        t.displayLarge, t.displayMedium, t.displaySmall,
        t.headlineLarge, t.headlineMedium, t.headlineSmall,
        t.titleLarge, t.titleMedium, t.titleSmall,
        t.bodyLarge, t.bodyMedium, t.bodySmall,
        t.labelLarge, t.labelMedium, t.labelSmall,
    )
}
