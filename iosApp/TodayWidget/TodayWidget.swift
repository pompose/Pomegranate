import SwiftUI
import WidgetKit

private struct Lesson: Decodable {
    let start, end, name, room: String
}

private struct Day: Decodable {
    let date, label, week: String
    let lessons: [Lesson]
    var notice: String? = nil

    func conflictSpan(at time: String, index: Int) -> Int {
        guard lessons.indices.contains(index) else { return 0 }
        let at = max(time, lessons[index].start)
        guard let last = lessons.lastIndex(where: { $0.start <= at && at < $0.end }), last > index else { return 0 }
        return last - index + 1
    }
}

private struct Schedule: Decodable {
    let title, live, next, done, empty, free, unavailable: String
    let days: [Day]
    var conflict: String? = nil
    var theme: TodayTheme? = nil

    static func load() -> Schedule? {
        guard let json = UserDefaults(suiteName: "group.com.chow.pomegranate")?.string(forKey: "today.v1")
        else { return nil }
        return try? JSONDecoder().decode(Self.self, from: Data(json.utf8))
    }
}

private let campus: Calendar = {
    var calendar = Calendar(identifier: .gregorian)
    calendar.timeZone = TimeZone(identifier: "Asia/Shanghai")!
    return calendar
}()

private func clock(_ date: Date) -> String {
    String(format: "%02d:%02d", campus.component(.hour, from: date), campus.component(.minute, from: date))
}

private func instant(_ time: String, on date: Date) -> Date {
    let parts = time.split(separator: ":").compactMap { Int($0) }
    return campus.date(bySettingHour: parts.first ?? 0, minute: parts.last ?? 0, second: 0, of: date) ?? date
}

private struct Entry: TimelineEntry {
    let date: Date
    let schedule: Schedule?
    let day: Day?
    let preview: Bool

    init(_ date: Date, _ schedule: Schedule?, preview: Bool = false) {
        self.preview = preview
        self.date = date
        self.schedule = schedule
        let key = String(format: "%04d-%02d-%02d", campus.component(.year, from: date),
                         campus.component(.month, from: date), campus.component(.day, from: date))
        day = schedule?.days.first { $0.date == key }
    }
}

private struct Provider: TimelineProvider {
    func placeholder(in context: Context) -> Entry {
        let date = Date(timeIntervalSince1970: 1792550100)
        let day = Day(date: "2026-10-21", label: "10月21日 周三", week: "第 8 周", lessons: [
            Lesson(start: "08:00", end: "09:40", name: "大学英语", room: "北四 206"),
            Lesson(start: "10:00", end: "11:40", name: "数据结构", room: "一教 409"),
            Lesson(start: "14:10", end: "15:50", name: "计算机网络", room: "北三 503"),
            Lesson(start: "16:10", end: "17:50", name: "经济学导论", room: "北二 402")
        ])
        return Entry(date, Schedule(title: "今日课表", live: "上课中", next: "下一节", done: "今天的课上完了",
                                    empty: "今天没有课", free: "享受自由时间吧", unavailable: "", days: [day]), preview: true)
    }

    func getSnapshot(in context: Context, completion: @escaping (Entry) -> Void) {
        completion(context.isPreview ? placeholder(in: context) : Entry(Date(), Schedule.load()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<Entry>) -> Void) {
        let data = Schedule.load()
        let now = Date()
        let today = campus.startOfDay(for: now)
        var dates: Set<Date> = [now]
        // Include tomorrow in case WidgetKit defers the midnight reload.
        let tomorrow = campus.date(byAdding: .day, value: 1, to: today)!
        for date in [today, tomorrow] {
            dates.insert(date)
            for lesson in Entry(date, data).day?.lessons ?? [] {
                dates.insert(instant(lesson.start, on: date))
                dates.insert(instant(lesson.end, on: date))
            }
        }
        let entries = dates.filter { $0 >= now }.sorted().map { Entry($0, data) }
        // Never leave the last course of tomorrow as the final entry indefinitely.
        let cutoff = campus.date(byAdding: .day, value: 1, to: tomorrow)!
        completion(Timeline(entries: entries + [Entry(cutoff, nil)], policy: .after(tomorrow)))
    }
}

// ARGB values are exported by the app for both system appearances.
private struct TodayTheme: Decodable {
    let light, dark: TodayPalette
    let forceDark: Bool?
}

private struct TodayPalette: Decodable {
    let surface, text, secondary, quiet, accent, highlight, divider, stripeA, stripeB: Int
}

private struct TodayColors {
    let palette: TodayPalette?
    private func color(_ value: Int?, fallback: Color) -> Color {
        guard let value else { return fallback }
        return Color(red: Double((value >> 16) & 255) / 255, green: Double((value >> 8) & 255) / 255,
                     blue: Double(value & 255) / 255)
    }

