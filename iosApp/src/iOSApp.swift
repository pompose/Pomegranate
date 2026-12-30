import BackgroundTasks
import KotlinModules
import Network
import SwiftUI
import UserNotifications

@main
struct iOSApp: App {
    init() {
        AppleCampusVpn.shared.install(delegate: CampusVPN())
        if #available(iOS 26.0, *) {
            AppleClassAlarms.shared.install(delegate: ClassAlarmHost())
        }
        let host = ElectricityHost()
        AppleMeterRefresh.shared.install(delegate: host)
        BGTaskScheduler.shared.register(forTaskWithIdentifier: ElectricityHost.identifier, using: .main) { task in
            task.expirationHandler = { AppleMeterRefresh.shared.cancel() }
            AppleMeterRefresh.shared.start { success in
                task.setTaskCompleted(success: success.boolValue)
            }
        }
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}

private final class ElectricityHost: NSObject, AppleMeterHost, UNUserNotificationCenterDelegate {
    static let identifier = "com.chow.pomegranate.electricity"
    private let deferredRefresh = "electricity.deferredRefresh"
    private let scheduleLock = NSLock()

    override init() {
        super.init()
        UNUserNotificationCenter.current().delegate = self
        NotificationCenter.default.addObserver(self, selector: #selector(retryDeferredRefresh),
                                               name: UIApplication.didBecomeActiveNotification, object: nil)
    }

    func schedule(delayMillis: Int64) -> Bool {
        scheduleLock.withLock {
            if delayMillis < 0 {
                UserDefaults.standard.removeObject(forKey: deferredRefresh)
                BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: Self.identifier)
                return true
            }
            return submitRefresh(at: Date(timeIntervalSinceNow: Double(delayMillis) / 1000))
        }
    }

    func backgroundRefreshAvailable() -> Bool {
        #if targetEnvironment(simulator)
        return false
        #else
        return UIApplication.shared.backgroundRefreshStatus == .available
        #endif
    }

    @objc private func retryDeferredRefresh() {
        guard backgroundRefreshAvailable() else { return }
        DispatchQueue.global(qos: .utility).async { [self] in
            scheduleLock.withLock {
                if let date = UserDefaults.standard.object(forKey: deferredRefresh) as? Date {
                    _ = submitRefresh(at: date)
                }
            }
        }
    }

    private func submitRefresh(at date: Date) -> Bool {
        let request = BGAppRefreshTaskRequest(identifier: Self.identifier)
        request.earliestBeginDate = date
        do {
            try BGTaskScheduler.shared.submit(request)
            UserDefaults.standard.removeObject(forKey: deferredRefresh)
            return true
        } catch BGTaskScheduler.Error.unavailable {
            // 后台刷新被关闭或模拟器不支持时，保留订阅，前台仍可检查。
            UserDefaults.standard.set(date, forKey: deferredRefresh)
            return true
        } catch {
            return false
        }
    }

    func notificationsEnabled(result: @escaping (KotlinBoolean, KotlinBoolean) -> Void) {
        UNUserNotificationCenter.current().getNotificationSettings { settings in
            let enabled = settings.authorizationStatus == .authorized
            let denied = settings.authorizationStatus == .denied
            DispatchQueue.main.async { result(KotlinBoolean(bool: enabled), KotlinBoolean(bool: denied)) }
        }
    }

    func openNotificationSettings() {
        guard let url = URL(string: UIApplication.openNotificationSettingsURLString) else { return }
        UIApplication.shared.open(url) { opened in
            if !opened, let fallback = URL(string: UIApplication.openSettingsURLString) {
                UIApplication.shared.open(fallback)
            }
        }
    }

    func requestNotifications(result: @escaping (KotlinBoolean) -> Void) {
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { granted, _ in
            DispatchQueue.main.async { result(KotlinBoolean(bool: granted)) }
        }
    }

    func post(id: String, title: String, message: String, result: @escaping (KotlinBoolean) -> Void) {
        let center = UNUserNotificationCenter.current()
        center.getNotificationSettings { settings in
            guard settings.authorizationStatus == .authorized else {
                result(KotlinBoolean(bool: false))
                return
            }
            let content = UNMutableNotificationContent()
            content.title = title
            content.body = message
            content.sound = .default
            let request = UNNotificationRequest(identifier: "meter." + id, content: content, trigger: nil)
            center.add(request) { error in result(KotlinBoolean(bool: error == nil)) }
        }
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        let content = notification.request.content
        if content.interruptionLevel == .passive {
            completionHandler([.list])
        } else {
            completionHandler(content.sound == nil ? [.banner] : [.banner, .sound])
        }
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
                                withCompletionHandler completionHandler: @escaping () -> Void) {
        guard response.actionIdentifier == "class.skip" else {
            completionHandler()
            return
        }
        AppleClassAlarms.shared.skip(identifier: response.notification.request.identifier, done: completionHandler)
    }

    func connect(host: String, port: Int32) -> MeterMailConnection? {
        guard let endpoint = NWEndpoint.Port(rawValue: UInt16(port)) else { return nil }
        return MailSocket(host: host, port: endpoint)
    }
}

// Called only from the shared IO dispatcher. Network.framework validates the TLS peer.
private final class MailSocket: MeterMailConnection {
    private let connection: NWConnection
    private var buffer = Data()
    private let deadline = DispatchTime.now() + 18

    init(host: String, port: NWEndpoint.Port) {
        connection = NWConnection(host: NWEndpoint.Host(host), port: port, using: .tls)
        connection.start(queue: DispatchQueue(label: "com.chow.pomegranate.smtp"))
    }

    func readLine() -> String? {
        while buffer.count < 8192 {
            if let end = buffer.firstIndex(of: 10) {
                let line = String(decoding: buffer[..<end], as: UTF8.self)
                buffer.removeSubrange(...end)
                return line.trimmingCharacters(in: .newlines)
            }
            let signal = DispatchSemaphore(value: 0)
            var chunk: Data?
            connection.receive(minimumIncompleteLength: 1, maximumLength: 4096) { data, _, _, _ in
                chunk = data
                signal.signal()
            }
            guard signal.wait(timeout: deadline) == .success, let chunk, !chunk.isEmpty else { return nil }
            buffer.append(chunk)
        }
        return nil
    }

    func writeLine(line: String) -> Bool {
        let signal = DispatchSemaphore(value: 0)
        var sent = false
        connection.send(content: Data((line + "\r\n").utf8), completion: .contentProcessed { error in
            sent = error == nil
            signal.signal()
        })
        return signal.wait(timeout: deadline) == .success && sent
    }

    func close() {
        connection.cancel()
    }
}
