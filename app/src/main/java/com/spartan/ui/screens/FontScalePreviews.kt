package com.spartan.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.spartan.domain.engine.MorningVerdict
import com.spartan.domain.engine.RecoveryZone
import com.spartan.domain.engine.StrainZone
import com.spartan.domain.engine.WhyToday
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.ReadinessBand
import com.spartan.domain.model.TimeOfDay
import com.spartan.ui.theme.SpartanTheme
import java.time.LocalDate

/**
 * Large-font QA previews (docs/Spartan_Enhancements.md §4): render Today at 1.5× and 2.0× font
 * scale in Android Studio to catch clipped or unreachable parts before release. Preview-only sample
 * state, never shipped behavior. It carries a Ready verdict and its "Why?", so the previews show a
 * scored day and not the waiting one.
 */
private fun previewState() = MainUiState(
    onboardingComplete = true,
    planHeadline = "A steady day.",
    readinessBand = ReadinessBand.BALANCED,
    recoveryScore = 64,
    whoopIsMock = true,
    verdict = MorningVerdict.Ready(
        cycleEpochDay = LocalDate.now().toEpochDay(),
        recoveryScore = 64,
        zone = RecoveryZone.YELLOW,
        band = ReadinessBand.BALANCED,
        previousRecoveryScore = 81,
        strainTarget = StrainZone.MODERATE,
    ),
    whyToday = WhyToday(
        summary = "Yellow, 64%, down from 81% yesterday",
        reasons = listOf("Sleep was 7h 34m of about 9h 50m needed.", "HRV is in your usual range."),
        conclusion = "So today is a steady day, with an earlier night to catch up on sleep.",
    ),
    strainTarget = StrainZone.MODERATE,
    sleptHours = 7.0 + 34.0 / 60,
    sleepNeedHours = 9.0 + 50.0 / 60,
    dataThroughEpochDay = LocalDate.now().toEpochDay(),
    todayActivities = listOf(
        DailyActivity(
            id = "p:mobility",
            title = "Loosen hips and shoulders",
            category = ActivityCategory.MOBILITY,
            priority = ActivityPriority.RECOMMENDED,
            whyItMatters = "Gentle movement suits a lower-recovery day.",
            instructions = listOf("Move your hips, ankles, upper back and shoulders.", "Breathe easily throughout."),
            estimatedMinutes = 10,
            intensity = Intensity.EASY,
            bestTimeOfDay = TimeOfDay.MORNING,
            ruleId = "LOW_RECOVERY",
        ),
    ),
)

@Preview(name = "Check-in 1.0x", fontScale = 1.0f, showBackground = true)
@Composable
private fun CheckInPreviewDefault() {
    SpartanTheme { CheckInScreen(previewState(), {}, {}, {}, {}, {}, {}) }
}

@Preview(name = "Check-in 1.5x", fontScale = 1.5f, showBackground = true)
@Composable
private fun CheckInPreviewLarge() {
    SpartanTheme { CheckInScreen(previewState(), {}, {}, {}, {}, {}, {}) }
}

@Preview(name = "Check-in 2.0x", fontScale = 2.0f, showBackground = true)
@Composable
private fun CheckInPreviewHuge() {
    SpartanTheme { CheckInScreen(previewState(), {}, {}, {}, {}, {}, {}) }
}
