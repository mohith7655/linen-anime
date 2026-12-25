package com.noteflow.pad

import android.app.Application
import com.google.firebase.Firebase
import com.google.firebase.firestore.firestore
import com.google.firebase.firestore.firestoreSettings
import com.google.firebase.firestore.persistentCacheSettings
import com.noteflow.pad.data.FirebaseSyncRepository
import com.noteflow.pad.data.LocalStore
import com.noteflow.pad.engine.BeautifyEngine
import com.noteflow.pad.engine.DriveBackupManager

class NoteFlowApplication : Application() {
    lateinit var localStore: LocalStore
        private set
    lateinit var firebaseSync: FirebaseSyncRepository
        private set
    lateinit var driveBackup: DriveBackupManager
        private set
    lateinit var beautifyEngine: BeautifyEngine
        private set

    override fun onCreate() {
        super.onCreate()
        // Enable generous offline Firestore persistence (free Spark friendly)
        runCatching {
            val settings = firestoreSettings {
                setLocalCacheSettings(
                    persistentCacheSettings {
                        setSizeBytes(64L * 1024L * 1024L)
                    }
                )
            }
            Firebase.firestore.firestoreSettings = settings
        }

        localStore = LocalStore(this)
        localStore.ensureSeedData()
        firebaseSync = FirebaseSyncRepository(localStore)
        driveBackup = DriveBackupManager(this, localStore, firebaseSync::isBehind)
        beautifyEngine = BeautifyEngine(this)
    }
}
