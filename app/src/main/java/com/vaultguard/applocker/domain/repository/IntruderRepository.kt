package com.vaultguard.applocker.domain.repository

import com.vaultguard.applocker.domain.model.AuthMethod
import com.vaultguard.applocker.domain.model.IntruderLog
import kotlinx.coroutines.flow.Flow

interface IntruderRepository {
    val logs: Flow<List<IntruderLog>>

    suspend fun recordIntruder(
        packageName: String,
        appLabel: String,
        failedAttemptCount: Int,
        authMethodUsed: AuthMethod,
        encryptedPhotoPath: String?
    ): Long

    suspend fun deleteLog(logId: Long)
    suspend fun clearAllLogs()
    suspend fun readDecryptedPhotoBytes(encryptedPhotoPath: String): ByteArray?
}
