package io.mszymanski.orknux.mobile

import android.app.Application
import io.mszymanski.orknux.mobile.core.AppSession
import io.mszymanski.orknux.mobile.notify.BellWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class OrknuxApp : Application() {
    val session: AppSession by lazy { AppSession(this) }

    override fun onCreate() {
        super.onCreate()
        // The bell is asked while somebody is signed in, and not a moment after they sign out.
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            session.client.collect { bell(it != null) }
        }
    }

    /** Starts or stops asking the bell in the background, as the session and the Options switch say. */
    fun bell(signedIn: Boolean = session.client.value != null) {
        if (signedIn && session.notifications) BellWorker.start(this) else BellWorker.stop(this)
    }
}
