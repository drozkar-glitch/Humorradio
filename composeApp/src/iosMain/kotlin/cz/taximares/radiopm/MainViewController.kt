package cz.taximares.radiopm

import androidx.compose.ui.window.ComposeUIViewController

fun MainViewController() = ComposeUIViewController { App() }

fun iosNowPlayingTitle(): String = RadioController.getNowPlayingTitleForIos()

fun iosNowPlayingSubtitle(): String = RadioController.getNowPlayingSubtitleForIos()

fun iosNowPlayingIsPlaying(): Boolean = RadioController.isPlaying.value

fun iosNowPlayingIsAudiobook(): Boolean = RadioController.playbackMode.value == PlaybackMode.AUDIOBOOK

fun iosNowPlayingPositionSec(): Double = RadioController.audiobookPositionMs.value.toDouble() / 1000.0

fun iosNowPlayingDurationSec(): Double = RadioController.audiobookDurationMs.value.toDouble() / 1000.0

fun iosRemotePlay() = RadioController.handleIosRemotePlay()

fun iosRemotePause() = RadioController.handleIosRemotePause()

fun iosRemoteToggle() = RadioController.togglePlayback()

fun iosRemoteNext() = RadioController.playNextStation()

fun iosRemotePrev() = RadioController.playPreviousStation()

fun iosRemoteSkipForward() = RadioController.seekAudiobookRelative(30_000L)

fun iosRemoteSkipBackward() = RadioController.seekAudiobookRelative(-15_000L)
