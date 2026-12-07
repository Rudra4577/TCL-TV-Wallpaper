package com.tvwall.app

import android.app.WallpaperManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.load
import fi.iki.elonen.NanoHTTPD
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

class MainActivity : AppCompatActivity() {

    private lateinit var imageView: ImageView
    private lateinit var playerView: PlayerView
    private lateinit var infoText: TextView
    private var player: ExoPlayer? = null
    private var server: UploadServer? = null

    private val wallDir by lazy { File(filesDir, "wallpapers").apply { mkdirs() } }
    private var mediaFiles = listOf<File>()
    private var currentIndex = 0
    private var isPaused = false
    private val handler = Handler(Looper.getMainLooper())

    private val slideRunnable = object : Runnable {
        override fun run() {
            if (!isPaused && mediaFiles.size > 1) {
                currentIndex = (currentIndex + 1) % mediaFiles.size
                showCurrentMedia()
            }
            handler.postDelayed(this, 15000) // Har 15 second mein change hoga
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        imageView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }

        playerView = PlayerView(this).apply {
            useController = false
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }

        infoText = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#99000000"))
            setPadding(24, 16, 24, 16)
            textSize = 15f
            layoutParams = FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = 30
            }
        }

        root.addView(imageView)
        root.addView(playerView)
        root.addView(infoText)
        setContentView(root)

        player = ExoPlayer.Builder(this).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
        }
        playerView.player = player

        startLocalServer()
        reloadFiles()
        handler.postDelayed(slideRunnable, 15000)
    }

    private fun startLocalServer() {
        try {
            server = UploadServer(8080, wallDir) {
                runOnUiThread {
                    reloadFiles()
                    Toast.makeText(this, "Naya Wallpaper Add Ho Gaya!", Toast.LENGTH_SHORT).show()
                }
            }
            server?.start()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun reloadFiles() {
        mediaFiles = wallDir.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()
        if (currentIndex >= mediaFiles.size) currentIndex = 0
        showCurrentMedia()
    }

    private fun showCurrentMedia() {
        val ip = getLocalIpAddress()
        val status = if (isPaused) "PAUSED" else "PLAYING"
        infoText.text = "Phone Upload: http://$ip:8080  |  $status  |  Left/Right: Change | OK: Pause | Up: Set Wallpaper | Down: Hide Bar"

        if (mediaFiles.isEmpty()) {
            imageView.visibility = View.GONE
            playerView.visibility = View.GONE
            infoText.text = "Koi wallpaper nahi hai. Phone browser mein kholo: http://$ip:8080"
            return
        }

        val file = mediaFiles[currentIndex]
        val isVideo = file.extension.lowercase() in listOf("mp4", "webm", "mkv")

        if (isVideo) {
            imageView.visibility = View.GONE
            playerView.visibility = View.VISIBLE
            player?.apply {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                prepare()
                playWhenReady = !isPaused
            }
        } else {
            player?.stop()
            playerView.visibility = View.GONE
            imageView.visibility = View.VISIBLE
            imageView.load(file)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (mediaFiles.isNotEmpty()) {
                    currentIndex = (currentIndex + 1) % mediaFiles.size
                    showCurrentMedia()
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (mediaFiles.isNotEmpty()) {
                    currentIndex = if (currentIndex - 1 < 0) mediaFiles.size - 1 else currentIndex - 1
                    showCurrentMedia()
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                isPaused = !isPaused
                player?.playWhenReady = !isPaused
                showCurrentMedia()
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                infoText.visibility = if (infoText.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                setAsWallpaper()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun setAsWallpaper() {
        if (mediaFiles.isEmpty()) return
        val file = mediaFiles[currentIndex]
        if (file.extension.lowercase() in listOf("mp4", "webm", "mkv")) {
            Toast.makeText(this, "Video ko sirf App ya Screensaver mein chala sakte hain", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val bitmap = BitmapFactory.decodeFile(file.absolutePath)
            WallpaperManager.getInstance(this).setBitmap(bitmap)
            Toast.makeText(this, "Wallpaper Set Ho Gaya!", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun getLocalIpAddress(): String {
        try {
            for (intf in NetworkInterface.getNetworkInterfaces()) {
                for (addr in intf.inetAddresses) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        return addr.hostAddress ?: "127.0.0.1"
                    }
                }
            }
        } catch (_: Exception) {}
        return "127.0.0.1"
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(slideRunnable)
        player?.release()
        server?.stop()
    }
}

class UploadServer(port: Int, private val dir: File, private val onUploaded: () -> Unit) : NanoHTTPD(port) {
    override fun serve(session: IHTTPSession): Response {
        if (session.method == Method.POST) {
            val files = HashMap<String, String>()
            session.parseBody(files)
            val tmpPath = files["file"]
            val origName = session.parameters["file"]?.firstOrNull() ?: "wall_${System.currentTimeMillis()}.jpg"
            if (tmpPath != null) {
                File(tmpPath).copyTo(File(dir, "${System.currentTimeMillis()}_$origName"), overwrite = true)
                onUploaded()
            }
        }
        val html = """
            <html><head><meta name="viewport" content="width=device-width, initial-scale=1">
            <style>body{font-family:sans-serif;background:#121212;color:#fff;text-align:center;padding:30px;}
            input,button{padding:14px;margin:10px;border-radius:8px;border:none;font-size:16px;}
            button{background:#00c853;color:#fff;font-weight:bold;}</style></head>
            <body><h2>TCL TV Wallpaper Upload</h2>
            <p>4K Photo (JPG/PNG) ya Live Wallpaper (MP4) chuno:</p>
            <form method="POST" enctype="multipart/form-data">
            <input type="file" name="file" accept="image/*,video/*" required /><br/>
            <button type="submit">TV par Bhejo</button>
            </form></body></html>
        """.trimIndent()
        return newFixedLengthResponse(html)
    }
}
