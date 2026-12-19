package mihon.core.migration.migrations

import eu.kanade.tachiyomi.network.NetworkPreferences
import mihon.core.migration.Migration
import mihon.core.migration.MigrationContext

/**
 * Mullvad's public DoH endpoint is gone. Reset the old provider id (9) so affected installs fall
 * back to system DNS instead of keeping a value that is no longer offered in the settings list.
 */
class RemoveMullvadDohMigration : Migration {
    override val version = 184f

    override suspend fun invoke(migrationContext: MigrationContext): Boolean {
        val preferences = migrationContext.get<NetworkPreferences>() ?: return false
        val provider = preferences.dohProvider()
        if (provider.get() == REMOVED_MULLVAD_DOH) {
            provider.delete()
        }
        return true
    }

    private companion object {
        const val REMOVED_MULLVAD_DOH = 9
    }
}
