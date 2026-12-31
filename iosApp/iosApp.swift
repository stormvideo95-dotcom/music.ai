/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

import AppIntents
import AVFoundation
import Combine
import Foundation
import Sentry
import Shared
import SwiftUI
import WidgetKit

@main
struct MetrolistApp: App {
    init() {
        IosCrashRecovery.shared.install()
        NSSetUncaughtExceptionHandler { exception in
            IosCrashRecovery.shared.recordNative(message: "\(exception.name.rawValue): \(exception.reason ?? "")\n\(exception.callStackSymbols.joined(separator: "\n"))")
        }
        configureAppAudioSession()
        if UserDefaults.standard.object(forKey: "iosOnboardingComplete") == nil {
            let existingDatabase = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)
                .first?.appendingPathComponent("metrolist/metrolist.db")
            let isUpgrade = existingDatabase.map { FileManager.default.fileExists(atPath: $0.path) } ?? false
            UserDefaults.standard.set(isUpgrade, forKey: "iosOnboardingComplete")
        }
        if !IosCrashRecovery.shared.hasPendingReport {
            MetrolistPlatform.shared.initialize()
        }
        if UserDefaults.standard.bool(forKey: "sentryEnabled") {
            startSentryReporting()
        }
    }

    var body: some Scene {
        WindowGroup {
            AppHostView()
        }
    }

    private func configureAppAudioSession() {
        do {
            let audioSession = AVAudioSession.sharedInstance()
            try audioSession.setCategory(.playback, mode: .default)
        } catch {
            print("Audio session configuration error: \(error.localizedDescription)")
        }
    }
}

private struct AppHostView: View {
    @State private var statusBarHidden = false
    @State private var sentryEnabled = UserDefaults.standard.bool(forKey: "sentryEnabled")

    var body: some View {
        ComposeView()
            .ignoresSafeArea()
            .statusBarHidden(statusBarHidden)
            .onAppear {
                syncSentryConsent()
            }
            .task {
                await refreshStormifyWidgetData()
            }
            .onReceive(NotificationCenter.default.publisher(for: UserDefaults.didChangeNotification).receive(on: RunLoop.main)) { _ in
                syncSentryConsent()
            }
            .onReceive(NotificationCenter.default.publisher(for: Notification.Name("com.metrolist.statusBarVisibilityChanged"))) { notification in
                statusBarHidden = (notification.object as? NSNumber)?.boolValue ?? false
            }
            .onOpenURL { url in
                if !handleStormifyWidgetURL(url) {
                    MainViewControllerKt.handleOpenUrl(url: url.absoluteString)
                }
            }
            .onContinueUserActivity(NSUserActivityTypeBrowsingWeb) { activity in
                guard let url = activity.webpageURL else { return }
                MainViewControllerKt.handleOpenUrl(url: url.absoluteString)
            }
    }

    private func refreshStormifyWidgetData() async {
        let group = "group.com.metrolist.MetrolistApp"
        guard let defaults = UserDefaults(suiteName: group) else { return }
        for attempt in 0 ..< 4 {
            let playlists = (try? await MainViewControllerKt.shortcutPlaylistsForWidget()) ?? []
            if playlists.isEmpty {
                if attempt < 3 { try? await Task.sleep(nanoseconds: 2_000_000_000) }
                continue
            }
            let stored = playlists.map { ["id": $0.id, "name": $0.name, "art": $0.artworkUrl] }
            defaults.set(stored, forKey: "stormify_playlists")
            if let dir = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group) {
                for item in playlists where !item.artworkUrl.isEmpty {
                    let dest = dir.appendingPathComponent("art_\(item.id).jpg")
                    if !FileManager.default.fileExists(atPath: dest.path),
                       let url = URL(string: item.artworkUrl),
                       let (data, _) = try? await URLSession.shared.data(from: url) {
                        try? data.write(to: dest)
                    }
                }
            }
            WidgetCenter.shared.reloadAllTimelines()
            return
        }
    }

    private func handleStormifyWidgetURL(_ url: URL) -> Bool {
        guard url.scheme == "stormify" else { return false }
        if url.host == "playlist" {
            let id = url.lastPathComponent
            guard !id.isEmpty, id != "playlist" else { return false }
            MainViewControllerKt.shortcutPlayPlaylist(id: id)
            return true
        }
        guard url.host == "action" else { return false }
        switch url.lastPathComponent {
        case "resume": MainViewControllerKt.shortcutResume()
        case "pause": MainViewControllerKt.shortcutPause()
        case "playpause": MainViewControllerKt.shortcutTogglePlayPause()
        case "next": MainViewControllerKt.shortcutSkipNext()
        case "previous": MainViewControllerKt.shortcutSkipPrevious()
        default: return false
        }
        return true
    }

    private func syncSentryConsent() {
        let consent = UserDefaults.standard.bool(forKey: "sentryEnabled")
        guard consent != sentryEnabled else { return }
        sentryEnabled = consent
        if consent {
            startSentryReporting()
        } else {
            SentrySDK.close()
        }
    }
}

