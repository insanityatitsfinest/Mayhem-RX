package com.rflab.radio.service

import android.app.Service
import android.content.Intent
import android.os.IBinder

class RadioService : Service() {
    override fun onBind(i: Intent?): IBinder? = null
}
