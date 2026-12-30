#import <NetworkExtension/NetworkExtension.h>
#import <Security/Security.h>
#import <arpa/inet.h>
#import <fcntl.h>
#import <unistd.h>
#include "../../build-plugins/campus-vpn/tunnel-result.h"
#import <string.h>
#import <sys/uio.h>
#import <openconnect.h>
#include "../../build-plugins/campus-vpn/flows.h"

typedef void (^StartCompletion)(NSError *);

// OpenConnect owns the protocol state on one worker. packetFlow owns the system
// interface. A datagram socketpair preserves packet boundaries between them.
@interface CampusPacketTunnel : NEPacketTunnelProvider {
    struct pom_flows *_flows;
    int64_t _sent, _received;
}
@property(nonatomic, strong) dispatch_queue_t packets;
@property(nonatomic, strong) dispatch_source_t source;
@property(nonatomic) int peer;
@property(nonatomic) int command;
@property(nonatomic) BOOL stopping;
@property(nonatomic) BOOL running;
@property(nonatomic, copy) void (^stopCompletion)(void);
@end

typedef struct {
    struct openconnect_info *vpn;
    const char *host;
    const char *user;
    const char *password;
    BOOL certificateError;
    const char *tunnelFailure;
} Login;

// OpenConnect calls back on the tunnel worker. Only return known status names.
void pom_array_failure(void *context, enum result reason) {
    Login *login = context;
    if (!login || login->tunnelFailure) return;
    switch (reason) {
        case POM_TUNNEL_DENIED: login->tunnelFailure = "TunnelDenied"; break;
        case POM_SESSION_REJECTED: login->tunnelFailure = "SessionRejected"; break;
        case POM_GATEWAY_ERROR: login->tunnelFailure = "GatewayError"; break;
        case POM_INITIAL_CONFIG_READ: login->tunnelFailure = "InitialConfigReadError"; break;
        case POM_NETWORK_CONFIG_READ: login->tunnelFailure = "NetworkConfigReadError"; break;
        case POM_CONFIG_HEADER: login->tunnelFailure = "ConfigHeaderError"; break;
        case POM_CONFIG_TOO_LARGE: login->tunnelFailure = "ConfigTooLarge"; break;
        case POM_CONFIG_PARSE: login->tunnelFailure = "ConfigParseError"; break;
        case POM_NO_IPV4: login->tunnelFailure = "NoIpv4"; break;
        case POM_TUNNEL_IO: login->tunnelFailure = "TunnelIoError"; break;
        case POM_CONFIG_WRITE: login->tunnelFailure = "ConfigWriteError"; break;
        default: login->tunnelFailure = "TunnelError"; break;
    }
}

static void discardProgress(void *context, int level, const char *fmt, ...) {}

static int authenticate(void *data, struct oc_auth_form *form) {
    Login *login = data;
    if (!login->password) return OC_FORM_RESULT_ERR;
    for (struct oc_form_opt *opt = form->opts; opt; opt = opt->next) {
        if (!opt->name) return OC_FORM_RESULT_ERR;
        const char *value;
        if (!strcmp(opt->name, "uname")) value = login->user;
        else if (!strcmp(opt->name, "pwd")) value = login->password;
        else if (!strcmp(opt->name, "method")) value = "";
        else return OC_FORM_RESULT_ERR;
        if (openconnect_set_option_value(opt, value)) return OC_FORM_RESULT_ERR;
    }
    login->password = NULL;
    return OC_FORM_RESULT_OK;
}

