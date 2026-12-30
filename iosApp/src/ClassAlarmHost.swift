import AlarmKit
import CryptoKit
import KotlinModules
import SwiftUI
import UserNotifications

@available(iOS 26.0, *)
private struct ClassMetadata: AlarmMetadata {}

@available(iOS 26.0, *)
final class ClassAlarmHost: NSObject, AppleClassAlarmHost {
    private let manager = AlarmManager.shared

    func authorized() -> Bool {
        manager.authorizationState == .authorized
    }

    func canRequest() -> Bool {
        manager.authorizationState == .notDetermined
    }

    func requestAccess(done: @escaping () -> Void) {
        Task { @MainActor in
            if manager.authorizationState == .notDetermined {
                _ = try? await manager.requestAuthorization()
            }
            done()
        }
    }

    func openSettings() {
        if let url = URL(string: UIApplication.openSettingsURLString) {
            UIApplication.shared.open(url)
        }
    }

    // The prefix scopes cleanup to this feature. Changing account, time or classroom
    // produces a new ID, without storing a second copy of the timetable in preferences.
    private func alarmID(for item: AppleClassAlarm) -> UUID {
        let bytes = Array(SHA256.hash(data: Data("\(item.key)\n\(item.title)".utf8)))
        return UUID(uuid: (0x50, 0x4f, 0x4d, 0x43, bytes[0], bytes[1], bytes[2], bytes[3],
                           bytes[4], bytes[5], bytes[6], bytes[7], bytes[8], bytes[9], bytes[10], bytes[11]))
    }

    // The Kotlin scheduler serializes calls and waits for this callback even on cancellation.
    func reconcile(alarms: [AppleClassAlarm], stopLabel: String, skipLabel: String,
                   result: @escaping ([String], KotlinBoolean) -> Void) {
        Task {
            var armed = [String]()
            var success = true
            defer { result(armed, KotlinBoolean(bool: success)) }
            guard manager.authorizationState != .notDetermined else { return }
            let active: Set<UUID>
            do {
                active = Set(try manager.alarms.map(\.id).filter { $0.uuidString.hasPrefix("504F4D43") })
            } catch {
                success = !authorized()
                return
            }
            let wanted = Set(alarms.map(alarmID))
            for id in active.subtracting(wanted) {
                do { try manager.cancel(id: id) } catch { success = false }
            }
            guard !alarms.isEmpty, authorized() else { return }
            let center = UNUserNotificationCenter.current()
            var categories = await center.notificationCategories().filter { $0.identifier != "class.upcoming" }
            let skip = UNNotificationAction(identifier: "class.skip", title: skipLabel)
            categories.insert(UNNotificationCategory(identifier: "class.upcoming", actions: [skip],
                                                       intentIdentifiers: [], options: []))
            center.setNotificationCategories(categories)
            for item in alarms {
                let id = alarmID(for: item)
                if !active.contains(id) {
                    let date = Date(timeIntervalSince1970: Double(item.fire) / 1000)
                    guard date > Date() else { continue }
                    do {
                        let attributes = AlarmAttributes<ClassMetadata>(
                            presentation: AlarmPresentation(alert: alert(item.title, stopLabel)),
                            metadata: ClassMetadata(), tintColor: Color(red: 0.75, green: 0.8, blue: 1)
                        )
                        _ = try await manager.schedule(id: id, configuration: .alarm(
                            schedule: .fixed(date), attributes: attributes
                        ))
                    } catch {
                        success = false
                        continue
                    }
                }
                armed.append(item.key)
            }
        }
    }

    private func alert(_ title: String, _ stop: String) -> AlarmPresentation.Alert {
        if #available(iOS 26.1, *) {
            return .init(title: "\(title)")
        } else {
            let button = AlarmButton(text: "\(stop)", textColor: .white, systemImageName: "stop.fill")
            return .init(title: "\(title)", stopButton: button)
        }
    }
}
