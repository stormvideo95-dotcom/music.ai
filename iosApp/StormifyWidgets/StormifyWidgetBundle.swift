import AppIntents
import SwiftUI
import UIKit
import WidgetKit

private let stormifyAppGroup = "group.com.metrolist.MetrolistApp"
private let stormifyAccent = Color(red: 1.0, green: 0.216, blue: 0.372)

struct StormifyEntry: TimelineEntry {
    let date: Date
}

struct StormifyProvider: TimelineProvider {
    func placeholder(in context: Context) -> StormifyEntry {
        StormifyEntry(date: Date())
    }

    func getSnapshot(in context: Context, completion: @escaping (StormifyEntry) -> Void) {
        completion(StormifyEntry(date: Date()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<StormifyEntry>) -> Void) {
        completion(Timeline(entries: [StormifyEntry(date: Date())], policy: .never))
    }
}

private func actionURL(_ action: String) -> URL {
    URL(string: "stormify://action/\(action)")!
}

struct StormifyControlsView: View {
    var body: some View {
        VStack(spacing: 10) {
            Text("Stormify")
                .font(.caption)
                .foregroundStyle(.secondary)
            HStack(spacing: 22) {
                Link(destination: actionURL("previous")) {
                    Image(systemName: "backward.fill").font(.title2)
                }
                Link(destination: actionURL("playpause")) {
                    Image(systemName: "playpause.fill")
                        .font(.largeTitle)
                        .foregroundStyle(stormifyAccent)
                }
                Link(destination: actionURL("next")) {
                    Image(systemName: "forward.fill").font(.title2)
                }
            }
            .foregroundStyle(.primary)
        }
    }
}

struct StormifyControlsWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "StormifyControls", provider: StormifyProvider()) { _ in
            StormifyControlsView().containerBackground(.fill.tertiary, for: .widget)
        }
        .configurationDisplayName("Stormify-bediening")
        .description("Vorige, afspelen/pauze en volgende.")
        .supportedFamilies([.systemMedium])
    }
}

struct StormifyPlayView: View {
    var body: some View {
        Link(destination: actionURL("resume")) {
            VStack(spacing: 8) {
                Image(systemName: "play.fill")
                    .font(.system(size: 40))
                    .foregroundStyle(stormifyAccent)
                Text("Afspelen")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }
}

struct StormifyPlayWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "StormifyPlay", provider: StormifyProvider()) { _ in
            StormifyPlayView().containerBackground(.fill.tertiary, for: .widget)
        }
        .configurationDisplayName("Stormify afspelen")
        .description("Hervat je muziek met één tik.")
        .supportedFamilies([.systemSmall])
    }
}

struct StormifyRecapView: View {
    var body: some View {
        Link(destination: URL(string: "stormify://recap")!) {
            VStack(spacing: 8) {
                Image(systemName: "chart.bar.fill")
                    .font(.system(size: 36))
                    .foregroundStyle(stormifyAccent)
                Text("Recap")
                    .font(.headline)
                Text("Je jaar in muziek")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }
}

struct StormifyRecapWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "StormifyRecap", provider: StormifyProvider()) { _ in
            StormifyRecapView().containerBackground(.fill.tertiary, for: .widget)
        }
        .configurationDisplayName("Stormify Recap")
        .description("Open je persoonlijke recap.")
        .supportedFamilies([.systemSmall])
    }
}

struct StormifyPlaylistEntity: AppEntity, Identifiable {
    let id: String
    let name: String

    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Afspeellijst"
    static let defaultQuery = StormifyPlaylistWidgetQuery()

    var displayRepresentation: DisplayRepresentation {
        DisplayRepresentation(title: "\(name)")
    }
}

struct StormifyPlaylistWidgetQuery: EntityQuery {
    func entities(for identifiers: [String]) async throws -> [StormifyPlaylistEntity] {
        allPlaylists().filter { identifiers.contains($0.id) }
    }

    func suggestedEntities() async throws -> [StormifyPlaylistEntity] {
        allPlaylists()
    }

    private func allPlaylists() -> [StormifyPlaylistEntity] {
        guard let defaults = UserDefaults(suiteName: stormifyAppGroup),
              let stored = defaults.array(forKey: "stormify_playlists") as? [[String: String]]
        else { return [] }
        return stored.compactMap { item in
            guard let id = item["id"], let name = item["name"] else { return nil }
            return StormifyPlaylistEntity(id: id, name: name)
        }
    }
}

struct SelectPlaylistIntent: WidgetConfigurationIntent {
    static let title: LocalizedStringResource = "Kies afspeellijst"
    static let description = IntentDescription("Kies welke afspeellijst de widget toont.")

    @Parameter(title: "Afspeellijst")
    var playlist: StormifyPlaylistEntity?
}

struct StormifyPlaylistEntry: TimelineEntry {
    let date: Date
    let playlist: StormifyPlaylistEntity?
    let artwork: Data?
}

struct StormifyPlaylistProvider: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> StormifyPlaylistEntry {
        StormifyPlaylistEntry(date: Date(), playlist: nil, artwork: nil)
    }

    func snapshot(for configuration: SelectPlaylistIntent, in context: Context) async -> StormifyPlaylistEntry {
        makeEntry(configuration)
    }

    func timeline(for configuration: SelectPlaylistIntent, in context: Context) async -> Timeline<StormifyPlaylistEntry> {
        Timeline(entries: [makeEntry(configuration)], policy: .never)
    }

    private func makeEntry(_ configuration: SelectPlaylistIntent) -> StormifyPlaylistEntry {
        var artwork: Data?
        if let id = configuration.playlist?.id,
           let dir = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: stormifyAppGroup) {
            artwork = try? Data(contentsOf: dir.appendingPathComponent("art_\(id).jpg"))
        }
        return StormifyPlaylistEntry(date: Date(), playlist: configuration.playlist, artwork: artwork)
    }
}

struct StormifyPlaylistView: View {
    let entry: StormifyPlaylistEntry

    var body: some View {
        if let playlist = entry.playlist {
            VStack(spacing: 8) {
                if let data = entry.artwork, let image = UIImage(data: data) {
                    Image(uiImage: image)
                        .resizable()
                        .aspectRatio(contentMode: .fill)
                        .frame(width: 64, height: 64)
                        .clipShape(RoundedRectangle(cornerRadius: 10))
                } else {
                    Image(systemName: "music.note.list")
                        .font(.system(size: 40))
                        .foregroundStyle(stormifyAccent)
                }
                Text(playlist.name)
                    .font(.caption)
                    .fontWeight(.medium)
                    .lineLimit(2)
                    .multilineTextAlignment(.center)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .widgetURL(URL(string: "stormify://playlist/\(playlist.id)"))
        } else {
            VStack(spacing: 8) {
                Image(systemName: "music.note.list")
                    .font(.system(size: 36))
                    .foregroundStyle(stormifyAccent)
                Text("Kies een afspeellijst")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }
}

struct StormifyPlaylistWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "StormifyPlaylist", intent: SelectPlaylistIntent.self, provider: StormifyPlaylistProvider()) { entry in
            StormifyPlaylistView(entry: entry).containerBackground(.fill.tertiary, for: .widget)
        }
        .configurationDisplayName("Stormify afspeellijst")
        .description("Kies een afspeellijst; tik om af te spelen.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

@main
struct StormifyWidgetBundle: WidgetBundle {
    var body: some Widget {
        StormifyControlsWidget()
        StormifyPlayWidget()
        StormifyRecapWidget()
        StormifyPlaylistWidget()
    }
}
