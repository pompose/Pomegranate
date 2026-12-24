package com.chow.pomegranate.session

import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SecureStoreTest {
    @Test
    fun keychainRoundTripsUnicodeAndEmptyValues() {
        val key = "test-${NSUUID().UUIDString}"
        val store = createSecureStore()
        try {
            store.put(key, "石榴🍉")
            assertEquals("石榴🍉", store.get(key))
            store.put(key, "")
            assertEquals("", store.get(key))
        } finally {
            store.remove(key)
        }
        assertNull(store.get(key))
    }
}
