// cc -std=c11 -Wall -Wextra flows-test.c -o /tmp/flows-test && /tmp/flows-test
#include "flows.h"
#include <assert.h>

int main(void) {
    struct pom_flows *table = NULL;
    uint8_t tx[40] = {0x45, 0, 0, 40, [9] = 6, [16] = 192, 0, 2, 1, [22] = 1, 187};
    uint8_t rx[48] = {0x45, 0, 0, 48, [9] = 6, [12] = 192, 0, 2, 1, [20] = 1, 187};
    pom_recording(&table, 0);
    pom_packet(table, tx, sizeof(tx), 1);
    assert(!table);
    pom_recording(&table, 1);
    assert(table && !table->changed);
    pom_packet(table, rx, sizeof(rx), 0);
    pom_packet(table, tx, sizeof(tx) - 1, 1);
    assert(!table->count);

    // Short connection ends before the first snapshot. Both directions survive.
    pom_packet(table, tx, sizeof(tx), 1);
    pom_packet(table, rx, sizeof(rx), 0);
    pom_recording(&table, 1);
    assert(table->count == 1 && table->changed);
    assert(table->rows[0].sent == sizeof(tx) && table->rows[0].received == sizeof(rx));
    assert(table->rows[0].key == 0xc00002010601bbLL);

    for (int i = 2; i <= POM_ENDPOINTS + 10; ++i) {
        tx[19] = i;
        pom_packet(table, tx, sizeof(tx), 1);
    }
    assert(table->count == POM_ENDPOINTS);
    for (unsigned i = 0; i < table->count; ++i) assert(((table->rows[i].key >> 24) & 255) > 10);
    pom_recording(&table, 2);
    assert(table && !table->count && !table->changed);
    pom_recording(&table, 0);
    assert(!table);
    return 0;
}
