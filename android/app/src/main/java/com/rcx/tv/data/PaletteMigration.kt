package com.rcx.tv.data

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

/**
 * One-time move to the slate + azure palette: the old default accent "amber" may have been stored by earlier
 * builds, which would keep the old look. Clear it once so the new default (blue) applies; the user can still
 * pick amber again in Settings (after the flag is set it is never touched again).
 */
internal object PaletteMigration : DataMigration<Preferences> {
    private val ACCENT = stringPreferencesKey("accent")
    private val DONE = booleanPreferencesKey("palette_v2_done")

    override suspend fun shouldMigrate(currentData: Preferences): Boolean = currentData[DONE] != true

    override suspend fun migrate(currentData: Preferences): Preferences {
        val p = currentData.toMutablePreferences()
        if (p[ACCENT] == "amber") p.remove(ACCENT)
        p[DONE] = true
        return p.toPreferences()
    }

    override suspend fun cleanUp() {}
}
