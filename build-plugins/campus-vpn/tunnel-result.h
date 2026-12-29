#ifndef POM_TUNNEL_RESULT_H
#define POM_TUNNEL_RESULT_H

/* Stable tunnel results. Only these codes, never server text or cookies, reach the UI. */
enum result {
    POM_INIT = 1, POM_NETWORK = 2, POM_CERTIFICATE = 3, POM_LOGIN = 4, POM_NEGOTIATION = 5, POM_INTERFACE = 6, POM_LOST = 7,
    POM_TUNNEL_DENIED = 8, POM_SESSION_REJECTED = 9, POM_GATEWAY_ERROR = 10,
    POM_INITIAL_CONFIG_READ = 11, POM_NETWORK_CONFIG_READ = 12, POM_CONFIG_HEADER = 13,
    POM_CONFIG_TOO_LARGE = 14, POM_CONFIG_PARSE = 15, POM_NO_IPV4 = 16, POM_TUNNEL_IO = 17,
    POM_CONFIG_WRITE = 18, POM_TUN_SETUP = 19,
};

#ifdef POM_DESKTOP
#include <stdio.h>
static inline void pom_array_failure(void *context, enum result reason) {
    (void)context;
    fprintf(stderr, "POM_ARRAY_ERROR %d\n", (int)reason);
}
#else
void pom_array_failure(void *context, enum result reason);
#endif

#endif