private func startSentryReporting() {
    guard IosSentryKt.iosCrashReportingAvailable() else { return }
    SentrySDK.start { options in
        options.dsn = "https://fe4474514a54a507252b26c60e229016@o4511744603193344.ingest.de.sentry.io/4511744608436304"
        options.debug = false
        options.environment = "production"
        options.sendDefaultPii = false
        options.tracesSampleRate = 0.0
        options.failedRequestTargets = [
            try? NSRegularExpression(
                pattern: #"^https://(?:(?:[a-z0-9-]+\.)*metrolist\.cc|metroserverx\.meowery\.eu)(?::443)?(?:[/?#]|$)"#,
                options: .caseInsensitive
            )
        ].compactMap { $0 }
        options.failedRequestStatusCodes = [HttpStatusCodeRange(min: 500, max: 599)]
        options.attachScreenshot = false
        options.attachViewHierarchy = false
        options.releaseName = IosSentryKt.iosSentryRelease()
        options.initialScope = { scope in
            let revision = IosSentryKt.iosSentrySourceRevision()
            if !revision.isEmpty {
                scope.setTag(value: revision, key: "source_revision")
            }
            return scope
        }
        options.beforeBreadcrumb = { breadcrumb in
            redactBreadcrumb(breadcrumb)
            return breadcrumb
        }
        options.beforeSend = { event in
            if event.exceptions?.contains(where: { $0.type == "HTTPClientError" }) == true,
               let status = event.context?["response"]?["status_code"] as? NSNumber,
               LyricsResponseKt.isExpectedLyricsServiceFailure(url: event.request?.url, statusCode: status.int32Value) {
                return nil
            }
            event.user = nil
            if let request = event.request {
                request.url = request.url.map(redactDiagnostic)
                request.queryString = nil
                request.fragment = nil
                request.cookies = nil
                request.headers = nil
            }
            event.message = event.message.map { SentryMessage(formatted: redactDiagnostic($0.formatted)) }
            event.extra = event.extra?.mapValues(redactDiagnosticValue)
            event.exceptions?.forEach { $0.value = $0.value.map(redactDiagnostic) }
            event.threads?.forEach { $0.name = $0.name.map(redactDiagnostic) }
            event.breadcrumbs?.forEach(redactBreadcrumb)
            return event
        }
    }
}

private func redactDiagnostic(_ text: String) -> String {
    DiagnosticRedactionKt.redactDiagnosticText(text: text)
}

private func redactBreadcrumb(_ breadcrumb: Breadcrumb) {
    breadcrumb.message = breadcrumb.message.map(redactDiagnostic)
    breadcrumb.data = breadcrumb.data?
        .filter { $0.key != "http.query" && $0.key != "http.fragment" }
        .mapValues(redactDiagnosticValue)
}

