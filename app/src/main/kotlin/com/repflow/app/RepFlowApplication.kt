package com.repflow.app

import android.app.Application
import com.repflow.app.di.AppContainer

class RepFlowApplication : Application() {
    val container by lazy { AppContainer(this) }
}
