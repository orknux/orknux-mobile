package io.mszymanski.orknux.mobile

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.mszymanski.orknux.mobile.shell.Opening
import io.mszymanski.orknux.mobile.shell.OrknuxRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val session = (application as OrknuxApp).session
        // Started from a notification, and not brought back from the recent apps with the same old intent.
        if (savedInstanceState == null) Opening.take(intent)
        setContent { OrknuxRoot(session) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Opening.take(intent)
    }
}
