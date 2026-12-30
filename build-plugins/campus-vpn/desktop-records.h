#pragma once
#include "flows.h"
#include <stdio.h>
#ifdef _WIN32
#include <windows.h>
#else
#include <sys/ioctl.h>
#include <unistd.h>
#endif

// Only the bundled command-line client owns this pipe. The App writes the password
// first and waits for the first statistics message before sending any controls.
static struct pom_flows *pom_desktop_flows;

static int pom_read_control(uint32_t *value) {
    unsigned char bytes[4];
#ifdef _WIN32
    HANDLE pipe = GetStdHandle(STD_INPUT_HANDLE);
    DWORD available, n;
    if (!PeekNamedPipe(pipe, NULL, 0, NULL, &available, NULL) || available < 4 ||
        !ReadFile(pipe, bytes, 4, &n, NULL) || n != 4) return 0;
#else
    int available;
    if (ioctl(STDIN_FILENO, FIONREAD, &available) || available < 4 ||
        read(STDIN_FILENO, bytes, 4) != 4) return 0;
#endif
    *value = ((uint32_t)bytes[0] << 24) | (bytes[1] << 16) | (bytes[2] << 8) | bytes[3];
    return 1;
}

static void pom_desktop_sample(void) {
    uint32_t command;
    int requested = 0;
    while (pom_read_control(&command)) {
        unsigned generation = command & 0x7fffffff;
        pom_recording(&pom_desktop_flows, generation);
        requested = command >> 31;
    }
    struct pom_flows *table = pom_desktop_flows;
    if (!requested || !table || !table->changed) return;
    table->changed = 0;
    // One bounded line on the child process's private pipe, never a log file.
    char line[48 + POM_ENDPOINTS * 84];
    int length = snprintf(line, sizeof(line), "POM_ARRAY_RECORDS %u ", table->generation);
    for (unsigned i = 0; i < table->count; i++) {
        const struct pom_flow *row = &table->rows[i];
        length += snprintf(line + length, sizeof(line) - length, "%s%lld,%lld,%lld,%lld",
                           i ? "," : "", (long long)row->key, (long long)row->sent,
                           (long long)row->received, (long long)row->last);
    }
    fprintf(stderr, "%s\n", line);
}
