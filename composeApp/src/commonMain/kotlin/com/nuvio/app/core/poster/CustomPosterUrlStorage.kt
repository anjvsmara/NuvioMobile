package com.nuvio.app.core.poster

internal expect object CustomPosterUrlStorage {
    fun loadPattern(): String?
    fun savePattern(pattern: String?)
    fun loadEnabledScreens(): Set<String>?
    fun saveEnabledScreens(keys: Set<String>?)
    fun loadExtraSurfaceRecord(ownerKey: String): Set<String>?
    fun saveExtraSurfaceRecord(ownerKey: String, record: Set<String>?)
}
