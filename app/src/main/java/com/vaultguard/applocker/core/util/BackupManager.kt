package com.vaultguard.applocker.core.util

import com.vaultguard.applocker.core.crypto.CredentialHasher
import com.vaultguard.applocker.domain.model.AuthMethod
import com.vaultguard.applocker.domain.model.DisguiseMode
import com.vaultguard.applocker.domain.model.LockProfile
import com.vaultguard.applocker.domain.model.ProfilePreset
import com.vaultguard.applocker.domain.model.ReLockMode
import com.vaultguard.applocker.domain.model.ReLockPolicy
import com.vaultguard.applocker.domain.model.ScheduleWindow
import com.vaultguard.applocker.domain.model.ThemeMode
import com.vaultguard.applocker.domain.model.VaultSettings
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import java.time.DayOfWeek
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class BackupEnvelope(
    val format: String = "vaultguard-backup",
    val version: Int = 1,
    val kdf: String = "pbkdf2-hmac-sha256",
    val iterations: Int = CredentialHasher.DEFAULT_ITERATIONS,
    val saltBase64: String,
    val ivBase64: String,
    val ciphertextBase64: String
)

@Serializable
data class BackupScheduleDto(
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int,
    val daysOfWeek: List<String>,
    val isEnabled: Boolean
)

@Serializable
data class BackupProfileDto(
    val name: String,
    val preset: String,
    val isManuallyActive: Boolean,
    val appPackages: List<String>,
    val schedules: List<BackupScheduleDto>
)

@Serializable
data class BackupSettingsDto(
    val protectionEnabled: Boolean = true,
    val primaryAuthMethod: String,
    val pinLength: Int,
    val biometricEnabled: Boolean,
    val scrambleKeypad: Boolean,
    val invisiblePatternLine: Boolean,
    val fakeCrashMode: Boolean,
    val intruderSelfieEnabled: Boolean,
    val intruderAttemptThreshold: Int,
    val protectSystemSettings: Boolean,
    val protectUninstall: Boolean = false,
    val lockVaultGuardOnLaunch: Boolean,
    val overlayShieldEnabled: Boolean,
    val reLockMode: String,
    val gracePeriodSeconds: Int,
    val themeMode: String,
    val disguiseMode: String
)

@Serializable
data class BackupPayload(
    val schemaVersion: Int = 1,
    val exportedAtEpochMs: Long,
    val lockedPackages: List<String>,
    val profiles: List<BackupProfileDto>,
    val settings: BackupSettingsDto,
    val encodedPinRecord: String? = null,
    val encodedPatternRecord: String? = null
)

data class RestoredBackupData(
    val lockedPackages: Set<String>,
    val profiles: List<LockProfile>,
    val settings: VaultSettings,
    val encodedPinRecord: String?,
    val encodedPatternRecord: String?
)

/**
 * Portable AES-256-GCM + PBKDF2-HMAC-SHA256 encrypted JSON backup/restore engine.
 * Never embeds hardware-bound Android Keystore keys or intruder photos.
 */
class BackupManager {

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    private val secureRandom = SecureRandom()

