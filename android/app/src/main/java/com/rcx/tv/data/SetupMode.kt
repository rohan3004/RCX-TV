package com.rcx.tv.data

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey

/**
 * How this device gets its Jio sign-in (the persisted `setup_mode` setting). `null` = not chosen yet.
 * UI and logic use these constants and [isServerBacked]; no other file spells a mode string.
 */
object SetupMode {
    /** OTP sign-in with the user's own Jio number. */
    const val PHONE = "phone"
    /** Credentials pulled from a self-hosted server (URL + access code). */
    const val SERVER = "server"
    /** Credentials pulled from the built-in server list with just an access code. */
    const val CODE = "code"

    /** Value written by versions before the rebrand; read as [CODE] and rewritten once by [Migration]. */
    internal const val LEGACY_CODE = "jtv"

    /** Maps a stored value to its current spelling (`"jtv"` -> [CODE]); anything else is unchanged. */
    fun normalize(stored: String?): String? = if (stored == LEGACY_CODE) CODE else stored

    /** True when the Jio credentials come from a server, so the server owns refresh and expiry. */
    fun isServerBacked(mode: String?): Boolean = mode == SERVER || mode == CODE

    /** One-time DataStore migration: rewrites a stored `"jtv"` as `"code"`. Never writes `"jtv"` again. */
    internal object Migration : DataMigration<Preferences> {
        private val KEY = stringPreferencesKey("setup_mode")

        override suspend fun shouldMigrate(currentData: Preferences): Boolean = currentData[KEY] == LEGACY_CODE

        override suspend fun migrate(currentData: Preferences): Preferences =
            currentData.toMutablePreferences().apply { this[KEY] = CODE }

        override suspend fun cleanUp() {}
    }
}
