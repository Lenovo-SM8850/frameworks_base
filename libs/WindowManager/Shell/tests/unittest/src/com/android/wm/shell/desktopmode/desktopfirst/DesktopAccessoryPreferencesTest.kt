// SPDX-License-Identifier: Apache-2.0
package com.android.wm.shell.desktopmode.desktopfirst

import android.view.Display
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.wm.shell.desktopmode.desktopfirst.DesktopAccessoryPreferences.Companion.MAX_ENTRIES
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.concurrent.Executor
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class DesktopAccessoryPreferencesTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private fun preferences() =
        DesktopAccessoryPreferences(temporaryFolder.root, Executor { it.run() })

    @Test
    fun get_unset_returnsNull() {
        assertThat(preferences().get(0, "keyboard:12ab:0034")).isNull()
    }

    @Test
    fun set_thenGet_returnsValue() {
        val store = preferences()
        store.set(0, listOf("keyboard:12ab:0034"), false)
        store.set(0, listOf("keyboard:12ab:0035"), true)

        assertThat(store.get(0, "keyboard:12ab:0034")).isFalse()
        assertThat(store.get(0, "keyboard:12ab:0035")).isTrue()
    }

    @Test
    fun set_appliesToEveryKey() {
        val store = preferences()
        store.set(0, listOf("a", "b", "c"), true)

        assertThat(store.entries(0)).containsExactly("a" to true, "b" to true, "c" to true)
            .inOrder()
    }

    @Test
    fun set_secondInstanceOnSameDirectory_readsValue() {
        preferences().set(0, listOf("keyboard:12ab:0034"), false)

        assertThat(preferences().get(0, "keyboard:12ab:0034")).isFalse()
    }

    @Test
    fun set_usersAreIsolated() {
        val store = preferences()
        store.set(0, listOf("keyboard:12ab:0034"), false)
        store.set(10, listOf("keyboard:12ab:0034"), true)

        assertThat(store.get(0, "keyboard:12ab:0034")).isFalse()
        assertThat(store.get(10, "keyboard:12ab:0034")).isTrue()
        assertThat(store.get(11, "keyboard:12ab:0034")).isNull()
        assertThat(temporaryFolder.root.list()!!.toList()).containsExactly(
            "desktop_accessory_preferences_0.json", "desktop_accessory_preferences_10.json")
    }

    @Test
    fun set_overMaxEntries_evictsOldest() {
        val store = preferences()
        for (i in 1..MAX_ENTRIES + 1) store.set(0, listOf("key$i"), true)

        assertThat(store.get(0, "key1")).isNull()
        assertThat(store.get(0, "key2")).isTrue()
        assertThat(store.get(0, "key${MAX_ENTRIES + 1}")).isTrue()
        assertThat(store.entries(0)).hasSize(MAX_ENTRIES)
        assertThat(preferences().entries(0)).hasSize(MAX_ENTRIES)
    }

    @Test
    fun set_existingKeyWithNewValue_savesItFromEviction() {
        val store = preferences()
        for (i in 1..MAX_ENTRIES) store.set(0, listOf("key$i"), true)
        store.set(0, listOf("key1"), false)
        store.set(0, listOf("extra"), true)

        assertThat(store.get(0, "key1")).isFalse()
        assertThat(store.get(0, "key2")).isNull()
        assertThat(store.entries(0)).hasSize(MAX_ENTRIES)
        assertThat(store.entries(0).last()).isEqualTo("extra" to true)
    }

    @Test
    fun set_sameValue_doesNotWriteOrReorder() {
        val writes = java.util.ArrayDeque<Runnable>()
        val store = DesktopAccessoryPreferences(temporaryFolder.root, Executor { writes.add(it) })
        store.set(0, listOf("a", "b"), true)
        while (writes.isNotEmpty()) writes.removeFirst().run()

        store.set(0, listOf("a"), true)

        assertThat(writes).isEmpty()
        assertThat(store.entries(0).map { it.first }).containsExactly("a", "b").inOrder()
    }

    @Test
    fun set_coalescesPendingWrites() {
        val writes = java.util.ArrayDeque<Runnable>()
        val store = DesktopAccessoryPreferences(temporaryFolder.root, Executor { writes.add(it) })
        store.set(0, listOf("a"), true)
        store.set(0, listOf("b"), false)

        assertThat(writes.size).isEqualTo(1)
        writes.removeFirst().run()
        assertThat(preferences().entries(0)).containsExactly("a" to true, "b" to false).inOrder()
    }

    @Test
    fun corruptFile_readsAsEmpty_andNextSetWorks() {
        File(temporaryFolder.root, "desktop_accessory_preferences_0.json").writeText("invalid json")
        val store = preferences()

        assertThat(store.entries(0)).isEmpty()
        store.set(0, listOf("keyboard:12ab:0034"), false)

        assertThat(preferences().get(0, "keyboard:12ab:0034")).isFalse()
    }

    @Test
    fun unknownVersion_readsAsEmpty() {
        File(temporaryFolder.root, "desktop_accessory_preferences_0.json").writeText(
            """{"version":2,"entries":[{"key":"a","enabled":true}]}""")

        assertThat(preferences().get(0, "a")).isNull()
    }

    @Test
    fun malformedEntries_areSkipped() {
        File(temporaryFolder.root, "desktop_accessory_preferences_0.json").writeText(
            """{"version":1,"entries":[{"key":"a","enabled":true},{"enabled":true},""" +
                """{"key":"b"},{"key":"c","enabled":"yes"},{"key":5,"enabled":true},"x",""" +
                """{"key":"d","enabled":false}]}""")

        assertThat(preferences().entries(0)).containsExactly("a" to true, "d" to false).inOrder()
    }

    @Test
    fun oversizedFile_keepsNewestEntries() {
        val entries = (1..MAX_ENTRIES + 3).joinToString(",") { """{"key":"k$it","enabled":true}""" }
        File(temporaryFolder.root, "desktop_accessory_preferences_0.json").writeText(
            """{"version":1,"entries":[$entries]}""")
        val store = preferences()

        assertThat(store.entries(0)).hasSize(MAX_ENTRIES)
        assertThat(store.get(0, "k3")).isNull()
        assertThat(store.get(0, "k4")).isTrue()
    }

    @Test
    fun nullFile_worksInMemory() {
        val store = DesktopAccessoryPreferences({ null }, Executor { it.run() })
        store.set(0, listOf("a"), true)

        assertThat(store.get(0, "a")).isTrue()
        assertThat(temporaryFolder.root.list()).isEmpty()
    }

    @Test
    fun failedWrite_keepsMemoryValue() {
        val blocker = temporaryFolder.newFile("blocker")
        val store = DesktopAccessoryPreferences(
            { File(blocker, "desktop_accessory_preferences_$it.json") }, Executor { it.run() })

        store.set(0, listOf("a"), false)

        assertThat(store.get(0, "a")).isFalse()
    }

    @Test
    fun keyboardKey_usesVendorAndProductIds() {
        assertThat(DesktopAccessoryPreferences.keyboardKey(0x12ab, 0x34, "abc"))
            .isEqualTo("keyboard:12ab:0034")
        assertThat(DesktopAccessoryPreferences.keyboardKey(0x12ab, 0x34, null))
            .isEqualTo("keyboard:12ab:0034")
    }

    @Test
    fun keyboardKey_withoutIds_usesDescriptor() {
        assertThat(DesktopAccessoryPreferences.keyboardKey(0, 0, "abc")).isEqualTo("keyboard:abc")
        assertThat(DesktopAccessoryPreferences.keyboardKey(0, 0, "")).isNull()
        assertThat(DesktopAccessoryPreferences.keyboardKey(0, 0, null)).isNull()
    }

    @Test
    fun displayKey_isStableHashOfUniqueId() {
        val key = DesktopAccessoryPreferences.displayKey(Display.TYPE_EXTERNAL, "local:1")!!

        assertThat(key).matches("display:[0-9a-f]{16}")
        assertThat(DesktopAccessoryPreferences.displayKey(Display.TYPE_EXTERNAL, "local:1"))
            .isEqualTo(key)
        assertThat(DesktopAccessoryPreferences.displayKey(Display.TYPE_EXTERNAL, "local:2"))
            .isNotEqualTo(key)
    }

    @Test
    fun displayKey_wifiDisplay_doesNotContainAddress() {
        val key = DesktopAccessoryPreferences
            .displayKey(Display.TYPE_WIFI, "wifi:aa:bb:cc:dd:ee:ff")!!

        assertThat(key).matches("display:[0-9a-f]{16}")
        assertThat(key).doesNotContain("aa:bb")
    }

    @Test
    fun displayKey_otherTypesAndMissingIds_returnNull() {
        assertThat(DesktopAccessoryPreferences.displayKey(Display.TYPE_INTERNAL, "local:1"))
            .isNull()
        assertThat(DesktopAccessoryPreferences.displayKey(Display.TYPE_VIRTUAL, "virtual:1"))
            .isNull()
        assertThat(DesktopAccessoryPreferences.displayKey(Display.TYPE_EXTERNAL, null)).isNull()
        assertThat(DesktopAccessoryPreferences.displayKey(Display.TYPE_EXTERNAL, "")).isNull()
    }
}
