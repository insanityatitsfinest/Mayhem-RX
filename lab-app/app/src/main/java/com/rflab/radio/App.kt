package com.rflab.radio

import android.app.Application
import com.rflab.radio.service.Journals

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Journals.tidy(this)
    }
}
