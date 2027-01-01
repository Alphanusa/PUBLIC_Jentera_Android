package io.github.alphanusa.jentera

import android.app.Application
import io.github.alphanusa.jentera.core.Api
import io.github.alphanusa.jentera.core.httpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.HttpUrl.Companion.toHttpUrl

class JenteraApp : Application() {
    /** For work that must outlive the screen that started it. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val http by lazy { httpClient() }
    val store by lazy { Store(this) }
    val transfers by lazy { Transfers(this) }

    override fun onCreate() {
        super.onCreate()
        createChannels(this)
        TransferService.createChannel(this)
    }

    fun api(workspace: Workspace) = Api(workspace.address.toHttpUrl(), http, workspace.token)
}
