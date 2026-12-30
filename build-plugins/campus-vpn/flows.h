#pragma once
#include <stdint.h>
#include <stddef.h>
#include <stdlib.h>
#include <time.h>

// Single tunnel worker owns the table. Keep only endpoint counters, never packet contents.
#define POM_ENDPOINTS 96
struct pom_flow {
    int64_t key, sent, received, last;
};
struct pom_flows {
    struct pom_flow rows[POM_ENDPOINTS];
    // Wall-clock seconds can tie or jump. Evict by packet order instead.
    uint64_t sequence, activity[POM_ENDPOINTS];
    unsigned count, recent, generation;
    int changed;
};

// Called only on the tunnel's packet worker. A new recording never inherits old endpoints.
static inline void pom_recording(struct pom_flows **slot, unsigned generation) {
    if (*slot && (*slot)->generation != generation) {
        free(*slot);
        *slot = NULL;
    }
    if (!*slot && generation) {
        *slot = calloc(1, sizeof(struct pom_flows));
        if (*slot) (*slot)->generation = generation;
    }
}

static inline void pom_packet(struct pom_flows *flows, const uint8_t *ip, size_t len, int outbound) {
    if (!flows || len < 20 || ip[0] >> 4 != 4) return;
    unsigned header = (ip[0] & 15) * 4, total = (ip[2] << 8) | ip[3];
    if (header < 20 || header > total || total > len || (ip[6] & 31) || ip[7]) return;
    unsigned proto = ip[9], port = 0;
    if (proto == 6 || proto == 17) {
        if (total < header + (proto == 6 ? 20 : 8)) return;
        unsigned offset = header + (outbound ? 2 : 0);
        port = (ip[offset] << 8) | ip[offset + 1];
    }
    const uint8_t *address = ip + (outbound ? 16 : 12);
    int64_t key = 0;
    for (int i = 0; i < 4; i++) key = key * 256 + address[i];
    key = (key << 24) | (proto << 16) | port;
    unsigned i = flows->recent;
    if (!flows->count || flows->rows[i].key != key) {
        unsigned oldest = 0;
        for (i = 0; i < flows->count; i++) {
            if (flows->rows[i].key == key) break;
            if (flows->activity[i] < flows->activity[oldest]) oldest = i;
        }
        if (i == flows->count) {
            if (!outbound) return;
            if (flows->count == POM_ENDPOINTS) i = oldest;
            else flows->count++;
            flows->rows[i] = (struct pom_flow){ .key = key };
        }
        flows->recent = i;
    }
    struct pom_flow *row = &flows->rows[i];
    if (outbound) row->sent += total;
    else row->received += total;
    flows->activity[i] = ++flows->sequence;
    row->last = time(NULL);
    flows->changed = 1;
}
