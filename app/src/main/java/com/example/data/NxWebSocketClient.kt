package com.example.data

import com.example.protocol.C50cProtocol
import com.example.protocol.ParsedNxMessage
import com.example.protocol.SocketEndpoint
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

interface NxClientListener {
    fun onNxOpen(epoch: Long)
    fun onNxMessage(epoch: Long, message: ParsedNxMessage)
    fun onNxError(epoch: Long, message: String)
    fun onNxClosed(epoch: Long, reason: String?)
}

class NxWebSocketClient {
    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(C50cProtocol.NX_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(10, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var webSocket: WebSocket? = null
    @Volatile
    private var activeEpoch: Long = 0L
    @Volatile
    private var listener: NxClientListener? = null

    fun setListener(clientListener: NxClientListener?) {
        listener = clientListener
    }

    fun connect(
        endpoint: SocketEndpoint,
        token: String,
        customOrigin: String,
        epoch: Long
    ) {
        closeSocketOnly()
        activeEpoch = epoch

        val originHeader = customOrigin.trim().ifEmpty { endpoint.derivedOrigin }
        val request = Request.Builder()
            .url(endpoint.wsUrl)
            .header("Origin", originHeader)
            .build()

        webSocket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (epoch != activeEpoch) {
                    ws.close(1000, "Stale session")
                    return
                }
                ws.send(C50cProtocol.buildNxAuthJson(token))
                listener?.onNxOpen(epoch)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                if (epoch != activeEpoch) return
                val parsed = C50cProtocol.parseNxMessage(text) ?: return
                listener?.onNxMessage(epoch, parsed)
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                ws.close(code, reason)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (epoch != activeEpoch) return
                if (webSocket === ws) webSocket = null
                val msg = when {
                    code == 1008 -> "口令验证失败，请检查连接口令"
                    reason.isNotBlank() -> reason
                    else -> null
                }
                listener?.onNxClosed(epoch, msg)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (epoch != activeEpoch) return
                if (webSocket === ws) webSocket = null
                val msg = when (response?.code) {
                    403 -> "来源 Origin 未获网关允许，请在高级选项检查 Origin"
                    401 -> "认证失败，请检查连接口令"
                    else -> "连接失败，请检查设备地址"
                }
                listener?.onNxError(epoch, msg)
                listener?.onNxClosed(epoch, null)
            }
        })
    }

    /**
     * Sends JSON payload only when outbound queue is empty (matches socket.bufferedAmount === 0),
     * preventing TCP backpressure from queuing stale motion commands.
     */
    fun sendIfIdle(jsonText: String, epoch: Long): Boolean {
        val ws = webSocket ?: return false
        if (epoch != activeEpoch) return false
        if (ws.queueSize() > 0L) return false
        return ws.send(jsonText)
    }

    fun close(newEpoch: Long) {
        activeEpoch = newEpoch
        closeSocketOnly()
    }

    private fun closeSocketOnly() {
        val ws = webSocket
        webSocket = null
        ws?.close(1000, "Client closed")
    }
}