static BOOL verifyPeer(Login *login) {
    const char *host = openconnect_get_dnsname(login->vpn);
    if (!host || strcasecmp(host, login->host)) return NO;
    struct oc_cert *certs = NULL;
    int count = openconnect_get_peer_cert_chain(login->vpn, &certs);
    if (count <= 0) return NO;
    NSMutableArray *chain = [NSMutableArray array];
    for (int i = 0; i < count && i < 16; i++) {
        if (certs[i].der_len <= 0) break;
        NSData *der = [NSData dataWithBytes:certs[i].der_data length:certs[i].der_len];
        id cert = CFBridgingRelease(SecCertificateCreateWithData(NULL, (__bridge CFDataRef)der));
        if (!cert) break;
        [chain addObject:cert];
    }
    openconnect_free_peer_cert_chain(login->vpn, certs);
    if (chain.count != count) return NO;
    if (!strcasecmp(host, "vpn.gdufe.edu.cn") && count == 1) {
        // The gateway may omit its intermediate. Never install it as a trust anchor.
        NSURL *url = [NSBundle.mainBundle URLForResource:@"gateway-issuer" withExtension:@"pem"];
        NSString *pem = url ? [NSString stringWithContentsOfURL:url encoding:NSASCIIStringEncoding error:NULL] : nil;
        pem = [pem stringByReplacingOccurrencesOfString:@"-----BEGIN CERTIFICATE-----" withString:@""];
        pem = [pem stringByReplacingOccurrencesOfString:@"-----END CERTIFICATE-----" withString:@""];
        NSData *der = pem ? [[NSData alloc] initWithBase64EncodedString:pem options:NSDataBase64DecodingIgnoreUnknownCharacters] : nil;
        id issuer = der ? CFBridgingRelease(SecCertificateCreateWithData(NULL, (__bridge CFDataRef)der)) : nil;
        if (issuer) [chain addObject:issuer];
    }
    SecPolicyRef policy = SecPolicyCreateSSL(true, (__bridge CFStringRef)@(host));
    SecTrustRef trust = NULL;
    OSStatus rc = SecTrustCreateWithCertificates((__bridge CFArrayRef)chain, policy, &trust);
    CFRelease(policy);
    if (rc != errSecSuccess || !trust) return NO;
    SecTrustSetNetworkFetchAllowed(trust, false);
    BOOL valid = SecTrustEvaluateWithError(trust, NULL);
    CFRelease(trust);
    return valid;
}

static int validate(void *data, const char *reason) {
    Login *login = data;
    if (verifyPeer(login)) return 0;
    login->certificateError = YES;
    return -1;
}

static BOOL ipv4(const char *value) {
    struct in_addr addr;
    return value && inet_pton(AF_INET, value, &addr) == 1;
}

static NEIPv4Route *networkRoute(NSString *entry, BOOL allowDefault) {
    NSArray *parts = [entry componentsSeparatedByString:@"/"];
    if (parts.count > 2) return nil;
    NSString *address = parts.firstObject;
    NSString *mask = parts.count == 2 ? parts.lastObject : @"255.255.255.255";
    struct in_addr ip, netmask;
    if (inet_pton(AF_INET, address.UTF8String, &ip) != 1 ||
        inet_pton(AF_INET, mask.UTF8String, &netmask) != 1 || (!allowDefault && !netmask.s_addr)) return nil;
    uint32_t hostBits = ~ntohl(netmask.s_addr);
    if (hostBits & (hostBits + 1)) return nil;
    ip.s_addr &= netmask.s_addr;
    char network[INET_ADDRSTRLEN];
    if (!inet_ntop(AF_INET, &ip, network, sizeof(network))) return nil;
    return [[NEIPv4Route alloc] initWithDestinationAddress:@(network) subnetMask:mask];
}

static NEPacketTunnelNetworkSettings *settingsFor(const struct oc_ip_info *info, NSString *networks) {
    if (!info || !ipv4(info->addr) || !info->gateway_addr) return nil;
    NEPacketTunnelNetworkSettings *settings = [[NEPacketTunnelNetworkSettings alloc]
        initWithTunnelRemoteAddress:@(info->gateway_addr)];
    NEIPv4Settings *ip = [[NEIPv4Settings alloc] initWithAddresses:@[@(info->addr)] subnetMasks:@[@"255.255.255.255"]];
    NSMutableArray *include = [NSMutableArray array];
    for (NSString *line in [networks componentsSeparatedByString:@"\n"]) {
        NEIPv4Route *route = networkRoute(line, NO);
        if (!route || include.count >= 256) return nil;
        [include addObject:route];
    }
    if (!include.count) return nil;
    NSMutableArray *exclude = [NSMutableArray array];
    for (const struct oc_split_include *e = info->split_excludes; e; e = e->next) {
        if (!e->route || strlen(e->route) > 31 || exclude.count >= 2048) return nil;
        NEIPv4Route *route = networkRoute(@(e->route), YES);
        if (!route) return nil;
        [exclude addObject:route];
    }
    ip.includedRoutes = include;
    ip.excludedRoutes = exclude;
    settings.IPv4Settings = ip;
    settings.MTU = @(MAX(1280, MIN(1500, info->mtu)));
    return settings;
}

