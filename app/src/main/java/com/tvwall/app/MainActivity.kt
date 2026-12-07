package com.tvwall.app

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.load
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import fi.iki.elonen.NanoHTTPD
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

class MainActivity : AppCompatActivity() {

    private lateinit var imageView: ImageView
    private lateinit var playerView: PlayerView
    private lateinit var emptyView: LinearLayout
    private lateinit var controlBar: LinearLayout
    private lateinit var statusLabel: TextView
    private lateinit var btnPlayPause: Button
    private lateinit var btnTimer: Button
    private lateinit var qrOverlay: LinearLayout
    private lateinit var qrImageView: ImageView
    private lateinit var qrUrlText: TextView
    private lateinit var btnCloseQr: Button

    private var player: ExoPlayer? = null
    private var server: UploadServer? = null

    private val wallDir by lazy { File(filesDir, "wallpapers").apply { mkdirs() } }
    private val prefs by lazy { getSharedPreferences("tv_wall_prefs", Context.MODE_PRIVATE) }

    private var mediaFiles = listOf<File>()
    private var currentIndex = 0
    private var isPaused = false
    private val timerOptions = listOf(10, 15, 30, 60, 0) // 0 = Off
    private var timerSeconds = 15

    private val handler = Handler(Looper.getMainLooper())
    private val slideRunnable = object : Runnable {
        override fun run() {
            if (!isPaused && timerSeconds > 0 && mediaFiles.size > 1) {
                currentIndex = (currentIndex + 1) % mediaFiles.size
                showCurrentMedia()
            }
            scheduleNextSlide()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        timerSeconds = prefs.getInt("timer_seconds", 15)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#0B0F19")) }

        // 1. Fullscreen Image & Video Views
        imageView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }
        playerView = PlayerView(this).apply {
            useController = false
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(-1, -1)
        }

        // 2. Empty State View
        emptyView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(-1, -1)
            addView(TextView(this@MainActivity).apply {
                text = "4K TV Wallpapers"
                textSize = 32f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            })
            addView(TextView(this@MainActivity).apply {
                text = "No wallpapers yet. Press OK or select 'Upload (QR)' below to send photos & videos from your phone."
                textSize = 18f
                setTextColor(Color.parseColor("#94A3B8"))
                gravity = Gravity.CENTER
                setPadding(60, 20, 60, 0)
            })
        }

