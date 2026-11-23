package app.pensel.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PaperColorsTest {
    @Test fun lightPapersAreLight() {
        for (p in listOf(PaperColors.Default, PaperColors.White, PaperColors.Grey, PaperColors.Kraft)) assertThat(PaperColors.isDark(p)).isFalse()
    }

    @Test fun darkPapersAreDark() {
        assertThat(PaperColors.isDark(PaperColors.Dark)).isTrue()
        assertThat(PaperColors.isDark(PaperColors.Black)).isTrue()
    }

    @Test fun luminanceEnds() {
        assertThat(PaperColors.luminance(0xFFFFFFFF.toInt())).isWithin(1e-9).of(1.0)
        assertThat(PaperColors.luminance(0xFF000000.toInt())).isWithin(1e-9).of(0.0)
    }

    @Test fun defaultComesFirst() {
        assertThat(PaperColors.Presets.first()).isEqualTo(PaperColors.Default)
        assertThat(DocumentMeta().paper).isEqualTo(PaperColors.Default)
    }
}
