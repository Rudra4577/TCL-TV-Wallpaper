package com.tvwall.app

import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.service.dreams.DreamService
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.load
import java.io.File

class WallDreamService : DreamService() {
    private var player: ExoPlayer? = null
    private lateinit var imageView: ImageView
    private lateinit var playerView: PlayerView
    private var files = listOf<File>()
    private var index = 0
    private val handler = Handler(Looper.getMainLooper())

    private val nextSlide = object : Runnable {
        override fun run() {
            if (files.isNotEmpty()) {
                index = (index + 1) % files.size
                showMedia()
            }
            handler.postDelayed(this, 15000)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        imageView = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        playerView = PlayerView(this).apply { useController = false; visibility = View.GONE }
        root.addView(imageView)
        root.addView(playerView)
        setContentView(root)

        player = ExoPlayer.Builder(this).build().apply { repeatMode = Player.REPEAT_MODE_ONE }
        playerView.player = player

        val dir = File(filesDir, "wallpapers")
        files = dir.listFiles()?.toList() ?: emptyList()
        if (files.isNotEmpty()) {
            showMedia()
            handler.postDelayed(nextSlide, 15000)
        }
    }

    private fun showMedia() {
        val file = files[index]
        if (file.extension.lowercase() in listOf("mp4", "webm", "mkv")) {
            imageView.visibility = View.GONE
            playerView.visibility = View.VISIBLE
            player?.apply {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                prepare()
                playWhenReady = true
            }
        } else {
            player?.stop()
            playerView.visibility = View.GONE
            imageView.visibility = View.VISIBLE
            imageView.load(file)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacks(nextSlide)
        player?.release()
    }
}
