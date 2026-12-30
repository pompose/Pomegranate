// All callbacks are synchronous on the Java worker that called runTunnel.
// No global Java references, thread-local JNIEnv escapes or native handles in Kotlin.
#include <jni.h>
#include <errno.h>
#include <stdio.h>
#include <string.h>
#include <sys/socket.h>
#include <openconnect.h>
#include <openssl/x509v3.h>
#include "flows.h"

#include "tunnel-result.h"

struct session {
    JNIEnv *env;
    jobject owner;
    jmethodID command, protect, configure, establish, connected, traffic, record_mode, records;
    struct pom_flows *flows;
    char account[257], password[1025];
    struct openconnect_info *vpn;
    char ca[48];
    int cert_error;
    enum result tunnel_error;
};

void pom_array_failure(void *context, enum result reason) {
    struct session *s = context;
    s->tunnel_error = reason;
}

void pom_tun_packet(void *context, const unsigned char *data, int len, int outbound) {
    if (len <= 0) return;
    struct session *s = context;
    pom_packet(s->flows, data, (size_t)len, outbound);
}

static void publish_records(struct session *s) {
    JNIEnv *env = s->env;
    if ((*env)->ExceptionCheck(env)) return;
    jint mode = (*env)->CallIntMethod(env, s->owner, s->record_mode);
    if ((*env)->ExceptionCheck(env)) return;
    pom_recording(&s->flows, mode < 0 ? -mode : mode);
    if (mode >= 0 || !s->flows || !s->flows->changed) return;
    s->flows->changed = 0;
    _Static_assert(sizeof(struct pom_flow) == 4 * sizeof(jlong), "record layout");
    jsize n = (jsize)s->flows->count * 4;
    jlongArray rows = (*env)->NewLongArray(env, n);
    if (!rows) return;
    (*env)->SetLongArrayRegion(env, rows, 0, n, (const jlong *)s->flows->rows);
    if (!(*env)->ExceptionCheck(env)) (*env)->CallVoidMethod(env, s->owner, s->records, -mode, rows);
    (*env)->DeleteLocalRef(env, rows);
}

static void erase(void *p, size_t n) {
    volatile unsigned char *bytes = p;
    while (n--) *bytes++ = 0;
}

static int read_input(JNIEnv *env, jbyteArray bytes, char *out, size_t capacity) {
    if (!bytes) return 0;
    jsize n = (*env)->GetArrayLength(env, bytes);
    if ((*env)->ExceptionCheck(env) || n <= 0 || (size_t)n >= capacity) return 0;
    (*env)->GetByteArrayRegion(env, bytes, 0, n, (jbyte *)out);
    return !(*env)->ExceptionCheck(env) && !memchr(out, 0, n);
}

static int authenticate(void *data, struct oc_auth_form *form) {
    struct session *s = data;
    if (!s->password[0]) return OC_FORM_RESULT_ERR;
    for (struct oc_form_opt *o = form->opts; o; o = o->next) {
        if (!o->name) return OC_FORM_RESULT_ERR;
        const char *v;
        if (!strcmp(o->name, "uname")) v = s->account;
        else if (!strcmp(o->name, "pwd")) v = s->password;
        else if (!strcmp(o->name, "method")) v = "";
        else return OC_FORM_RESULT_ERR;
        if (openconnect_set_option_value(o, v)) return OC_FORM_RESULT_ERR;
    }
    erase(s->password, sizeof(s->password));
    erase(s->account, sizeof(s->account));
    return OC_FORM_RESULT_OK;
}

