package com.rflab.radio

import android.app.Application
import com.rflab.radio.service.Journals
import java.io.File

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Journals.tidy(this)
        // What a killed test was still writing: without its side file nobody can read it. No test can be running yet
        File(getExternalFilesDir(null) ?: filesDir, "recordings").listFiles { f -> f.name.startsWith(".") && f.name.endsWith(".part") }?.forEach { it.delete() }
    }
}
