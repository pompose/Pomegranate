import Foundation
import NetworkExtension
import SystemExtensions

let macTunnelIdentifier = "com.chow.pomegranate.MacCampusTunnel"
private let extensionURL = Bundle.main.bundleURL
    .appendingPathComponent("Contents/Library/SystemExtensions/\(macTunnelIdentifier).systemextension")
let macTunnelGroup = Bundle(url: extensionURL)?.object(forInfoDictionaryKey: "CampusVPNGroup") as? String

// JVM callbacks carry only status, non-secret site details and counters. Keep the same
// NETunnelProviderManager implementation and ephemeral start options as on iOS.
public typealias VpnEvent = @convention(c) (UnsafePointer<CChar>, UnsafePointer<CChar>?, UnsafePointer<CChar>?,
                                     Int32, Int64, Int64, Int64) -> Void

final class AppleCampusVpn: NSObject, OSSystemExtensionRequestDelegate {
    static let shared = AppleCampusVpn()
    private lazy var host = CampusVPN()
    private var event: VpnEvent?
    private var activation: OSSystemExtensionRequest?
    private var pending: (() -> Void)?
    private var timer: Timer?

    func install(_ callback: @escaping VpnEvent) {
        event = callback
        _ = host
    }

    func traffic(millis: Int64, sent: Int64, received: Int64) {
        event?("traffic", nil, nil, 0, millis, sent, received)
    }

    func records(generation: Int32, snapshot: String) {
        event?("records", snapshot, nil, generation, 0, 0, 0)
    }

    func update(state: String, name: String? = nil, server: String? = nil, port: Int32 = 0) {
        if state == "Online" {
            if timer == nil {
                host.requestTraffic()
                timer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in
                    self?.host.requestTraffic()
                }
            }
        } else {
            timer?.invalidate()
            timer = nil
        }
        event?(state, name, server, port, 0, 0, 0)
    }

    func start(_ name: String, _ hostName: String, _ port: Int32, _ user: String, _ password: String, _ routes: String) {
        guard activation == nil else { return }
        let request = OSSystemExtensionRequest.activationRequest(forExtensionWithIdentifier: macTunnelIdentifier, queue: .main)
        request.delegate = self
        activation = request
        pending = { [weak self] in
            self?.host.connect(name: name, host: hostName, port: port, account: user, password: password, routes: routes)
        }
        OSSystemExtensionManager.shared.submitRequest(request)
    }

    func requestNeedsUserApproval(_ request: OSSystemExtensionRequest) {
        if activation === request { event?("approval", nil, nil, 0, 0, 0, 0) }
    }

    func request(_ request: OSSystemExtensionRequest, actionForReplacingExtension existing: OSSystemExtensionProperties,
                 withExtension ext: OSSystemExtensionProperties) -> OSSystemExtensionRequest.ReplacementAction {
        guard activation === request, existing.bundleVersion.compare(ext.bundleVersion, options: .numeric) != .orderedDescending
        else { return .cancel }
        return .replace
    }

    func request(_ request: OSSystemExtensionRequest, didFinishWithResult result: OSSystemExtensionRequest.Result) {
        guard activation === request else { return }
        activation = nil
        defer { pending = nil }
        if result == .completed { pending?() } else { update(state: "MacRestart") }
    }

    func request(_ request: OSSystemExtensionRequest, didFailWithError error: Error) {
        guard activation === request else { return }
        activation = nil
        pending = nil
        let error = error as NSError
        guard error.domain == OSSystemExtensionErrorDomain else { return update(state: "InitError") }
        switch error.code {
        case OSSystemExtensionError.unsupportedParentBundleLocation.rawValue: update(state: "MacLocation")
        case OSSystemExtensionError.requestCanceled.rawValue, OSSystemExtensionError.authorizationRequired.rawValue,
             OSSystemExtensionError.forbiddenBySystemPolicy.rawValue: update(state: "Denied")
        default: update(state: "DesktopPermission")
        }
    }

    func stop() {
        // A late system approval must never start an already cancelled connection.
        if activation != nil {
            activation = nil
            pending = nil
            update(state: "Idle")
        } else {
            host.disconnect()
        }
    }

    func record(_ generation: Int32) { host.setRecording(generation: generation) }
    func snapshot() { host.requestRecords() }
}

@_cdecl("pom_vpn_install")
public func install(_ callback: @escaping VpnEvent) {
    DispatchQueue.main.async { AppleCampusVpn.shared.install(callback) }
}

@_cdecl("pom_vpn_connect")
public func connectVPN(_ name: UnsafePointer<CChar>, _ host: UnsafePointer<CChar>, _ port: Int32,
                _ user: UnsafePointer<CChar>, _ password: UnsafePointer<CChar>, _ routes: UnsafePointer<CChar>) {
    let name = String(cString: name), host = String(cString: host), user = String(cString: user)
    let password = String(cString: password), routes = String(cString: routes)
    DispatchQueue.main.async { AppleCampusVpn.shared.start(name, host, port, user, password, routes) }
}

@_cdecl("pom_vpn_stop")
public func stopVPN() {
    DispatchQueue.main.async { AppleCampusVpn.shared.stop() }
}

@_cdecl("pom_vpn_record")
public func recordVPN(_ generation: Int32) {
    DispatchQueue.main.async { AppleCampusVpn.shared.record(generation) }
}

@_cdecl("pom_vpn_snapshot")
public func snapshotVPN() {
    DispatchQueue.main.async { AppleCampusVpn.shared.snapshot() }
}
