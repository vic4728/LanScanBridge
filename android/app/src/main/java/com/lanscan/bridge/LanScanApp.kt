package com.lanscan.bridge

import android.app.Application
import android.content.Context
import com.lanscan.bridge.data.ScanFeedbackService
import com.lanscan.bridge.data.SettingsStore
import com.lanscan.bridge.data.db.AppDatabase
import com.lanscan.bridge.data.db.KnownHostDao
import com.lanscan.bridge.data.db.ScanDao
import com.lanscan.bridge.net.BridgeClient
import com.lanscan.bridge.net.DiscoveryManager
import com.lanscan.bridge.net.UpdateClient

/** Application-wide singletons: SQLite database, settings, feedback and network managers. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: AppDatabase = AppDatabase.build(appContext)
    val scanDao: ScanDao = database.scanDao()
    val knownHostDao: KnownHostDao = database.knownHostDao()
    val settingsStore: SettingsStore = SettingsStore(appContext)
    val feedback: ScanFeedbackService = ScanFeedbackService(appContext)

    val bridgeClient: BridgeClient = BridgeClient(
        knownHostDao = knownHostDao,
        deviceId = settingsStore.deviceId,
        deviceNameProvider = { settingsStore.deviceName },
        appVersion = BuildConfig.VERSION_NAME,
    )

    val discovery: DiscoveryManager = DiscoveryManager(settingsStore)
    val updateClient: UpdateClient = UpdateClient()
}

class LanScanApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
