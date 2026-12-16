package xyz.lucifer11.neoread.network

import okhttp3.OkHttpClient
import xyz.lucifer11.neoread.data.prefs.ReaderSettings
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

object HttpClients {
    const val DEFAULT_USER_AGENT = "DroidNeoRead/1.0 (0xFD; Android) OkHttp/4.12"

    fun buildStandardClient(settings: ReaderSettings): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
        applyProxy(builder, settings)
        return builder.build()
    }

    /**
     * Unbounded read timeout client for SSE AI token streams and arbitrarily large book/paper downloads.
     */
    fun buildStreamingClient(settings: ReaderSettings): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
        applyProxy(builder, settings)
        return builder.build()
    }

    private fun applyProxy(builder: OkHttpClient.Builder, settings: ReaderSettings) {
        val host = settings.httpProxyHost.trim()
        val port = settings.httpProxyPort
        if (host.isNotEmpty() && port in 1..65535) {
            builder.proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress(host, port)))
        }
    }
}
