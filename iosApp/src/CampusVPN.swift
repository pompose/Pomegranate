import Foundation
#if os(macOS)
protocol CampusTunnelHost: AnyObject {}
#else
import KotlinModules
#endif
import NetworkExtension

// The app owns only its own profile. Passwords never enter providerConfiguration or preferences.
final class CampusVPN: NSObject, CampusTunnelHost {
    #if os(macOS)
    private let identifier = macTunnelIdentifier
    private let shared = macTunnelGroup.flatMap { UserDefaults(suiteName: $0) }
    #else
    private let identifier = "com.chow.pomegranate.CampusTunnel"
    private let shared = UserDefaults(suiteName: "group.com.chow.pomegranate")
    #endif
    private var manager: NETunnelProviderManager?
    private var attempt: UUID?
    private var preparing = false
    private var connected = false
    private var stopping = false
    private var observedActiveSession = false

    func requestTraffic() {
        guard let session = manager?.connection as? NETunnelProviderSession, session.status == .connected else { return }
        let id = attempt
        try? session.sendProviderMessage(Data("traffic".utf8)) { [weak self] response in
            guard let data = response, data.count == 16 else { return }
            DispatchQueue.main.async {
                guard let self, self.attempt == id, session === self.manager?.connection,
                      session.status == .connected else { return }
                data.withUnsafeBytes { bytes in
                    AppleCampusVpn.shared.traffic(
                        millis: Int64(ProcessInfo.processInfo.systemUptime * 1000),
                        sent: bytes.loadUnaligned(as: Int64.self),
                        received: bytes.loadUnaligned(fromByteOffset: 8, as: Int64.self))
                }
            }
        }
    }

    private var recording: Int32 = 0

    func setRecording(generation: Int32) {
        recording = generation
        guard let session = manager?.connection as? NETunnelProviderSession, session.status == .connected else { return }
        let message = withUnsafeBytes(of: generation) { Data($0) }
        try? session.sendProviderMessage(message) { _ in }
    }

    func requestRecords() {
        let generation = recording
        guard generation > 0 else { return }
        guard let session = manager?.connection as? NETunnelProviderSession, session.status == .connected else { return }
        let id = attempt
        let message = withUnsafeBytes(of: -generation) { Data($0) }
        try? session.sendProviderMessage(message) { [weak self] response in
            guard let data = response, !data.isEmpty, data.count <= 96 * 32, data.count % 32 == 0 else { return }
            let snapshot = data.withUnsafeBytes { bytes in
                stride(from: 0, to: bytes.count, by: 8).map {
                    String(bytes.loadUnaligned(fromByteOffset: $0, as: Int64.self))
                }.joined(separator: ",")
            }
            DispatchQueue.main.async {
                guard let self, self.attempt == id, session === self.manager?.connection,
                      session.status == .connected else { return }
                AppleCampusVpn.shared.records(generation: generation, snapshot: snapshot)
            }
        }
    }

    override init() {
        super.init()
        NotificationCenter.default.addObserver(self, selector: #selector(changed),
            name: .NEVPNStatusDidChange, object: nil)
        NETunnelProviderManager.loadAllFromPreferences { [weak self] entries, _ in
            guard let self, self.attempt == nil, self.manager == nil,
                  let existing = self.find(entries) else { return }
            self.manager = existing
            self.refresh()
        }
    }

    private func find(_ entries: [NETunnelProviderManager]?) -> NETunnelProviderManager? {
        entries?.first { ($0.protocolConfiguration as? NETunnelProviderProtocol)?.providerBundleIdentifier == identifier }
    }

    private func publish(_ state: String) {
        let config = manager?.protocolConfiguration as? NETunnelProviderProtocol
        let port = (config?.providerConfiguration?["port"] as? NSNumber)?.int32Value ?? 443
        AppleCampusVpn.shared.update(state: state, name: manager?.localizedDescription,
                                     server: config?.serverAddress, port: port)
    }

    private func finish(_ state: String) {
        observedActiveSession = false
        preparing = false
        connected = false
        stopping = false
        attempt = nil
        publish(state)
    }

    @objc private func changed(_ notification: Notification) {
        guard let session = notification.object as? NETunnelProviderSession, session === manager?.connection else { return }
        refresh()
    }

    private func refresh() {
        guard !preparing, let connection = manager?.connection else { return }
        switch connection.status {
        case .connecting, .reasserting:
            observedActiveSession = true
            publish(stopping ? "Stopping" : "Connecting")
        case .connected:
            connected = true
            publish(stopping ? "Stopping" : "Online")
        case .disconnecting:
            observedActiveSession = true
            publish("Stopping")
        case .invalid, .disconnected:
            guard attempt != nil || connected || stopping || observedActiveSession else { return }
            if attempt == nil && !connected { return finish("Idle") }
            var reason = connected ? "Lost" : "InitError"
            if let id = attempt?.uuidString, let failure = shared?.dictionary(forKey: "vpn.failure"),
               failure["id"] as? String == id, let code = failure["error"] as? String {
                reason = code
            }
            finish(stopping ? "Idle" : reason)
        @unknown default: finish("InitError")
        }
    }

    func connect(name: String, host: String, port: Int32, account: String, password: String, routes: String) {
        guard attempt == nil, !connected else { return }
        let id = UUID()
        attempt = id
        preparing = true
        NETunnelProviderManager.loadAllFromPreferences { [self] entries, error in
            guard attempt == id else { return }
            guard error == nil else { return finish("InitError") }
            let profile = find(entries) ?? NETunnelProviderManager()
            manager = profile
            guard [.invalid, .disconnected].contains(profile.connection.status) else {
                preparing = false
                refresh()
                return
            }
            let config = NETunnelProviderProtocol()
            config.providerBundleIdentifier = identifier
            config.serverAddress = host
            config.providerConfiguration = ["port": NSNumber(value: port)]
            config.disconnectOnSleep = false
            profile.localizedDescription = name
            profile.protocolConfiguration = config
            profile.isEnabled = true
            profile.saveToPreferences { [self] error in
                guard attempt == id else { return }
                guard error == nil else { return finish("Denied") }
                profile.loadFromPreferences { [self] error in
                    guard attempt == id else { return }
                    guard error == nil, let session = profile.connection as? NETunnelProviderSession,
                          let loaded = profile.protocolConfiguration as? NETunnelProviderProtocol,
                          loaded.providerBundleIdentifier == identifier, loaded.serverAddress == host,
                          (loaded.providerConfiguration?["port"] as? NSNumber)?.int32Value == port
                    else { return finish("InitError") }
                    do {
                        try session.startTunnel(options: [
                            "id": id.uuidString as NSString, "account": account as NSString,
                            "password": password as NSString, "host": host as NSString, "port": NSNumber(value: port),
                            "routes": routes as NSString, "recording": NSNumber(value: recording)
                        ])
                        preparing = false
                        if session.status == .connected { refresh() }
                        DispatchQueue.main.asyncAfter(deadline: .now() + 40) { [weak self] in
                            guard let self, self.attempt == id, !self.connected else { return }
                            session.stopTunnel()
                            self.finish("Timeout")
                        }
                    } catch { finish("InitError") }
                }
            }
        }
    }

    func disconnect() {
        guard !preparing, let session = manager?.connection,
              ![.invalid, .disconnected].contains(session.status) else { return finish("Idle") }
        stopping = true
        publish("Stopping")
        session.stopVPNTunnel()
    }
}