    var surface: Color { color(palette?.surface, fallback: Color(uiColor: .systemBackground)) }
    var text: Color { color(palette?.text, fallback: .primary) }
    var secondary: Color { color(palette?.secondary, fallback: .secondary) }
    var quiet: Color { color(palette?.quiet, fallback: .secondary) }
    var accent: Color { color(palette?.accent, fallback: .accentColor) }
    var highlight: Color { color(palette?.highlight, fallback: Color.accentColor.opacity(0.14)) }
    var divider: Color { color(palette?.divider, fallback: Color(uiColor: .separator)) }
    func stripe(_ index: Int) -> Color {
        color(index.isMultiple(of: 2) ? palette?.stripeA : palette?.stripeB, fallback: .accentColor)
    }
}

private struct TodayView: View {
    @Environment(\.widgetFamily) private var family
    @Environment(\.colorScheme) private var scheme
    let entry: Entry
    private var colors: TodayColors {
        let theme = entry.schedule?.theme
        let dark = theme?.forceDark ?? (scheme == .dark)
        return TodayColors(palette: dark ? theme?.dark : theme?.light)
    }
    private var logo: some View {
        let path = Bundle.main.path(forResource: "ic_logo", ofType: "png")
        let image = path.flatMap { UIImage(contentsOfFile: $0) } ?? UIImage()
        return Image(uiImage: image).resizable().scaledToFit().accessibilityHidden(true)
    }

    var body: some View {
        if #available(iOS 17.0, *) {
            content.foregroundStyle(colors.text).containerBackground(for: .widget) { colors.surface }
        } else {
            content.foregroundStyle(colors.text).padding(14).background(colors.surface)
        }
    }

    @ViewBuilder private var content: some View {
        if let data = entry.schedule, let day = entry.day {
            let time = clock(entry.date)
            let index = day.lessons.firstIndex { $0.end > time } ?? day.lessons.count
            let conflictSpan = day.conflictSpan(at: time, index: index)
            let conflict = conflictSpan > 0
            let warning = conflict ? (data.conflict ?? "时间冲突") : day.notice
            if family == .systemSmall {
                if day.lessons.isEmpty {
                    message(data.empty, detail: day.label)
                } else if index < day.lessons.count {
                    small(day.lessons[index], day: day, data: data, time: time, conflict: conflict)
                } else {
                    message(data.done, detail: day.label)
                }
            } else {
                VStack(spacing: 4) {
                    HStack(spacing: 5) {
                        logo.frame(width: 24, height: 24)
                        Text(day.lessons.isEmpty ? data.title : (warning ?? data.title)).font(.system(size: 16, weight: .bold))
                        Spacer(minLength: 2)
                        Text(day.label + " · " + day.week).font(.system(size: 12)).foregroundStyle(colors.secondary)
                    }.lineLimit(1).minimumScaleFactor(0.8)
                    if day.lessons.isEmpty {
                        message(data.empty, detail: data.free)
                    } else {
                        list(day, data: data, index: index, time: time, conflictSpan: conflictSpan)
                    }
                }
            }
        } else {
            message(entry.schedule?.title ?? "今日课表", detail: entry.schedule?.unavailable ?? "打开小石榴同步课表")
        }
    }