@implementation CampusPacketTunnel

- (instancetype)init {
    if ((self = [super init])) {
        _packets = dispatch_queue_create("com.chow.pomegranate.vpn.packets", DISPATCH_QUEUE_SERIAL);
        _peer = _command = -1;
    }
    return self;
}

// Darwin OpenConnect's tun.c expects a four-byte network-order address family.
- (void)readPacketsFor:(dispatch_source_t)source {
    __weak typeof(self) weakSelf = self;
    [self.packetFlow readPacketsWithCompletionHandler:^(NSArray<NSData *> *packets, NSArray<NSNumber *> *protocols) {
        typeof(self) provider = weakSelf;
        if (!provider) return;
        dispatch_async(provider.packets, ^{
            if (provider.source != source) return;
            for (NSUInteger i = 0; i < packets.count; i++) {
                if (protocols[i].intValue != AF_INET) continue;
                NSData *packet = packets[i];
                uint32_t family = htonl(AF_INET);
                struct iovec parts[] = {{&family, sizeof(family)}, {(void *)packet.bytes, packet.length}};
                // Drop on backpressure instead of stalling extension teardown.
                if (writev(provider.peer, parts, 2) == (ssize_t)(packet.length + 4)) {
                    provider->_sent += packet.length;
                    pom_packet(provider->_flows, packet.bytes, packet.length, 1);
                }
            }
            [provider readPacketsFor:source];
        });
    }];
}

- (void)startPackets:(int)fd recording:(unsigned)generation {
    dispatch_sync(self.packets, ^{
        self->_sent = self->_received = 0;
        pom_recording(&self->_flows, generation);
        self.peer = fd;
        dispatch_source_t source = dispatch_source_create(DISPATCH_SOURCE_TYPE_READ, fd, 0, self.packets);
        self.source = source;
        __weak typeof(self) weakSelf = self;
        dispatch_source_set_event_handler(source, ^{
            typeof(self) provider = weakSelf;
            if (!provider || provider.peer != fd) return;
            @autoreleasepool {
                NSMutableArray *packets = [NSMutableArray array];
                NSMutableArray *families = [NSMutableArray array];
                for (int i = 0; i < 32; i++) {
                    uint8_t frame[2048];
                    ssize_t n = recv(fd, frame, sizeof(frame), MSG_DONTWAIT);
                    if (n <= 0) break;
                    uint32_t family;
                    if (n < 24 || (frame[4] >> 4) != 4) continue;
                    memcpy(&family, frame, sizeof(family));
                    if (ntohl(family) != AF_INET) continue;
                    [packets addObject:[NSData dataWithBytes:frame + 4 length:n - 4]];
                    [families addObject:@(AF_INET)];
                }
                if (packets.count && [provider.packetFlow writePackets:packets withProtocols:families]) {
                    for (NSData *packet in packets) {
                        provider->_received += packet.length;
                        pom_packet(provider->_flows, packet.bytes, packet.length, 0);
                    }
                }
            }
        });
        dispatch_source_set_cancel_handler(source, ^{ close(fd); });
        dispatch_resume(source);
        [self readPacketsFor:source];
    });
}