// The gateway sometimes sends only the leaf. OpenConnect enables PARTIAL_CHAIN,
// so appending this intermediate to its CA file would make it a trust anchor.
// Supply it only as untrusted input to a full server verification instead.
static int verify_gateway_chain(const unsigned char *der, int len, const char *ca, const char *host) {
    static const unsigned char issuer_der[] = {
#include "gateway-issuer.inc"
    };
    const unsigned char *p = issuer_der;
    X509 *issuer = d2i_X509(NULL, &p, sizeof(issuer_der));
    X509 *leaf = d2i_X509(NULL, &der, len);
    STACK_OF(X509) *chain = sk_X509_new_null();
    X509_STORE *roots = X509_STORE_new();
    X509_STORE_CTX *ctx = X509_STORE_CTX_new();
    int valid = 0;
    if (!issuer || !leaf || !chain || !roots || !ctx ||
        !sk_X509_push(chain, issuer) || !X509_STORE_load_file(roots, ca) ||
        !X509_STORE_CTX_init(ctx, roots, leaf, chain) ||
        !X509_STORE_CTX_set_default(ctx, "ssl_server")) goto done;
    X509_VERIFY_PARAM *params = X509_STORE_CTX_get0_param(ctx);
    X509_VERIFY_PARAM_set_hostflags(params, X509_CHECK_FLAG_NO_PARTIAL_WILDCARDS |
                                           X509_CHECK_FLAG_NEVER_CHECK_SUBJECT);
    X509_VERIFY_PARAM_set_auth_level(params, 2);
    valid = X509_VERIFY_PARAM_set1_host(params, host, 0) && X509_verify_cert(ctx) == 1;
done:
    X509_STORE_CTX_free(ctx);
    X509_STORE_free(roots);
    sk_X509_free(chain);
    X509_free(leaf);
    X509_free(issuer);
    return valid;
}

static int validate_certificate(void *data, const char *reason) {
    struct session *s = data;
    const char *host = openconnect_get_dnsname(s->vpn);
    if (host && !strcmp(host, "vpn.gdufe.edu.cn") && reason &&
        !strcmp(reason, X509_verify_cert_error_string(X509_V_ERR_UNABLE_TO_GET_ISSUER_CERT_LOCALLY))) {
        unsigned char *der = NULL;
        int len = openconnect_get_peer_cert_DER(s->vpn, &der);
        int valid = len > 0 && verify_gateway_chain(der, len, s->ca, host);
        if (der) openconnect_free_cert_info(s->vpn, der);
        if (valid) return 0;
    }
    s->cert_error = 1;
    return -1;
}

static void discard_log(void *data, int level, const char *format, ...) {}

static void protect_socket(void *data, int fd) {
    struct session *s = data;
    JNIEnv *env = s->env;
    if (!(*env)->ExceptionCheck(env)) {
        jboolean ok = (*env)->CallBooleanMethod(env, s->owner, s->protect, fd);
        if (!(*env)->ExceptionCheck(env) && ok) return;
    }
    shutdown(fd, SHUT_RDWR);
}

// Array supplies IPv4 literals or network/dotted-mask pairs.
static int configure(struct session *s, int kind, const char *value) {
    JNIEnv *env = s->env;
    if (!value || !*value || strlen(value) > 31 || value[strspn(value, "0123456789./")]) return 0;
    jstring ip = (*env)->NewStringUTF(env, value);
    if ((*env)->ExceptionCheck(env) || !ip) return 0;
    jboolean ok = (*env)->CallBooleanMethod(env, s->owner, s->configure, kind, ip);
    (*env)->DeleteLocalRef(env, ip);
    return !(*env)->ExceptionCheck(env) && ok;
}

static void traffic(void *context, const struct oc_stats *stats) {
    struct session *s = context;
    publish_records(s);
    JNIEnv *env = s->env;
    if (!(*env)->ExceptionCheck(env))
        (*env)->CallVoidMethod(env, s->owner, s->traffic, (jlong)stats->tx_bytes, (jlong)stats->rx_bytes);
}

