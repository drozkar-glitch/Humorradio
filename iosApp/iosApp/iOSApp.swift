import SwiftUI
import UIKit
import AVFoundation
import MediaPlayer
import ComposeApp

final class IosNowPlayingCoordinator {
    static let shared = IosNowPlayingCoordinator()
    private var configured = false

    func setupIfNeeded() {
        if configured { return }
        configured = true

        let cc = MPRemoteCommandCenter.shared()

        cc.playCommand.isEnabled = true
        cc.playCommand.addTarget { _ in
            MainViewControllerKt.iosRemotePlay()
            return .success
        }

        cc.pauseCommand.isEnabled = true
        cc.pauseCommand.addTarget { _ in
            MainViewControllerKt.iosRemotePause()
            return .success
        }

        cc.togglePlayPauseCommand.isEnabled = true
        cc.togglePlayPauseCommand.addTarget { _ in
            MainViewControllerKt.iosRemoteToggle()
            return .success
        }

        cc.nextTrackCommand.isEnabled = true
        cc.nextTrackCommand.addTarget { _ in
            MainViewControllerKt.iosRemoteNext()
            return .success
        }

        cc.previousTrackCommand.isEnabled = true
        cc.previousTrackCommand.addTarget { _ in
            MainViewControllerKt.iosRemotePrev()
            return .success
        }

        cc.skipForwardCommand.preferredIntervals = [NSNumber(value: 30)]
        cc.skipForwardCommand.addTarget { _ in
            MainViewControllerKt.iosRemoteSkipForward()
            return .success
        }

        cc.skipBackwardCommand.preferredIntervals = [NSNumber(value: 15)]
        cc.skipBackwardCommand.addTarget { _ in
            MainViewControllerKt.iosRemoteSkipBackward()
            return .success
        }

        cc.changePlaybackPositionCommand.addTarget { event in
            guard let posEvent = event as? MPChangePlaybackPositionCommandEvent else {
                return .commandFailed
            }
            NotificationCenter.default.post(
                name: Notification.Name("RadioPMRemoteSeek"),
                object: NSNumber(value: posEvent.positionTime)
            )
            return .success
        }

        NotificationCenter.default.addObserver(
            forName: Notification.Name("RadioPMNowPlayingChanged"),
            object: nil,
            queue: .main
        ) { [weak self] _ in
            self?.refreshNowPlayingInfo()
        }

        NotificationCenter.default.addObserver(
            forName: UIApplication.willResignActiveNotification,
            object: nil,
            queue: .main
        ) { _ in
            NotificationCenter.default.post(name: Notification.Name("RadioPMAppWillBackground"), object: nil)
        }

        NotificationCenter.default.addObserver(
            forName: UIApplication.willTerminateNotification,
            object: nil,
            queue: .main
        ) { _ in
            NotificationCenter.default.post(name: Notification.Name("RadioPMAppWillBackground"), object: nil)
        }
    }

    func refreshNowPlayingInfo() {
        let isPlaying = MainViewControllerKt.iosNowPlayingIsPlaying()
        let isBook = MainViewControllerKt.iosNowPlayingIsAudiobook()
        let title = MainViewControllerKt.iosNowPlayingTitle()
        let subtitle = MainViewControllerKt.iosNowPlayingSubtitle()
        let posSec = MainViewControllerKt.iosNowPlayingPositionSec()
        let durSec = MainViewControllerKt.iosNowPlayingDurationSec()

        let cc = MPRemoteCommandCenter.shared()
        cc.skipForwardCommand.isEnabled = isBook
        cc.skipBackwardCommand.isEnabled = isBook
        cc.changePlaybackPositionCommand.isEnabled = isBook

        var info: [String: Any] = [
            MPMediaItemPropertyTitle: title,
            MPMediaItemPropertyArtist: subtitle,
            MPMediaItemPropertyAlbumTitle: "Rádio PM",
            MPNowPlayingInfoPropertyPlaybackRate: isPlaying ? 1.0 : 0.0
        ]

        if isBook {
            info[MPNowPlayingInfoPropertyIsLiveStream] = false
            info[MPNowPlayingInfoPropertyElapsedPlaybackTime] = max(0.0, posSec)
            if durSec > 0.0 {
                info[MPMediaItemPropertyPlaybackDuration] = durSec
            }
        } else {
            info[MPNowPlayingInfoPropertyIsLiveStream] = true
        }

        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }
}

@main
struct iOSApp: App {
    init() {
        // Povolení přehrávání zvuku na pozadí i při zamknutém iPhonu + registrace Lock Screen ovládání
        do {
            try AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
            try AVAudioSession.sharedInstance().setActive(true)
        } catch {
            print("Chyba inicializace AVAudioSession: \(error)")
        }
        IosNowPlayingCoordinator.shared.setupIfNeeded()
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
