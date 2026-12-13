package com.phonebond.database

import android.content.Context
import android.util.Base64
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.aead.AeadKeyTemplates
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import com.phonebond.core.security.DeviceIdentity
import com.phonebond.core.security.PhoneBondCrypto
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File
import java.security.GeneralSecurityException
import java.security.SecureRandom

class EncryptedDatabaseProvider(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private val identityPreferences = appContext.getSharedPreferences(
        IDENTITY_PREFERENCES,
        Context.MODE_PRIVATE
    )
    private val identityId = loadOrCreateDeviceId()

    private val encryptionKeyset = loadKeyset(
        ENCRYPTION_KEYSET_NAME,
        com.google.crypto.tink.hybrid.HybridKeyTemplates.ECIES_P256_HKDF_HMAC_SHA256_AES128_GCM
    )
    private val signingKeyset = loadKeyset(
        SIGNING_KEYSET_NAME,
        com.google.crypto.tink.signature.SignatureKeyTemplates.ECDSA_P256
    )
    private val localAeadKeyset = loadKeyset(
        LOCAL_AEAD_KEYSET_NAME,
        AeadKeyTemplates.AES256_GCM
    )

    val deviceIdentity: DeviceIdentity = DeviceIdentity.fromKeysets(
        deviceId = identityId,
        keyVersion = identityPreferences.getInt(KEY_VERSION, 1),
        encryptionKeyset = encryptionKeyset,
        signingKeyset = signingKeyset
    )

    val localAead: Aead = localAeadKeyset.getPrimitive(Aead::class.java)

    private val databasePassphrase = getOrCreateDatabasePassphrase(localAead)

    val database: PhoneBondDatabase = run {
        System.loadLibrary("sqlcipher")
        Room.databaseBuilder(
            appContext,
            PhoneBondDatabase::class.java,
            DATABASE_NAME
        )
            .openHelperFactory(SupportOpenHelperFactory(databasePassphrase))
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
            .build()
    }

    init {
        require(identityPreferences.getInt(KEY_VERSION, 1) > 0) {
            "Stored device key version is invalid"
        }
    }

    override fun close() {
        database.close()
        databasePassphrase.fill(0)
    }

    private fun loadKeyset(
        keysetName: String,
        template: com.google.crypto.tink.proto.KeyTemplate
    ): KeysetHandle {
        PhoneBondCrypto.register()
        return AndroidKeysetManager.Builder()
            .withSharedPref(appContext, keysetName, KEYSET_PREFERENCES)
            .withMasterKeyUri(ANDROID_KEYSTORE_MASTER_KEY_URI)
            .withKeyTemplate(template)
            .build()
            .keysetHandle
    }

    private fun loadOrCreateDeviceId(): String {
        identityPreferences.getString(DEVICE_ID, null)?.let { return it }
        val deviceId = java.util.UUID.randomUUID().toString()
        val stored = identityPreferences.edit().putString(DEVICE_ID, deviceId).commit()
        if (!stored) throw IllegalStateException("Could not persist the device identifier")
        return deviceId
    }

    private fun getOrCreateDatabasePassphrase(aead: Aead): ByteArray {
        val preferences = appContext.getSharedPreferences(
            DATABASE_PREFERENCES,
            Context.MODE_PRIVATE
        )
        val wrapped = preferences.getString(DATABASE_KEY, null)
        if (wrapped != null) {
            val encryptedPassphrase = Base64.decode(wrapped, Base64.NO_WRAP)
            val passphrase = aead.decrypt(encryptedPassphrase, DATABASE_KEY_AAD)
            if (passphrase.size != DATABASE_PASSPHRASE_BYTES) {
                passphrase.fill(0)
                throw GeneralSecurityException("Stored database key has an invalid size")
            }
            return passphrase
        }

        if (appContext.getDatabasePath(DATABASE_NAME).exists()) {
            throw GeneralSecurityException("Database exists but its wrapped key is missing")
        }

        val passphrase = ByteArray(DATABASE_PASSPHRASE_BYTES).also {
            SecureRandom().nextBytes(it)
        }
        try {
            val ciphertext = aead.encrypt(passphrase, DATABASE_KEY_AAD)
            val persisted = preferences.edit()
                .putString(DATABASE_KEY, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
                .commit()
            if (!persisted) throw IllegalStateException("Could not persist the wrapped database key")
            return passphrase
        } catch (failure: Exception) {
            passphrase.fill(0)
            throw failure
        }
    }

    companion object {
        private const val DATABASE_NAME = "phonebond.db"
        private const val IDENTITY_PREFERENCES = "phonebond_identity"
        private const val KEYSET_PREFERENCES = "phonebond_keysets"
        private const val DATABASE_PREFERENCES = "phonebond_database_key"
        private const val DEVICE_ID = "device_id"
        private const val KEY_VERSION = "key_version"
        private const val DATABASE_KEY = "wrapped_database_key"
        private const val DATABASE_PASSPHRASE_BYTES = 32
        private const val ENCRYPTION_KEYSET_NAME = "device_encryption_v1"
        private const val SIGNING_KEYSET_NAME = "device_signing_v1"
        private const val LOCAL_AEAD_KEYSET_NAME = "local_aead_v1"
        private const val ANDROID_KEYSTORE_MASTER_KEY_URI =
            "android-keystore://com.phonebond.keyset.master"
        private val DATABASE_KEY_AAD = "PhoneBond/database-key/v1".toByteArray()
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sync_queue` (" +
                        "`messageId` TEXT NOT NULL, `recipientDeviceId` TEXT NOT NULL, " +
                        "`envelopeBytesBase64` TEXT NOT NULL, `metadataBytesBase64` TEXT NOT NULL, " +
                        "`state` TEXT NOT NULL, `attemptCount` INTEGER NOT NULL, " +
                        "`nextAttemptEpochMs` INTEGER NOT NULL, `expiresAtEpochMs` INTEGER NOT NULL, " +
                        "`lastErrorSafe` TEXT, `createdAtEpochMs` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`messageId`))"
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_sync_queue_recipientDeviceId_state` " +
                        "ON `sync_queue` (`recipientDeviceId`, `state`)"
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_sync_queue_expiresAtEpochMs` " +
                        "ON `sync_queue` (`expiresAtEpochMs`)"
                )
            }
        }
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `paired_devices` (" +
                        "`deviceId` TEXT NOT NULL, `displayName` TEXT NOT NULL, " +
                        "`keyVersion` INTEGER NOT NULL, `hybridKeysetBase64` TEXT NOT NULL, " +
                        "`signingKeysetBase64` TEXT NOT NULL, `safetyNumber` TEXT NOT NULL, " +
                        "`pairedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`deviceId`))"
                )
            }
        }
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `accepted_messages` (" +
                        "`senderDeviceId` TEXT NOT NULL, `messageId` TEXT NOT NULL, " +
                        "`expiresAtEpochMs` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`senderDeviceId`, `messageId`))"
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_accepted_messages_expiresAtEpochMs` " +
                        "ON `accepted_messages` (`expiresAtEpochMs`)"
                )
            }
        }
    }
}