private func redactDiagnosticValue(_ value: Any) -> Any {
    (value as? String).map(redactDiagnostic) ?? value
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

// MARK: - Apple Shortcuts / Siri

@available(iOS 16.0, *)
struct StormifyResumeIntent: AppIntent {
    static let title: LocalizedStringResource = "Hervat muziek"
    static let description = IntentDescription("Hervat het afspelen in Stormify.")
    static let openAppWhenRun = true

    func perform() async throws -> some IntentResult {
        MainViewControllerKt.shortcutResume()
        return .result()
    }
}

@available(iOS 16.0, *)
struct StormifyPauseIntent: AppIntent {
    static let title: LocalizedStringResource = "Pauzeer muziek"
    static let description = IntentDescription("Pauzeert het afspelen in Stormify.")

    func perform() async throws -> some IntentResult {
        MainViewControllerKt.shortcutPause()
        return .result()
    }
}

@available(iOS 16.0, *)
struct StormifyPlayPauseIntent: AppIntent {
    static let title: LocalizedStringResource = "Afspelen of pauzeren"
    static let description = IntentDescription("Wisselt tussen afspelen en pauzeren in Stormify.")

    func perform() async throws -> some IntentResult {
        MainViewControllerKt.shortcutTogglePlayPause()
        return .result()
    }
}

@available(iOS 16.0, *)
struct StormifyNextIntent: AppIntent {
    static let title: LocalizedStringResource = "Volgende nummer"
    static let description = IntentDescription("Springt naar het volgende nummer in Stormify.")

    func perform() async throws -> some IntentResult {
        MainViewControllerKt.shortcutSkipNext()
        return .result()
    }
}

@available(iOS 16.0, *)
struct StormifyPreviousIntent: AppIntent {
    static let title: LocalizedStringResource = "Vorige nummer"
    static let description = IntentDescription("Springt naar het vorige nummer in Stormify.")

    func perform() async throws -> some IntentResult {
        MainViewControllerKt.shortcutSkipPrevious()
        return .result()
    }
}

@available(iOS 16.0, *)
struct StormifyPlaylistEntity: AppEntity, Identifiable {
    let id: String
    let name: String

    static var typeDisplayRepresentation: TypeDisplayRepresentation = "Afspeellijst"
    static var defaultQuery = StormifyPlaylistQuery()

    var displayRepresentation: DisplayRepresentation {
        DisplayRepresentation(title: "\(name)")
    }
}

@available(iOS 16.0, *)
struct StormifyPlaylistQuery: EntityQuery {
    func entities(for identifiers: [String]) async throws -> [StormifyPlaylistEntity] {
        try await allPlaylists().filter { identifiers.contains($0.id) }
    }

    func suggestedEntities() async throws -> [StormifyPlaylistEntity] {
        try await allPlaylists()
    }

    private func allPlaylists() async throws -> [StormifyPlaylistEntity] {
        let list = try await MainViewControllerKt.shortcutListPlaylists()
        return list.map { StormifyPlaylistEntity(id: $0.id, name: $0.name) }
    }
}

@available(iOS 16.0, *)
struct StormifyPlayPlaylistIntent: AppIntent {
    static let title: LocalizedStringResource = "Speel afspeellijst"
    static let description = IntentDescription("Start een gekozen afspeellijst in Stormify.")
    static let openAppWhenRun = true

    @Parameter(title: "Afspeellijst")
    var playlist: StormifyPlaylistEntity

    func perform() async throws -> some IntentResult {
        MainViewControllerKt.shortcutPlayPlaylist(id: playlist.id)
        return .result()
    }
}

@available(iOS 16.0, *)
struct StormifyShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: StormifyResumeIntent(),
            phrases: ["Hervat muziek in \(.applicationName)", "Speel \(.applicationName)"],
            shortTitle: "Hervat muziek",
            systemImageName: "play.fill"
        )
        AppShortcut(
            intent: StormifyPauseIntent(),
            phrases: ["Pauzeer \(.applicationName)"],
            shortTitle: "Pauzeer muziek",
            systemImageName: "pause.fill"
        )
        AppShortcut(
            intent: StormifyPlayPauseIntent(),
            phrases: ["Afspelen of pauzeren in \(.applicationName)"],
            shortTitle: "Afspelen/pauzeren",
            systemImageName: "playpause.fill"
        )
        AppShortcut(
            intent: StormifyNextIntent(),
            phrases: ["Volgende nummer in \(.applicationName)"],
            shortTitle: "Volgende nummer",
            systemImageName: "forward.fill"
        )
        AppShortcut(
            intent: StormifyPreviousIntent(),
            phrases: ["Vorige nummer in \(.applicationName)"],
            shortTitle: "Vorige nummer",
            systemImageName: "backward.fill"
        )
        AppShortcut(
            intent: StormifyPlayPlaylistIntent(),
            phrases: ["Speel een afspeellijst in \(.applicationName)"],
            shortTitle: "Speel afspeellijst",
            systemImageName: "music.note.list"
        )
    }
}
