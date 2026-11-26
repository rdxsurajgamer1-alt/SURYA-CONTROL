package com.suryaconnect.manager

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import com.google.firebase.auth.FirebaseAuth
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/** Screen mirroring: MediaProjection -> JPEG frames -> WebSocket relay -> website. */
class ScreenService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var socket: WebSocket? = null
    private var thread: HandlerThread? = null
    @Volatile private var live = false
    private var lastFrame = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        cleanup()
        startForeground()
        @Suppress("DEPRECATION")
        val data = intent.getParcelableExtra<Intent>("data")
        val code = intent.getIntExtra("code", 0)
        val url = intent.getStringExtra("url") ?: ""
        val id = intent.getStringExtra("id") ?: ""
        if (data == null || url.isBlank()) { stopSelf(); return START_NOT_STICKY }

        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) { stopSelf(); return START_NOT_STICKY }

        thread = HandlerThread("mirror").also { it.start() }
        val handler = Handler(thread!!.looper)
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mpm.getMediaProjection(code, data)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, handler)

        val dm = resources.displayMetrics
        val w = 540
        val h = (dm.heightPixels * w.toFloat() / dm.widthPixels).toInt() / 2 * 2
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        display = projection?.createVirtualDisplay(
            "surya", w, h, dm.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader!!.surface, null, handler
        )
        reader!!.setOnImageAvailableListener({ r ->
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = SystemClock.uptimeMillis()
                if (!live || now - lastFrame < 150) return@setOnImageAvailableListener
                lastFrame = now
                val p = img.planes[0]
                val full = Bitmap.createBitmap(p.rowStride / p.pixelStride, img.height, Bitmap.Config.ARGB_8888)
                full.copyPixelsFromBuffer(p.buffer)
                val out = ByteArrayOutputStream()
                Bitmap.createBitmap(full, 0, 0, img.width, img.height).compress(Bitmap.CompressFormat.JPEG, 55, out)
                socket?.send(ByteString.of(*out.toByteArray()))
            } finally { img.close() }
        }, handler)

        val wsUrl = (if (url.startsWith("http")) url.replaceFirst("http", "ws") else url).trimEnd('/') +
            "/ws?role=device&deviceId=" + id
        user.getIdToken(false).addOnSuccessListener { res ->
            socket = OkHttpClient().newWebSocket(Request.Builder().url(wsUrl).build(), object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(JSONObject().put("token", res.token).toString())
                }
                override fun onMessage(webSocket: WebSocket, text: String) { if (text == "ok") live = true }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { live = false; stopSelf() }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { live = false; stopSelf() }
            })
        }.addOnFailureListener { stopSelf() }
        return START_NOT_STICKY
    }

    private fun startForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("mirror", "Screen mirroring", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 0, Intent(this, ScreenService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE
        )
        @Suppress("DEPRECATION")
        val n = Notification.Builder(this, "mirror")
            .setContentTitle("SURYA CONNECT: Screen mirroring चालू है")
            .setContentText("आपकी screen share हो रही है")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_delete, "Stop", stop)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(1, n)
    }

    private fun cleanup() {
        live = false
        socket?.close(1000, "bye"); socket = null
        display?.release(); display = null
        reader?.close(); reader = null
        projection?.stop(); projection = null
        thread?.quitSafely(); thread = null
    }

    override fun onDestroy() { cleanup(); super.onDestroy() }
}
