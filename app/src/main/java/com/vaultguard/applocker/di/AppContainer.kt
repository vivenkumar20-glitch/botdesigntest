package com.vaultguard.applocker.di

import android.content.Context
import com.vaultguard.applocker.core.crypto.KeystoreCryptoManager
import com.vaultguard.applocker.core.fsm.LockStateMachine
import com.vaultguard.applocker.core.util.AppIconCache
import com.vaultguard.applocker.core.util.BackupManager
import com.vaultguard.applocker.core.util.DisguiseManager
import com.vaultguard.applocker.core.util.PackageExclusions
import com.vaultguard.applocker.core.util.PermissionChecker
import com.vaultguard.applocker.core.util.SelfieCaptureManager
import com.vaultguard.applocker.data.local.db.VaultGuardDatabase
import com.vaultguard.applocker.data.local.prefs.EncryptedPreferencesDataStore
import com.vaultguard.applocker.data.repository.AppLockRepositoryImpl
import com.vaultguard.applocker.data.repository.AuthRepositoryImpl
import com.vaultguard.applocker.data.repository.IntruderRepositoryImpl
import com.vaultguard.applocker.data.repository.ProfileRepositoryImpl
import com.vaultguard.applocker.data.repository.SettingsRepositoryImpl
import com.vaultguard.applocker.domain.repository.AppLockRepository
import com.vaultguard.applocker.domain.repository.AuthRepository
import com.vaultguard.applocker.domain.repository.IntruderRepository
import com.vaultguard.applocker.domain.repository.ProfileRepository
import com.vaultguard.applocker.domain.repository.SettingsRepository
import com.vaultguard.applocker.domain.usecase.EvaluateLockPolicyUseCase
import com.vaultguard.applocker.domain.usecase.VerifyCredentialUseCase
import com.vaultguard.applocker.engine.AppLockEngineCoordinator
import com.vaultguard.applocker.engine.LockOverlayController

/**
 * Explicit, zero-magic manual DI root attached to VaultGuardApp.
 * Guarantees a single consistent FSM and repository graph across Services, Receivers, and Activities.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val cryptoManager: KeystoreCryptoManager by lazy { KeystoreCryptoManager() }
    val database: VaultGuardDatabase by lazy { VaultGuardDatabase.create(appContext) }
    val encryptedPrefs: EncryptedPreferencesDataStore by lazy {
        EncryptedPreferencesDataStore(appContext, cryptoManager)
    }

    val packageExclusions: PackageExclusions by lazy { PackageExclusions(appContext) }
    val appIconCache: AppIconCache by lazy { AppIconCache(appContext) }
    val permissionChecker: PermissionChecker by lazy { PermissionChecker(appContext) }
    val disguiseManager: DisguiseManager by lazy { DisguiseManager(appContext) }
    val backupManager: BackupManager by lazy { BackupManager() }
    val selfieCaptureManager: SelfieCaptureManager by lazy {
        SelfieCaptureManager(appContext, cryptoManager)
    }

    val appLockRepository: AppLockRepository by lazy {
        AppLockRepositoryImpl(
            context = appContext,
            lockedAppDao = database.lockedAppDao(),
            profileDao = database.profileDao(),
            packageExclusions = packageExclusions
        )
    }

    val profileRepository: ProfileRepository by lazy {
        ProfileRepositoryImpl(database = database, profileDao = database.profileDao())
    }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepositoryImpl(prefs = encryptedPrefs)
    }

    val intruderRepository: IntruderRepository by lazy {
        IntruderRepositoryImpl(
            intruderLogDao = database.intruderLogDao(),
            cryptoManager = cryptoManager
        )
    }

    val authRepository: AuthRepository by lazy {
        AuthRepositoryImpl(prefs = encryptedPrefs, cryptoManager = cryptoManager)
    }

    val evaluateLockPolicyUseCase: EvaluateLockPolicyUseCase by lazy { EvaluateLockPolicyUseCase() }

    val verifyCredentialUseCase: VerifyCredentialUseCase by lazy {
        VerifyCredentialUseCase(
            authRepository = authRepository,
            settingsRepository = settingsRepository
        )
    }

    val lockStateMachine: LockStateMachine by lazy { LockStateMachine() }
    val lockOverlayController: LockOverlayController by lazy { LockOverlayController(appContext) }

    val engineCoordinator: AppLockEngineCoordinator by lazy {
        AppLockEngineCoordinator(
            context = appContext,
            appLockRepository = appLockRepository,
            profileRepository = profileRepository,
            settingsRepository = settingsRepository,
            authRepository = authRepository,
            intruderRepository = intruderRepository,
            evaluateLockPolicy = evaluateLockPolicyUseCase,
            packageExclusions = packageExclusions,
            stateMachine = lockStateMachine,
            overlayController = lockOverlayController
        )
    }
}