    private func message(_ text: String, detail: String) -> some View {
        VStack(spacing: 5) {
            logo.frame(height: 50)
            Text(text).font(.headline).minimumScaleFactor(0.8)
            if !detail.isEmpty { Text(detail).font(.caption).foregroundStyle(colors.secondary) }
        }.multilineTextAlignment(.center).frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func small(_ course: Lesson, day: Day, data: Schedule, time: String, conflict: Bool) -> some View {
        let live = course.start <= time
        return VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(conflict ? (data.conflict ?? "时间冲突") : (live ? data.live : data.next)).foregroundStyle(colors.accent).bold()
                Spacer()
                Text(day.notice ?? String(day.date.suffix(5)).replacingOccurrences(of: "-", with: "/"))
                    .foregroundStyle(colors.secondary)
            }.font(.caption)
            Spacer(minLength: 2)
            Text(course.name).font(.headline).lineLimit(2)
            if !course.room.isEmpty {
                Label(course.room, systemImage: "mappin").font(.caption).foregroundStyle(colors.secondary)
                    .truncationMode(.middle)
            }
            Spacer(minLength: 2)
            Text(course.start + " – " + course.end).font(.subheadline.bold()).monospacedDigit()
            if live {
                let start = instant(course.start, on: entry.date)
                let end = instant(course.end, on: entry.date)
                if entry.preview {
                    ProgressView(value: entry.date.timeIntervalSince(start), total: end.timeIntervalSince(start)).tint(colors.accent)
                } else {
                    ProgressView(timerInterval: start...end, countsDown: false) {
                        EmptyView()
                    } currentValueLabel: { EmptyView() }.tint(colors.accent)
                }
            }
        }.minimumScaleFactor(0.8).lineLimit(1).privacySensitive()
    }

    private func list(_ day: Day, data: Schedule, index: Int, time: String, conflictSpan: Int) -> some View {
        GeometryReader { geometry in
            let height = geometry.size.height
            let compact = family == .systemMedium || height < CGFloat(min(day.lessons.count, 8)) * 48
            let limit = max(1, min(family == .systemMedium ? 4 : 8, Int(height / (compact ? 23 : 48))))
            let start = min(index, max(0, day.lessons.count - limit))
            VStack(spacing: 2) {
                ForEach(start..<min(start + limit, day.lessons.count), id: \.self) { i in
                    row(day.lessons[i], position: i, focused: conflictSpan == 0 && i == index,
                        compact: compact, data: data, time: time)
                }
                Spacer(minLength: 0)
            }
            .lineLimit(1).minimumScaleFactor(0.8)
        }
    }

    private func row(_ lesson: Lesson, position: Int, focused: Bool, compact: Bool,
                     data: Schedule, time: String) -> some View {
        let past = lesson.end <= time
        let primary = past ? colors.quiet : focused ? colors.accent : colors.text
        let detail = past || focused ? primary : colors.secondary
        let stripe = past ? colors.divider : focused ? colors.accent : colors.stripe(position)
        return HStack(spacing: compact ? 8 : 10) {
            VStack(spacing: 3) {
                Text(lesson.start).font(.system(size: compact ? 14 : 15, weight: .semibold))
                if !compact { Text(lesson.end).font(.system(size: 12)).foregroundStyle(detail) }
            }.monospacedDigit().layoutPriority(1)
            Capsule().fill(stripe).frame(width: 4, height: compact ? 16 : 36)
            VStack(alignment: .leading, spacing: 3) {
                Text(lesson.name).font(.system(size: compact ? 14 : 15, weight: .semibold))
                if !compact && !lesson.room.isEmpty {
                    HStack(spacing: 3) {
                        Image(systemName: "mappin")
                        Text(lesson.room).truncationMode(.middle)
                    }.font(.system(size: 13)).foregroundStyle(detail)
                }
            }
            Spacer(minLength: 0)
            if compact {
                Text(lesson.room).font(.system(size: 13)).foregroundStyle(detail).truncationMode(.middle)
            } else if focused {
                Text(lesson.start <= time ? data.live : data.next)
                    .font(.system(size: 12, weight: .medium)).padding(.horizontal, 9).padding(.vertical, 4)
                    .background(colors.surface, in: Capsule()).layoutPriority(1)
            } else if past {
                Image(systemName: "checkmark").font(.system(size: 13))
            }
        }
        .foregroundStyle(primary).padding(.horizontal, compact ? 8 : 10)
        .frame(maxWidth: .infinity, maxHeight: compact ? 32 : 68)
        .background(focused ? colors.highlight : .clear, in: RoundedRectangle(cornerRadius: compact ? 9 : 12))
        .privacySensitive()
    }
}

@main
struct TodayWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "TodayTimetable", provider: Provider()) { TodayView(entry: $0).widgetURL(URL(string: "pomegranate://today")) }
            .configurationDisplayName("今日课表")
            .description("查看今天的课程、上课时间和教室。")
            .supportedFamilies([.systemSmall, .systemMedium, .systemLarge, .systemExtraLarge])
    }
}
