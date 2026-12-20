package com.vaultguard.applocker.ui.main.viewmodel

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vaultguard.applocker.domain.model.IntruderLog
import com.vaultguard.applocker.domain.repository.IntruderRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class IntruderViewModel(
    private val intruderRepository: IntruderRepository
) : ViewModel() {

    val logs: StateFlow<List<IntruderLog>> = intruderRepository.logs
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    suspend fun loadDecryptedImage(path: String): ImageBitmap? {
        return withContext(Dispatchers.IO) {
            val plainBytes = intruderRepository.readDecryptedPhotoBytes(path) ?: return@withContext null
            try {
                BitmapFactory.decodeByteArray(plainBytes, 0, plainBytes.size)?.asImageBitmap()
            } finally {
                plainBytes.fill(0)
            }
        }
    }

    fun deleteLog(logId: Long) {
        viewModelScope.launch {
            intruderRepository.deleteLog(logId)
        }
    }

    fun clearAllLogs() {
        viewModelScope.launch {
            intruderRepository.clearAllLogs()
        }
    }

    class Factory(
        private val intruderRepository: IntruderRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return IntruderViewModel(intruderRepository) as T
        }
    }
}
