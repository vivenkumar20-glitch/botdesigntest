package com.vaultguard.applocker.data.repository

import com.vaultguard.applocker.core.crypto.KeystoreCryptoManager
import com.vaultguard.applocker.data.local.db.IntruderLogDao
import com.vaultguard.applocker.data.local.db.IntruderLogEntity
import com.vaultguard.applocker.domain.model.AuthMethod
import com.vaultguard.applocker.domain.model.IntruderLog
import com.vaultguard.applocker.domain.repository.IntruderRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

class IntruderRepositoryImpl(
    private val intruderLogDao: IntruderLogDao,
    private val cryptoManager: KeystoreCryptoManager
) : IntruderRepository {

    override val logs: Flow<List<IntruderLog>> =
        intruderLogDao.observeLogs()
            .map { rows ->
                rows.map { row ->
                    IntruderLog(
                        id = row.id,
                        packageName = row.packageName,
                        appLabel = row.appLabel,
                        timestampEpochMs = row.timestampEpochMs,
                        failedAttemptCount = row.failedAttemptCount,
                        authMethodUsed = row.authMethodUsed,
                        encryptedPhotoPath = row.encryptedPhotoPath
                    )
                }
            }
            .flowOn(Dispatchers.IO)

    override suspend fun recordIntruder(
        packageName: String,
        appLabel: String,
        failedAttemptCount: Int,
        authMethodUsed: AuthMethod,
        encryptedPhotoPath: String?
    ): Long = withContext(Dispatchers.IO) {
        intruderLogDao.insert(
            IntruderLogEntity(
                packageName = packageName,
                appLabel = appLabel,
                timestampEpochMs = System.currentTimeMillis(),
                failedAttemptCount = failedAttemptCount,
                authMethodUsed = authMethodUsed,
                encryptedPhotoPath = encryptedPhotoPath
            )
        )
    }

    override suspend fun deleteLog(logId: Long) {
        withContext(Dispatchers.IO) {
            val row = intruderLogDao.getById(logId)
            row?.encryptedPhotoPath?.let { path ->
                cryptoManager.secureDeleteFile(File(path))
            }
            intruderLogDao.deleteById(logId)
        }
    }

    override suspend fun clearAllLogs() {
        withContext(Dispatchers.IO) {
            intruderLogDao.getAll().forEach { row ->
                row.encryptedPhotoPath?.let { path ->
                    cryptoManager.secureDeleteFile(File(path))
                }
            }
            intruderLogDao.clearAll()
        }
    }

    override suspend fun readDecryptedPhotoBytes(encryptedPhotoPath: String): ByteArray? {
        return withContext(Dispatchers.IO) {
            cryptoManager.readEncryptedFile(File(encryptedPhotoPath))
        }
    }
}
