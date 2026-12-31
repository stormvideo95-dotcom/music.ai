import SwiftUI
import WidgetKit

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

@main
struct StormifyWidgetBundle: WidgetBundle {
    var body: some Widget {
        StormifyControlsWidget()
        StormifyPlayWidget()
        StormifyRecapWidget()
    }
}