    fun exportEncryptedBackup(
        passphrase: CharArray,
        lockedPackages: Set<String>,
        profiles: List<LockProfile>,
        settings: VaultSettings,
        encodedPinRecord: String?,
        encodedPatternRecord: String?
    ): String {
        require(passphrase.size >= 8) { "Backup passphrase must be at least 8 characters" }
        val payload = BackupPayload(
            exportedAtEpochMs = System.currentTimeMillis(),
            lockedPackages = lockedPackages.sorted(),
            profiles = profiles.map { profile ->
                BackupProfileDto(
                    name = profile.name,
                    preset = profile.preset.name,
                    isManuallyActive = profile.isManuallyActive,
                    appPackages = profile.appPackages.sorted(),
                    schedules = profile.schedules.map { s ->
                        BackupScheduleDto(
                            startHour = s.startHour,
                            startMinute = s.startMinute,
                            endHour = s.endHour,
                            endMinute = s.endMinute,
                            daysOfWeek = s.daysOfWeek.map { it.name },
                            isEnabled = s.isEnabled
                        )
                    }
                )
            },
            settings = BackupSettingsDto(
                protectionEnabled = settings.protectionEnabled,
                primaryAuthMethod = settings.primaryAuthMethod.name,
                pinLength = settings.pinLength,
                biometricEnabled = settings.biometricEnabled,
                scrambleKeypad = settings.scrambleKeypad,
                invisiblePatternLine = settings.invisiblePatternLine,
                fakeCrashMode = settings.fakeCrashMode,
                intruderSelfieEnabled = settings.intruderSelfieEnabled,
                intruderAttemptThreshold = settings.intruderAttemptThreshold,
                protectSystemSettings = settings.protectSystemSettings,
                protectUninstall = settings.protectUninstall,
                lockVaultGuardOnLaunch = settings.lockVaultGuardOnLaunch,
                overlayShieldEnabled = settings.overlayShieldEnabled,
                reLockMode = settings.reLockPolicy.mode.name,
                gracePeriodSeconds = settings.reLockPolicy.gracePeriodSeconds,
                themeMode = settings.themeMode.name,
                disguiseMode = settings.disguiseMode.name
            ),
            encodedPinRecord = encodedPinRecord,
            encodedPatternRecord = encodedPatternRecord
        )

        val plainBytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
        val salt = CredentialHasher.generateSalt(32)
        val iv = ByteArray(12).also { secureRandom.nextBytes(it) }
        val derivedKey = CredentialHasher.deriveAesKey(passphrase, salt, CredentialHasher.DEFAULT_ITERATIONS)

        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(derivedKey, "AES"),
                GCMParameterSpec(128, iv)
            )
            val ciphertext = cipher.doFinal(plainBytes)
            val envelope = BackupEnvelope(
                saltBase64 = Base64.getEncoder().encodeToString(salt),
                ivBase64 = Base64.getEncoder().encodeToString(iv),
                ciphertextBase64 = Base64.getEncoder().encodeToString(ciphertext)
            )
            json.encodeToString(envelope)
        } finally {
            passphrase.fill('\u0000')
            plainBytes.fill(0)
            derivedKey.fill(0)
            salt.fill(0)
            iv.fill(0)
        }
    }

    fun importEncryptedBackup(passphrase: CharArray, envelopeJson: String): RestoredBackupData {
        require(passphrase.isNotEmpty()) { "Passphrase is required" }
        val envelope = json.decodeFromString<BackupEnvelope>(envelopeJson)
        require(envelope.format == "vaultguard-backup" && envelope.version == 1) {
            "Unsupported backup file format"
        }
        require(envelope.iterations in 10_000..2_000_000) {
            "Invalid backup KDF iteration count"
        }

        val salt = Base64.getDecoder().decode(envelope.saltBase64)
        val iv = Base64.getDecoder().decode(envelope.ivBase64)
        val ciphertext = Base64.getDecoder().decode(envelope.ciphertextBase64)
        val derivedKey = CredentialHasher.deriveAesKey(passphrase, salt, envelope.iterations)
        var plainBytes: ByteArray? = null

        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(derivedKey, "AES"),
                GCMParameterSpec(128, iv)
            )
            plainBytes = cipher.doFinal(ciphertext)
            val payload = json.decodeFromString<BackupPayload>(String(plainBytes, Charsets.UTF_8))
            val dto = payload.settings

            val settings = VaultSettings(
                protectionEnabled = dto.protectionEnabled,
                primaryAuthMethod = enumOrDefault(dto.primaryAuthMethod, AuthMethod.PIN),
                pinLength = dto.pinLength.coerceIn(4, 6),
                biometricEnabled = dto.biometricEnabled,
                scrambleKeypad = dto.scrambleKeypad,
                invisiblePatternLine = dto.invisiblePatternLine,
                fakeCrashMode = dto.fakeCrashMode,
                intruderSelfieEnabled = dto.intruderSelfieEnabled,
                intruderAttemptThreshold = dto.intruderAttemptThreshold.coerceIn(1, 10),
                protectSystemSettings = dto.protectSystemSettings,
                protectUninstall = dto.protectUninstall,
                lockVaultGuardOnLaunch = dto.lockVaultGuardOnLaunch,
                overlayShieldEnabled = dto.overlayShieldEnabled,
                reLockPolicy = ReLockPolicy(
                    mode = enumOrDefault(dto.reLockMode, ReLockMode.IMMEDIATE),
                    gracePeriodSeconds = dto.gracePeriodSeconds.coerceIn(5, 3600)
                ),
                themeMode = enumOrDefault(dto.themeMode, ThemeMode.SYSTEM),
                disguiseMode = enumOrDefault(dto.disguiseMode, DisguiseMode.DEFAULT),
                isCredentialConfigured = !payload.encodedPinRecord.isNullOrBlank() ||
                    !payload.encodedPatternRecord.isNullOrBlank()
            )

            val profiles = payload.profiles.map { p ->
                LockProfile(
                    id = 0L,
                    name = p.name,
                    preset = enumOrDefault(p.preset, ProfilePreset.CUSTOM),
                    isManuallyActive = p.isManuallyActive,
                    appPackages = p.appPackages.toSet(),
                    schedules = p.schedules.map { s ->
                        ScheduleWindow(
                            id = 0L,
                            profileId = 0L,
                            startHour = s.startHour.coerceIn(0, 23),
                            startMinute = s.startMinute.coerceIn(0, 59),
                            endHour = s.endHour.coerceIn(0, 23),
                            endMinute = s.endMinute.coerceIn(0, 59),
                            daysOfWeek = s.daysOfWeek.mapNotNull { runCatching { DayOfWeek.valueOf(it) }.getOrNull() }.toSet(),
                            isEnabled = s.isEnabled
                        )
                    },
                    createdAtEpochMs = payload.exportedAtEpochMs
                )
            }

            RestoredBackupData(
                lockedPackages = payload.lockedPackages.toSet(),
                profiles = profiles,
                settings = settings,
                encodedPinRecord = payload.encodedPinRecord,
                encodedPatternRecord = payload.encodedPatternRecord
            )
        } finally {
            passphrase.fill('\u0000')
            plainBytes?.fill(0)
            derivedKey.fill(0)
            salt.fill(0)
            iv.fill(0)
        }
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String, default: T): T {
        return try {
            enumValueOf<T>(name)
        } catch (_: IllegalArgumentException) {
            default
        }
    }
}
