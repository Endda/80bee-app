package com.eightbee.app

import android.app.Application
import com.eightbee.app.features.BackgroundOperationCoordinator
import kotlinx.coroutines.sync.Mutex

class EightBeeApplication : Application() {
    val backgroundOperations = BackgroundOperationCoordinator()

    /** Held by whichever part of 80bee is changing a phone, the app or its Quick Settings tile. */
    val commandLock = Mutex()
}
