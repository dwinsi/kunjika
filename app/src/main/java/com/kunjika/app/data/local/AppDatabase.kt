package com.kunjika.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.kunjika.app.core.security.VaultSession
import com.kunjika.app.data.local.blockchain.BlockDao
import com.kunjika.app.data.local.blockchain.BlockEntity
import com.kunjika.app.data.local.history.PasswordHistoryDao
import com.kunjika.app.data.local.history.PasswordHistoryEntity
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [PasswordEntity::class, PasswordHistoryEntity::class, BlockEntity::class],
    version = 6,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun passwordDao(): PasswordDao
    abstract fun historyDao(): PasswordHistoryDao
    abstract fun blockDao(): BlockDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null
        private const val DB_NAME = "kunjika_vault_v1.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `password_history` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`encryptedPassword` TEXT NOT NULL, " +
                        "`type` TEXT NOT NULL, " +
                        "`timestamp` INTEGER NOT NULL)"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `passwords` ADD COLUMN `expiryDays` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `passwords` ADD COLUMN `totpSecret` TEXT DEFAULT NULL")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `blockchain_ledger` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`previousHash` TEXT NOT NULL, " +
                        "`contentHash` TEXT NOT NULL, " +
                        "`action` TEXT NOT NULL, " +
                        "`timestamp` INTEGER NOT NULL, " +
                        "`signature` TEXT NOT NULL)"
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `passwords` ADD COLUMN `isHighSecurity` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6
        )

        /**
         * Opens (or returns the already open) SQLCipher database using the currently
         * unlocked Master [VaultSession] passphrase.
         *
         * Throws [IllegalStateException] if the vault is locked or in Duress/Decoy mode.
         */
        fun getUnlockedDatabase(context: Context): AppDatabase {
            if (!VaultSession.isMasterUnlocked) {
                throw IllegalStateException("Cannot open vault database while locked or in decoy mode.")
            }
            return INSTANCE ?: synchronized(this) {
                if (!VaultSession.isMasterUnlocked) {
                    throw IllegalStateException("Cannot open vault database while locked or in decoy mode.")
                }
                INSTANCE ?: run {
                    System.loadLibrary("sqlcipher")
                    val passphrase = VaultSession.copyDbPassphrase()
                        ?: throw IllegalStateException("Vault passphrase unavailable")
                    val factory = SupportOpenHelperFactory(passphrase)

                    Room.databaseBuilder(
                        context.applicationContext,
                        AppDatabase::class.java,
                        DB_NAME
                    )
                        .openHelperFactory(factory)
                        .addMigrations(*ALL_MIGRATIONS)
                        .build()
                        .also { INSTANCE = it }
                }
            }
        }

        /**
         * Closes the encrypted SQLite database and clears the cached singleton when the vault locks.
         */
        @Synchronized
        fun closeDatabase() {
            runCatching { INSTANCE?.close() }
            INSTANCE = null
        }
    }
}