// Keep endpoint metadata in memory. Only the containing application can ask for a snapshot.
- (void)handleAppMessage:(NSData *)message completionHandler:(void (^)(NSData *))completion {
    if (!completion) return;
    if ([message isEqualToData:[@"traffic" dataUsingEncoding:NSUTF8StringEncoding]]) {
        dispatch_async(self.packets, ^{
            int64_t totals[] = { self->_sent, self->_received };
            completion([NSData dataWithBytes:totals length:sizeof(totals)]);
        });
        return;
    }
    if (message.length != sizeof(int32_t)) {
        completion(nil);
        return;
    }
    dispatch_async(self.packets, ^{
        int32_t mode;
        [message getBytes:&mode length:sizeof(mode)];
        if (mode >= 0) {
            if (self.source) pom_recording(&self->_flows, (unsigned)mode);
            completion(nil);
            return;
        }
        struct pom_flows *table = self->_flows;
        if (!table || table->generation != -(int64_t)mode || !table->changed) {
            completion(nil);
            return;
        }
        table->changed = 0;
        completion([NSData dataWithBytes:table->rows length:table->count * sizeof(struct pom_flow)]);
    });
}

- (void)stopTunnelWithReason:(NEProviderStopReason)reason completionHandler:(void (^)(void))completion {
    @synchronized (self) {
        if (!_running) { completion(); return; }
        _stopping = YES;
        _stopCompletion = [completion copy];
        if (_command >= 0) {
            char command = OC_CMD_CANCEL;
            write(_command, &command, 1);
        }
    }
}

- (void)startTunnelWithOptions:(NSDictionary<NSString *,NSObject *> *)options
            completionHandler:(StartCompletion)completion {
    NETunnelProviderProtocol *config = (NETunnelProviderProtocol *)self.protocolConfiguration;
    NSString *host = config.serverAddress;
    NSNumber *port = config.providerConfiguration[@"port"];
    NSString *user = (NSString *)options[@"account"];
    NSString *password = (NSString *)options[@"password"];
    NSString *identifier = (NSString *)options[@"id"];
    NSString *networks = (NSString *)options[@"routes"];
    NSNumber *recording = (NSNumber *)options[@"recording"];
    unsigned generation = [recording isKindOfClass:NSNumber.class] ? MAX(0, recording.intValue) : 0;
    // A Settings-initiated start has no ephemeral credentials. Require an in-app connection.
    if (![user isKindOfClass:NSString.class] || ![password isKindOfClass:NSString.class] ||
        ![networks isKindOfClass:NSString.class] || !networks.length || networks.length > 8192 ||
        ![identifier isKindOfClass:NSString.class] || ![host isEqual:options[@"host"]] ||
        ![port isEqual:options[@"port"]] || !user.length || !password.length ||
        ![host length] || port.intValue < 1 || port.intValue > 65535) {
        completion([NSError errorWithDomain:@"CampusVPN" code:1 userInfo:nil]);
        return;
    }
    @synchronized (self) {
        if (_running) { completion([NSError errorWithDomain:@"CampusVPN" code:2 userInfo:nil]); return; }
        _running = YES;
        _stopping = NO;
    }
    // Copy into mutable buffers so the worker can erase credentials before its long-running loop.
    NSMutableData *username = [[user dataUsingEncoding:NSUTF8StringEncoding] mutableCopy];
    NSMutableData *secret = [[password dataUsingEncoding:NSUTF8StringEncoding] mutableCopy];
    [username increaseLengthBy:1];
    [secret increaseLengthBy:1];
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{
        [self runWithHost:host port:port user:username password:secret identifier:identifier networks:networks recording:generation completion:completion];
    });
}

- (BOOL)applySettings:(NEPacketTunnelNetworkSettings *)settings {
    dispatch_semaphore_t applied = dispatch_semaphore_create(0);
    __block BOOL configured = NO;
    [self setTunnelNetworkSettings:settings completionHandler:^(NSError *error) {
        configured = error == nil;
        dispatch_semaphore_signal(applied);
    }];
    return !dispatch_semaphore_wait(applied, dispatch_time(DISPATCH_TIME_NOW, 12 * NSEC_PER_SEC)) && configured;
}

