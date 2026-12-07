package com.rcx.tv.data

import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupModeTest {
    private val key = stringPreferencesKey("setup_mode")

    @Test fun legacyValueReadsAsCode() {
        assertEquals(SetupMode.CODE, SetupMode.normalize("jtv"))
        assertEquals("code", SetupMode.CODE)
    }

    @Test fun otherValuesUnchanged() {
        assertNull(SetupMode.normalize(null))
        assertEquals(SetupMode.PHONE, SetupMode.normalize("phone"))
        assertEquals(SetupMode.SERVER, SetupMode.normalize("server"))
        assertEquals(SetupMode.CODE, SetupMode.normalize("code"))
    }

    @Test fun serverBacked() {
        assertTrue(SetupMode.isServerBacked(SetupMode.SERVER))
        assertTrue(SetupMode.isServerBacked(SetupMode.CODE))
        assertFalse(SetupMode.isServerBacked(SetupMode.PHONE))
        assertFalse(SetupMode.isServerBacked(null))
    }

    @Test fun migrationRewritesLegacyOnce() = runBlocking {
        val legacy = preferencesOf(key to "jtv")
        assertTrue(SetupMode.Migration.shouldMigrate(legacy))
        val migrated = SetupMode.Migration.migrate(legacy)
        assertEquals("code", migrated[key])
        assertFalse(SetupMode.Migration.shouldMigrate(migrated))
        assertFalse(SetupMode.Migration.shouldMigrate(emptyPreferences()))
        assertFalse(SetupMode.Migration.shouldMigrate(preferencesOf(key to "server")))
    }
}