JNIEXPORT jint JNICALL
Java_com_chow_pomegranate_vpn_ArrayTunnel_runTunnel(JNIEnv *env, jobject owner,
        jbyteArray endpoint, jbyteArray account, jbyteArray password, jint ca_fd) {
    struct session s = {.env = env, .owner = owner};
    int result = POM_INIT;
    struct openconnect_info *vpn = NULL;
    jclass cls = (*env)->GetObjectClass(env, owner);
    if ((*env)->ExceptionCheck(env) || !cls) return POM_INIT;
#define METHOD(field, name, signature) \
    s.field = (*env)->GetMethodID(env, cls, name, signature); \
    if ((*env)->ExceptionCheck(env) || !s.field) goto done
    METHOD(command, "commandPipe", "(I)Z");
    METHOD(protect, "protectSocket", "(I)Z");
    METHOD(configure, "configure", "(ILjava/lang/String;)Z");
    METHOD(establish, "establish", "(I)I");
    METHOD(connected, "connected", "()V");
    METHOD(traffic, "traffic", "(JJ)V");
    METHOD(record_mode, "recordMode", "()I");
    METHOD(records, "records", "(I[J)V");
#undef METHOD
    // Host and port come from the validated ASCII VpnSite, never from an Intent.
    char url[280] = {0};
    if (ca_fd < 0 ||
        !read_input(env, endpoint, url, sizeof(url)) || strncmp(url, "https://", 8) ||
        !read_input(env, account, s.account, sizeof(s.account)) ||
        !read_input(env, password, s.password, sizeof(s.password))) {
        if (!(*env)->ExceptionCheck(env)) {
            jclass error = (*env)->FindClass(env, "java/lang/IllegalArgumentException");
            if (error && !(*env)->ExceptionCheck(env)) {
                (*env)->ThrowNew(env, error, "Invalid VPN input");
                (*env)->DeleteLocalRef(env, error);
            }
        }
        goto done;
    }

    // Do not retain Java credential bytes for the lifetime of the VPN.
    const jbyte zero[1024] = {0};
    (*env)->SetByteArrayRegion(env, password, 0, strlen(s.password), zero);
    if ((*env)->ExceptionCheck(env)) goto done;
    (*env)->SetByteArrayRegion(env, account, 0, strlen(s.account), zero);
    if ((*env)->ExceptionCheck(env)) goto done;
    if (openconnect_init_ssl()) goto done;
    vpn = openconnect_vpninfo_new("Pomegranate", validate_certificate, NULL,
                                  authenticate, discard_log, &s);
    if (!vpn) goto done;
    s.vpn = vpn;
    snprintf(s.ca, sizeof(s.ca), "/proc/self/fd/%d", ca_fd);
    openconnect_set_system_trust(vpn, 0);
    int command = openconnect_setup_cmd_pipe(vpn);
    if (command < 0) goto done;
    jboolean ready = (*env)->CallBooleanMethod(env, owner, s.command, command);
    if ((*env)->ExceptionCheck(env) || !ready) goto done;
    openconnect_set_protect_socket_handler(vpn, protect_socket);
    openconnect_set_stats_handler(vpn, traffic);
    if (openconnect_set_protocol(vpn, "array") ||
        openconnect_parse_url(vpn, url) ||
        openconnect_set_localname(vpn, "Android") || openconnect_set_cafile(vpn, s.ca))
        goto done;
    openconnect_disable_dtls(vpn);
    int rc = openconnect_obtain_cookie(vpn);
    if ((*env)->ExceptionCheck(env)) goto done;
    if (rc || !openconnect_get_cookie(vpn)) {
        result = rc == -EPERM || !rc ? POM_LOGIN : POM_NETWORK;
        goto done;
    }
    if (openconnect_make_cstp_connection(vpn) || (*env)->ExceptionCheck(env)) {
        result = s.tunnel_error ? s.tunnel_error : POM_NEGOTIATION;
        goto done;
    }
    result = POM_NO_IPV4;
    const struct oc_ip_info *info = NULL;
    if (openconnect_get_ip_info(vpn, &info, NULL, NULL) || !info ||
        !configure(&s, 0, info->addr)) goto done;
    result = POM_INTERFACE;
    for (int i = 0; i < 3; ++i)
        if (info->dns[i] && !strchr(info->dns[i], ':') && !configure(&s, 1, info->dns[i])) goto done;
    for (struct oc_split_include *r = info->split_includes; r; r = r->next)
        if (!configure(&s, 2, r->route)) goto done;
    for (struct oc_split_include *r = info->split_excludes; r; r = r->next)
        if (!configure(&s, 3, r->route)) goto done;

    // VpnService owns this borrowed fd until runTunnel returns.
    result = POM_TUN_SETUP;
    jint fd = (*env)->CallIntMethod(env, owner, s.establish, info->mtu);
    if ((*env)->ExceptionCheck(env) || fd < 0 || openconnect_setup_tun_fd(vpn, fd)) goto done;
    (*env)->CallVoidMethod(env, owner, s.connected);
    if ((*env)->ExceptionCheck(env)) goto done;
    publish_records(&s);
    if ((*env)->ExceptionCheck(env)) goto done;
    openconnect_mainloop(vpn, 0, 1);
    result = POM_LOST;
done:
    if (vpn) openconnect_vpninfo_free(vpn);
    if (s.cert_error) result = POM_CERTIFICATE;
    pom_recording(&s.flows, 0);
    erase(&s, sizeof(s));
    (*env)->DeleteLocalRef(env, cls);
    return result;
}
