package com.example

import android.app.Application
import android.content.Context
import com.example.system.RunJournal

class PaperMatrixApplication : Application() {
    lateinit var journal: RunJournal
        private set

    override fun onCreate() {
        super.onCreate()
        journal = RunJournal(this)
        journal.installCrashRecorder()
        journal.event("启动进程 v${BuildConfig.VERSION_NAME}")
    }
}

internal val Context.runJournal: RunJournal
    get() = (applicationContext as PaperMatrixApplication).journal
