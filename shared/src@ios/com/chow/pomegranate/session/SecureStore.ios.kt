package com.chow.pomegranate.session

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFAllocatorDefault
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecItemUpdate
import platform.Security.errSecDuplicateItem
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlock
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

/** Keychain 服务标识。 */
private const val SERVICE = "com.chow.pomegranate.secure_store"

actual fun createSecureStore(): SecureStore = IosSecureStore()

/**
 * 基于 Keychain 的安全存储。
 *
 * 使用 `kSecClassGenericPassword`，服务标识为 [SERVICE]，账户为业务键。
 * 条目在设备首次解锁后即可访问，重启应用仍可恢复登录凭据。
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private class IosSecureStore : SecureStore {
    override fun put(
        key: String,
        value: String,
    ) {
        val bytes = value.encodeToByteArray()
        val data = if (bytes.isEmpty()) NSData() else bytes.usePinned {
            NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong())
        }
        val dataRef = CFBridgingRetain(data)
        val item = createQuery(key)
        CFDictionaryAddValue(item, kSecValueData, dataRef)
        CFDictionaryAddValue(item, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlock)
        val status = SecItemAdd(item, null)
        CFBridgingRelease(item)

        // 覆盖写入失败时保留原凭据。
        val result = if (status == errSecDuplicateItem) {
            val query = createQuery(key)
            val changes = dictionary()
            CFDictionaryAddValue(changes, kSecValueData, dataRef)
            val updated = SecItemUpdate(query, changes)
            CFBridgingRelease(changes)
            CFBridgingRelease(query)
            updated
        } else status
        CFBridgingRelease(dataRef)
        checkStatus(result)
    }

    private fun checkStatus(status: Int) {
        if (status != errSecSuccess) {
            throw SecureStoreUnavailableException(IllegalStateException("Keychain OSStatus $status"))
        }
    }

    override fun get(key: String): String? = memScoped {
        val query = createQuery(key)

        CFDictionaryAddValue(query, kSecReturnData, kCFBooleanTrue)
        CFDictionaryAddValue(query, kSecMatchLimit, kSecMatchLimitOne)

        val result = alloc<CFTypeRefVar>()
        val status = SecItemCopyMatching(query, result.ptr)

        CFBridgingRelease(query)

        if (status == errSecItemNotFound) return@memScoped null
        checkStatus(status)

        val data = CFBridgingRelease(result.value) as? NSData ?: return@memScoped null

        NSString.create(data, NSUTF8StringEncoding)?.toString()
    }

    override fun remove(key: String) {
        val query = createQuery(key)
        val status = SecItemDelete(query)
        CFBridgingRelease(query)
        if (status != errSecItemNotFound) checkStatus(status)
    }

    private fun dictionary(): CFMutableDictionaryRef = CFDictionaryCreateMutable(
        kCFAllocatorDefault,
        0,
        kCFTypeDictionaryKeyCallBacks.ptr,
        kCFTypeDictionaryValueCallBacks.ptr,
    )!!

    private fun createQuery(key: String): CFMutableDictionaryRef {
        val query = dictionary()
        CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
        val service = CFBridgingRetain(SERVICE)
        val account = CFBridgingRetain(key)
        CFDictionaryAddValue(query, kSecAttrService, service)
        CFDictionaryAddValue(query, kSecAttrAccount, account)
        CFBridgingRelease(service)
        CFBridgingRelease(account)

        return query
    }
}
