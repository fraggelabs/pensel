package app.pensel.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ArtColorTest {
    @Test fun parsesSixDigitHex() {
        assertThat(ArtColor.parseHex("#2F5DA8")).isEqualTo(ArtColor(0xFF2F5DA8.toInt()))
        assertThat(ArtColor.parseHex("2f5da8")).isEqualTo(ArtColor(0xFF2F5DA8.toInt()))
    }

    @Test fun parsesShortHex() {
        assertThat(ArtColor.parseHex("#fa0")).isEqualTo(ArtColor(0xFFFFAA00.toInt()))
    }

    @Test fun rejectsInvalidHex() {
        assertThat(ArtColor.parseHex("#12345")).isNull()
        assertThat(ArtColor.parseHex("zzzzzz")).isNull()
        assertThat(ArtColor.parseHex("")).isNull()
    }

    @Test fun formatsHex() {
        assertThat(ArtColor(0xFF0A0B0C.toInt()).toHex()).isEqualTo("#0A0B0C")
    }

    @Test fun hsvRoundTripsForPalette() {
        for (color in ArtColor.DefaultPalette) {
            assertThat(ArtColor.fromHsv(color.toHsv())).isEqualTo(color)
        }
    }

    @Test fun pureHues() {
        assertThat(ArtColor.fromHsv(Hsv(0f, 1f, 1f))).isEqualTo(ArtColor.rgb(255, 0, 0))
        assertThat(ArtColor.fromHsv(Hsv(120f, 1f, 1f))).isEqualTo(ArtColor.rgb(0, 255, 0))
        assertThat(ArtColor.fromHsv(Hsv(240f, 1f, 1f))).isEqualTo(ArtColor.rgb(0, 0, 255))
    }
}