        // 3. Sleek Bottom Control Bar
        controlBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#D90F172A"))
                cornerRadius = 28f
                setStroke(2, Color.parseColor("#334155"))
            }
            setPadding(32, 20, 32, 24)
            layoutParams = FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = 36
            }
        }

        statusLabel = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, 0, 0, 16)
        }
        controlBar.addView(statusLabel)

        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val btnPrev = createTvButton("Prev") { prevMedia() }
        btnPlayPause = createTvButton("Pause") { togglePause() }
        val btnNext = createTvButton("Next") { nextMedia() }
        btnTimer = createTvButton(getTimerText()) { cycleTimer() }
        val btnSetWall = createTvButton("Set Wallpaper") { setAsWallpaper() }
        val btnUpload = createTvButton("Upload (QR)") { showQrOverlay() }
        val btnDelete = createTvButton("Delete", isDanger = true) { deleteCurrentMedia() }
        val btnHide = createTvButton("Hide") { controlBar.visibility = View.GONE }

        listOf(btnPrev, btnPlayPause, btnNext, btnTimer, btnSetWall, btnUpload, btnDelete, btnHide).forEach {
            buttonRow.addView(it)
        }
        controlBar.addView(buttonRow)

        // 4. QR Code Modal Overlay
        qrOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#EB0B0F19"))
            layoutParams = FrameLayout.LayoutParams(-1, -1)

            addView(TextView(this@MainActivity).apply {
                text = "Upload from Phone"
                textSize = 28f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                setPadding(0, 0, 0, 12)
            })
            addView(TextView(this@MainActivity).apply {
                text = "Scan this QR code with your phone camera (same Wi-Fi)"
                textSize = 16f
                setTextColor(Color.parseColor("#94A3B8"))
                setPadding(0, 0, 0, 28)
            })

            qrImageView = ImageView(this@MainActivity).apply {
                setBackgroundColor(Color.WHITE)
                setPadding(16, 16, 16, 16)
                layoutParams = LinearLayout.LayoutParams(360, 360)
            }
            addView(qrImageView)

            qrUrlText = TextView(this@MainActivity).apply {
                textSize = 18f
                setTextColor(Color.parseColor("#38BDF8"))
                setPadding(0, 24, 0, 28)
            }
            addView(qrUrlText)

            btnCloseQr = createTvButton("Close") {
                qrOverlay.visibility = View.GONE
                controlBar.visibility = View.VISIBLE
                btnUpload.requestFocus()
            }
            addView(btnCloseQr)
        }

        root.addView(imageView)
        root.addView(playerView)
        root.addView(emptyView)
        root.addView(controlBar)
        root.addView(qrOverlay)
        setContentView(root)

        player = ExoPlayer.Builder(this).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
        }
        playerView.player = player

        startLocalServer()
        reloadFiles()
        scheduleNextSlide()
        btnPlayPause.requestFocus()
    }

    private fun createTvButton(label: String, isDanger: Boolean = false, onClick: () -> Unit): Button {
        val normalBg = GradientDrawable().apply {
            setColor(if (isDanger) Color.parseColor("#7F1D1D") else Color.parseColor("#1E293B"))
            cornerRadius = 16f
        }
        val focusedBg = GradientDrawable().apply {
            setColor(if (isDanger) Color.parseColor("#EF4444") else Color.parseColor("#0284C7"))
            cornerRadius = 16f
            setStroke(4, Color.WHITE)
        }
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focusedBg)
            addState(intArrayOf(), normalBg)
        }
        return Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            setTextColor(Color.WHITE)
            background = states
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(24, 12, 24, 12)
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply {
                marginStart = 8
                marginEnd = 8
            }
            setOnClickListener { onClick() }
        }
    }

    private fun startLocalServer() {
        try {
            server = UploadServer(8080, wallDir) {
                runOnUiThread {
                    reloadFiles()
                    Toast.makeText(this, "New wallpaper added!", Toast.LENGTH_SHORT).show()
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
        if (mediaFiles.isEmpty()) {
            imageView.visibility = View.GONE
            playerView.visibility = View.GONE
            player?.stop()
            emptyView.visibility = View.VISIBLE
            statusLabel.text = "0 Wallpapers  •  Wi-Fi: http://${getLocalIpAddress()}:8080"
            return
        }

        emptyView.visibility = View.GONE
        val file = mediaFiles[currentIndex]
        val isVideo = file.extension.lowercase() in listOf("mp4", "webm", "mkv")
        val typeTag = if (isVideo) "LIVE VIDEO" else "4K PHOTO"
        val playState = if (isPaused) "PAUSED" else "PLAYING"
        statusLabel.text = "${currentIndex + 1} / ${mediaFiles.size}  •  $typeTag  •  $playState  •  http://${getLocalIpAddress()}:8080"
        btnPlayPause.text = if (isPaused) "Play" else "Pause"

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

    private fun nextMedia() {
        if (mediaFiles.isNotEmpty()) {
            currentIndex = (currentIndex + 1) % mediaFiles.size
            showCurrentMedia()
            scheduleNextSlide()
        }
    }

    private fun prevMedia() {
        if (mediaFiles.isNotEmpty()) {
            currentIndex = if (currentIndex - 1 < 0) mediaFiles.size - 1 else currentIndex - 1
            showCurrentMedia()
            scheduleNextSlide()
        }
    }

    private fun togglePause() {
        isPaused = !isPaused
        player?.playWhenReady = !isPaused
        showCurrentMedia()
    }

    private fun cycleTimer() {
        val nextIdx = (timerOptions.indexOf(timerSeconds) + 1) % timerOptions.size
        timerSeconds = timerOptions[nextIdx]
        prefs.edit().putInt("timer_seconds", timerSeconds).apply()
        btnTimer.text = getTimerText()
        scheduleNextSlide()
        Toast.makeText(this, "Slideshow timer: ${getTimerText()}", Toast.LENGTH_SHORT).show()
    }

    private fun getTimerText(): String = if (timerSeconds == 0) "Timer: Off" else "Timer: ${timerSeconds}s"

    private fun scheduleNextSlide() {
        handler.removeCallbacks(slideRunnable)
        if (timerSeconds > 0) {
            handler.postDelayed(slideRunnable, timerSeconds * 1000L)
        }
    }

    private fun deleteCurrentMedia() {
        if (mediaFiles.isEmpty()) return
        val file = mediaFiles[currentIndex]
        if (file.delete()) {
            Toast.makeText(this, "Wallpaper deleted", Toast.LENGTH_SHORT).show()
            reloadFiles()
        }
    }

    private fun setAsWallpaper() {
        if (mediaFiles.isEmpty()) return
        val file = mediaFiles[currentIndex]
        if (file.extension.lowercase() in listOf("mp4", "webm", "mkv")) {
            Toast.makeText(this, "Videos can be used in App & Screensaver mode", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val bitmap = BitmapFactory.decodeFile(file.absolutePath)
            WallpaperManager.getInstance(this).setBitmap(bitmap)
            Toast.makeText(this, "System Wallpaper Updated!", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showQrOverlay() {
        val url = "http://${getLocalIpAddress()}:8080"
        qrUrlText.text = url
        qrImageView.setImageBitmap(generateQrBitmap(url))
        controlBar.visibility = View.GONE
        qrOverlay.visibility = View.VISIBLE
        btnCloseQr.requestFocus()
    }

    private fun generateQrBitmap(text: String): Bitmap {
        val size = 400
        val bitMatrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
        for (x in 0 until size) {
            for (y in 0 until size) {
                bmp.setPixel(x, y, if (bitMatrix[x, y]) Color.BLACK else Color.WHITE)
            }
        }
        return bmp
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (qrOverlay.visibility == View.VISIBLE) {
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                qrOverlay.visibility = View.GONE
                controlBar.visibility = View.VISIBLE
                return true
            }
            return super.onKeyDown(keyCode, event)
        }

        if (controlBar.visibility == View.GONE) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> { nextMedia(); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { prevMedia(); return true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    controlBar.visibility = View.VISIBLE
                    btnPlayPause.requestFocus()
                    return true
                }
            }
        } else if (keyCode == KeyEvent.KEYCODE_BACK) {
            controlBar.visibility = View.GONE
            return true
        }
        return super.onKeyDown(keyCode, event)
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
        var message = ""
        if (session.method == Method.POST) {
            val files = HashMap<String, String>()
            session.parseBody(files)
            val tmpPath = files["file"]
            val origName = session.parameters["file"]?.firstOrNull() ?: "wall_${System.currentTimeMillis()}.jpg"
            if (tmpPath != null) {
                File(tmpPath).copyTo(File(dir, "${System.currentTimeMillis()}_$origName"), overwrite = true)
                onUploaded()
                message = "<div class='msg'>Uploaded successfully to your TV!</div>"
            }
        }
        val count = dir.listFiles()?.size ?: 0
        val html = """
            <!DOCTYPE html>
            <html><head><meta name="viewport" content="width=device-width, initial-scale=1">
            <title>4K TV Wallpapers</title>
            <style>
              body{font-family:-apple-system,BlinkMacSystemFont,sans-serif;background:#0B0F19;color:#F8FAFC;margin:0;padding:24px;display:flex;justify-content:center;align-items:center;min-height:90vh;}
              .card{background:#1E293B;padding:28px;border-radius:18px;max-width:400px;width:100%;text-align:center;box-shadow:0 10px 30px rgba(0,0,0,0.4);}
              h2{margin:0 0 8px;font-size:22px;}
              p{color:#94A3B8;font-size:14px;margin:0 0 20px;}
              input[type=file]{background:#0F172A;color:#E2E8F0;padding:12px;border-radius:10px;width:90%;margin-bottom:18px;border:1px solid #334155;}
              button{background:#0284C7;color:#fff;border:none;padding:14px 24px;border-radius:10px;font-size:16px;font-weight:600;width:100%;cursor:pointer;}
              button:active{background:#0369A1;}
              .msg{background:#065F46;color:#A7F3D0;padding:10px;border-radius:8px;margin-bottom:16px;font-size:14px;}
              .badge{display:inline-block;background:#0F172A;color:#38BDF8;padding:4px 12px;border-radius:20px;font-size:12px;margin-bottom:16px;}
            </style></head>
            <body><div class="card">
              <h2>4K TV Wallpapers</h2>
              <div class="badge">$count Wallpapers on TV</div>
              $message
              <p>Select a 4K Photo (JPG/PNG) or Live Wallpaper (MP4)</p>
              <form method="POST" enctype="multipart/form-data">
                <input type="file" name="file" accept="image/*,video/*" required />
                <button type="submit">Send to TV</button>
              </form>
            </div></body></html>
        """.trimIndent()
        return newFixedLengthResponse(html)
    }
}
