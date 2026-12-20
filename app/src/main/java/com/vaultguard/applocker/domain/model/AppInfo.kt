package com.vaultguard.applocker.domain.model

enum class AppFilter {
    ALL,
    LOCKED,
    UNLOCKED,
    SYSTEM
}

data class AppInfo(
    val packageName: String,
    val label: String,
    val isSystemApp: Boolean,
    val isLocked: Boolean,
    val categoryName: String = ""
)
