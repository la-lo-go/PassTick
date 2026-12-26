package org.ligi.passandroid.ui.compose

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.ligi.passandroid.domain.timeline.buildPassTimeline
import org.ligi.passandroid.model.pass.PassType
import org.ligi.passandroid.repository.PassSnapshot
import org.ligi.passandroid.repository.PassTimeSpanSnapshot
import org.ligi.passandroid.repository.ThemeMode
import org.ligi.passandroid.ui.theme.PassTheme
import org.threeten.bp.Instant
import org.threeten.bp.ZoneId
import org.threeten.bp.ZonedDateTime

class TimelineTimesTest {

    @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun pass(id: String, from: String?, to: String?) = PassSnapshot(
        id = id,
        description = id,
        creator = null,
        type = PassType.EVENT,
        accentColor = 0,
        barcodeFormat = null,
        barcodeMessage = null,
        barcodeAlternativeText = null,
        fields = emptyList(),
        locations = emptyList(),
        calendarTimeSpan = PassTimeSpanSnapshot(from?.let(ZonedDateTime::parse), to?.let(ZonedDateTime::parse)),
    )

    @Test
    fun theTimelineShowsTheTimeOfThePassAndUntilForAnEnd() {
        val timeline = buildPassTimeline(
            listOf(
                pass("Train", "2026-09-10T08:10:00+02:00", "2026-09-10T10:40:00+02:00"),
                pass("Discount", null, "2026-09-10T21:00:00+02:00"),
            ),
            now = Instant.parse("2026-09-01T00:00:00Z"),
            zoneId = ZoneId.of("UTC"),
        )
        composeRule.setContent {
            PassTheme(ThemeMode.DARK) { TimelineScreen(TimelineUiState(timeline), onAction = {}) }
        }

        composeRule.onNodeWithText("· 08:10", substring = true).assertExists()
        composeRule.onNodeWithText("· 21:00", substring = true).assertExists()
        composeRule.onNodeWithText("Until", substring = true).assertExists()
    }
}
