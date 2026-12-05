// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.desktopmode.desktopfirst

import android.util.AtomicFile
import android.util.Slog
import android.view.Display
import android.view.InputDevice
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executor

/** Desktop mode choices the user made while a keyboard or an external display was connected. */
class DesktopAccessoryPreferences(
    private val fileForUser: (Int) -> File?,
    private val executor: Executor,
) {
    constructor(directory: File, executor: Executor) :
        this({ userId -> File(directory, "desktop_accessory_preferences_$userId.json") }, executor)

    private val users = mutableMapOf<Int, LinkedHashMap<String, Boolean>>()
    private val pendingWrites = mutableMapOf<Int, ByteArray>()
    private val writingUsers = mutableSetOf<Int>()

    /** The remembered choice for [key], or null when the user never made one. */
    fun get(userId: Int, key: String): Boolean? = user(userId)[key]

    /** Remembers [enabled] for every key in [keys]. */
    fun set(userId: Int, keys: Collection<String>, enabled: Boolean) {
        val data = user(userId)
        if (keys.all { data[it] == enabled }) return
        for (key in keys) {
            data.remove(key)
            data[key] = enabled
        }
        trim(data)
        persist(userId, data)
    }

    /** Stored choices of [userId], oldest first. */
    fun entries(userId: Int): List<Pair<String, Boolean>> =
        user(userId).map { it.key to it.value }

    private fun user(userId: Int): LinkedHashMap<String, Boolean> =
        users.getOrPut(userId) { readUser(userId) }

    private fun trim(data: LinkedHashMap<String, Boolean>) {
        while (data.size > MAX_ENTRIES) {
            val eldest = data.keys.iterator()
            eldest.next()
            eldest.remove()
        }
    }

    private fun readUser(userId: Int): LinkedHashMap<String, Boolean> {
        val data = LinkedHashMap<String, Boolean>()
        try {
            val file = fileForUser(userId) ?: return data
            val atomic = AtomicFile(file)
            if (!atomic.exists()) return data
            val root = atomic.openRead().bufferedReader().use { JSONObject(it.readText()) }
            if (root.optInt("version", -1) != VERSION) return data
            val entries = root.optJSONArray("entries") ?: return data
            for (i in 0 until entries.length()) {
                val entry = entries.optJSONObject(i) ?: continue
                val key = entry.opt("key") as? String ?: continue
                val enabled = entry.opt("enabled") as? Boolean ?: continue
                data.remove(key)
                data[key] = enabled
            }
            trim(data)
        } catch (e: Exception) {
            Slog.w(TAG, "Could not read desktop accessory preferences", e)
            data.clear()
        }
        return data
    }

    private fun persist(userId: Int, data: Map<String, Boolean>) {
        val file: File? = try {
            fileForUser(userId)
        } catch (e: Exception) {
            Slog.w(TAG, "Could not resolve desktop accessory preferences file", e)
            null
        }
        if (file == null) return
        val entries = JSONArray()
        for ((key, enabled) in data) {
            entries.put(JSONObject().put("key", key).put("enabled", enabled))
        }
        val bytes = JSONObject().put("version", VERSION).put("entries", entries).toString()
            .toByteArray(Charsets.UTF_8)
        synchronized(pendingWrites) {
            pendingWrites[userId] = bytes
            if (!writingUsers.add(userId)) return
        }
        try {
            executor.execute {
                while (true) {
                    val latest = synchronized(pendingWrites) {
                        pendingWrites.remove(userId) ?: run {
                            writingUsers.remove(userId)
                            return@execute
                        }
                    }
                    write(file, latest)
                }
            }
        } catch (e: Exception) {
            synchronized(pendingWrites) {
                pendingWrites.remove(userId)
                writingUsers.remove(userId)
            }
            Slog.w(TAG, "Could not queue desktop accessory preferences write", e)
        }
    }

    private fun write(file: File, bytes: ByteArray) {
        val atomic = AtomicFile(file, "desktop-accessory-preferences")
        var stream: FileOutputStream? = null
        try {
            stream = atomic.startWrite()
            stream.write(bytes)
            atomic.finishWrite(stream)
        } catch (e: Exception) {
            atomic.failWrite(stream)
            Slog.w(TAG, "Could not save desktop accessory preferences", e)
        }
    }

    companion object {
        const val MAX_ENTRIES = 32
        private const val VERSION = 1
        private const val TAG = "DesktopAccessoryPrefs"

        fun keyboardKey(device: InputDevice): String? =
            keyboardKey(device.vendorId, device.productId, device.descriptor)

        fun keyboardKey(vendorId: Int, productId: Int, descriptor: String?): String? {
            if (vendorId == 0 && productId == 0) {
                return if (descriptor.isNullOrEmpty()) null else "keyboard:$descriptor"
            }
            return String.format(Locale.ROOT, "keyboard:%04x:%04x", vendorId, productId)
        }

        fun displayKey(display: Display): String? = displayKey(display.type, display.uniqueId)

        fun displayKey(type: Int, uniqueId: String?): String? {
            if (type != Display.TYPE_EXTERNAL && type != Display.TYPE_WIFI) return null
            if (uniqueId.isNullOrEmpty()) return null
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(uniqueId.toByteArray(Charsets.UTF_8))
            val hex = StringBuilder()
            for (i in 0 until 8) hex.append(String.format(Locale.ROOT, "%02x", digest[i]))
            return "display:$hex"
        }
    }
}