- (void)runWithHost:(NSString *)host port:(NSNumber *)port user:(NSMutableData *)user
           password:(NSMutableData *)password identifier:(NSString *)identifier networks:(NSString *)networks
          recording:(unsigned)generation completion:(StartCompletion)completion {
    Login login = { .host = host.UTF8String, .user = user.bytes, .password = password.bytes };
    NSString *url = [NSString stringWithFormat:@"https://%@:%@/", host, port];
    NSString *reason = @"InitError";
    int pair[2] = {-1, -1};
    const struct oc_ip_info *info = NULL;
    BOOL online = NO;
    NEPacketTunnelNetworkSettings *settings = nil;
    if (openconnect_init_ssl()) goto done;
    login.vpn = openconnect_vpninfo_new("Pomegranate", validate, NULL, authenticate, discardProgress, &login);
    if (!login.vpn) goto done;
    openconnect_set_system_trust(login.vpn, 0);
#if TARGET_OS_OSX
    const char *localName = "macOS";
#else
    const char *localName = "iOS";
#endif
    if (openconnect_set_protocol(login.vpn, "array") || openconnect_parse_url(login.vpn, url.UTF8String) ||
        openconnect_set_localname(login.vpn, localName)) goto done;
    openconnect_disable_dtls(login.vpn);
    @synchronized (self) {
        _command = openconnect_setup_cmd_pipe(login.vpn);
        if (_command < 0 || _stopping) goto done;
    }
    int rc = openconnect_obtain_cookie(login.vpn);
    [user resetBytesInRange:NSMakeRange(0, user.length)];
    [password resetBytesInRange:NSMakeRange(0, password.length)];
    if (rc || !openconnect_get_cookie(login.vpn)) {
        reason = rc == -EPERM || !rc ? @"LoginError" : @"NetworkError";
        goto done;
    }
    rc = openconnect_make_cstp_connection(login.vpn);
    if (rc) {
        reason = login.tunnelFailure ? @(login.tunnelFailure) : @"TunnelError";
        goto done;
    }
    reason = @"NoIpv4";
    if (openconnect_get_ip_info(login.vpn, &info, NULL, NULL) || !info || !ipv4(info->addr)) goto done;
    reason = @"RouteError";
    settings = settingsFor(info, networks);
    if (!settings) goto done;
    reason = @"InterfaceError";
    if (socketpair(AF_UNIX, SOCK_DGRAM, 0, pair) != 0 ||
        fcntl(pair[1], F_SETFL, O_NONBLOCK) == -1 || openconnect_setup_tun_fd(login.vpn, pair[0])) goto done;
    if (![self applySettings:settings]) goto done;
    @synchronized (self) { if (_stopping) goto done; }
    [self startPackets:pair[1] recording:generation];
    pair[1] = -1;
    online = YES;
    completion(nil);
    openconnect_mainloop(login.vpn, 0, 1);
    reason = @"Lost";
done:
    [user resetBytesInRange:NSMakeRange(0, user.length)];
    [password resetBytesInRange:NSMakeRange(0, password.length)];
    @synchronized (self) { _command = -1; }
    dispatch_sync(self.packets, ^{
        if (self.source) dispatch_source_cancel(self.source);
        self.source = nil;
        pom_recording(&self->_flows, 0);
        self.peer = -1;
    });
    if (login.vpn) openconnect_vpninfo_free(login.vpn);
    if (pair[0] >= 0) close(pair[0]);
    if (pair[1] >= 0) close(pair[1]);
    if (login.certificateError) reason = @"CertificateError";
    void (^stop)(void);
    @synchronized (self) {
        stop = _stopCompletion;
        _stopCompletion = nil;
        _running = NO;
    }
    if (!stop) {
#if TARGET_OS_OSX
        NSString *suite = [NSBundle.mainBundle objectForInfoDictionaryKey:@"CampusVPNGroup"];
#else
        NSString *suite = @"group.com.chow.pomegranate";
#endif
        NSUserDefaults *shared = [[NSUserDefaults alloc] initWithSuiteName:suite];
        [shared setObject:@{@"id":identifier, @"error":reason} forKey:@"vpn.failure"];
    }
    NSError *failure = [NSError errorWithDomain:@"CampusVPN" code:3 userInfo:nil];
    if (!online) completion(failure);
    else if (!stop) [self cancelTunnelWithError:failure];
    if (stop) stop();
}
@end
