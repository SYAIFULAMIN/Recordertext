package com.example

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.audio.NoiseReductionLevel
import com.example.audio.PlaybackState
import com.example.data.local.RecordingEntity
import com.example.ui.screens.RecordingsScreen
import com.example.ui.theme.NaraStudioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RemoveNoiseButtonTest {
  @get:Rule val compose = createComposeRule()

  @Test
  fun tombolMembukaPilihanTingkatLaluMemulai() {
    val recording = RecordingEntity(
      id = 7, title = "Uji", filePath = "/tidak/ada.m4a", durationMs = 1000, scriptText = "",
      timedSegmentsJson = "[]", wpmUsed = 135, syncMode = "auto", wordCount = 0, waveformCsv = ""
    )
    var chosen: Pair<Long, NoiseReductionLevel>? = null
    compose.setContent {
      NaraStudioTheme {
        RecordingsScreen(
          recordings = listOf(recording), selectedRecordingId = 7, playbackState = PlaybackState(),
          onSelectRecording = {}, onOpenPlayback = { _, _ -> }, onTogglePlayback = {}, onSeekPlayback = {},
          onSkipPlayback = {}, onSetPlaybackSpeed = {}, onStopPlayback = {}, onRenameRecording = { _, _ -> },
          onDeleteRecording = {}, noiseCleaning = null,
          onRemoveNoise = { rec, level -> chosen = rec.id to level },
          onRetake = { _, _ -> }, onOpenEqualizer = { _, _ -> }, undoableRecordingId = null, onUndoRetake = {},
          onGoToStudio = {}, onShowMessage = {}
        )
      }
    }
    compose.onNodeWithTag("player_remove_noise_button").assertIsDisplayed().performClick()
    compose.onNodeWithTag("noise_level_STRONG").assertIsDisplayed().performClick()
    compose.onNodeWithText("Mulai").performClick()
    compose.runOnIdle { assertEquals(7L to NoiseReductionLevel.STRONG, chosen) }
  }
}
