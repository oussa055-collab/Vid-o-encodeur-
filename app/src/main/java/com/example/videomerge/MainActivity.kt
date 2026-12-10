@file:OptIn(androidx.media3.common.util.UnstableApi::class)
@file:Suppress("DEPRECATION")

package com.example.videomerge

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.*
import com.google.common.collect.ImmutableList
import java.io.File

class Clip(val uri: Uri, val name: String, var srt: Uri? = null, var srtName: String? = null)

class MainActivity : AppCompatActivity() {

    private val clips = mutableListOf<Clip>()
    private lateinit var listBox: LinearLayout
    private lateinit var preview: ImageView
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var startBtn: Button
    private lateinit var sbBlurTop: SeekBar
    private lateinit var sbBlurBottom: SeekBar
    private lateinit var sbSubY: SeekBar
    private lateinit var sbSubSize: SeekBar
    private lateinit var swBox: Switch
    private lateinit var swBlur: Switch
    private lateinit var lbl: Array<TextView>

    private var outW = 1280
    private var outH = 720
    private var previewBase: Bitmap? = null
    private var srtTargetIndex = -1
    private var transformer: Transformer? = null
    private val handler = Handler(Looper.getMainLooper())

    private val pickVideos = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        for (u in uris) clips += Clip(u, nameOf(u))
        refreshList(); loadPreviewBase()
    }
    private val pickOneSrt = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null && srtTargetIndex in clips.indices) {
            clips[srtTargetIndex].srt = u; clips[srtTargetIndex].srtName = nameOf(u)
            refreshList()
        }
    }
    private val pickManySrt = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val sorted = uris.sortedBy { nameOf(it).lowercase() }
        for ((i, u) in sorted.withIndex()) if (i < clips.size) { clips[i].srt = u; clips[i].srtName = nameOf(u) }
        refreshList()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun nameOf(u: Uri): String =
        contentResolver.query(u, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (c.moveToFirst() && i >= 0) c.getString(i) else null
        } ?: "file"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(12), dp(12), dp(24)) }
        setContentView(ScrollView(this).apply { addView(root) })

        fun btn(t: String, onClick: () -> Unit) = Button(this).apply { text = t; setOnClickListener { onClick() } }

        root.addView(btn("➕ إضافة فيديوهات") { pickVideos.launch(arrayOf("video/*")) })
        root.addView(btn("📄 ربط ملفات SRT بالترتيب (اختر عدة ملفات)") { pickManySrt.launch(arrayOf("*/*")) })
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(listBox)

        preview = ImageView(this).apply { adjustViewBounds = true; setBackgroundColor(Color.LTGRAY) }
        root.addView(preview, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        lbl = Array(4) { TextView(this) }
        swBlur = Switch(this).apply { text = "بلور على الترجمة الصينية"; isChecked = true }
        root.addView(swBlur)
        fun seek(i: Int, min: Int, max: Int, v: Int): SeekBar {
            root.addView(lbl[i])
            return SeekBar(this).apply {
                this.min = min; this.max = max; progress = v
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) = updatePreview()
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                root.addView(this)
            }
        }
        sbBlurTop = seek(0, 0, 100, 82)
        sbBlurBottom = seek(1, 0, 100, 97)
        swBox = Switch(this).apply { text = "خلفية سوداء خلف الترجمة العربية"; isChecked = false }
        root.addView(swBox)
        sbSubY = seek(2, 0, 100, 89)
        sbSubSize = seek(3, 20, 90, 45)
        swBlur.setOnCheckedChangeListener { _, _ -> updatePreview() }
        swBox.setOnCheckedChangeListener { _, _ -> updatePreview() }

        startBtn = btn("🚀 ابدأ الدمج") { startExport() }
        root.addView(startBtn)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        root.addView(progress)
        status = TextView(this).apply { gravity = Gravity.CENTER; text = "زيد الفيديوهات باش تبدأ" }
        root.addView(status)
        updatePreview()
    }

    private fun refreshList() {
        listBox.removeAllViews()
        for ((i, c) in clips.withIndex()) {
            val tv = TextView(this).apply {
                text = "${i + 1}. ${c.name}\n     SRT: ${c.srtName ?: "— ما فماش"}"
                setPadding(0, dp(8), 0, 0)
            }
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            fun small(t: String, f: () -> Unit) = Button(this).apply {
                text = t; setOnClickListener { f() }
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            row.addView(small("⬆") { if (i > 0) { clips.add(i - 1, clips.removeAt(i)); refreshList(); loadPreviewBase() } })
            row.addView(small("⬇") { if (i < clips.size - 1) { clips.add(i + 1, clips.removeAt(i)); refreshList(); loadPreviewBase() } })
            row.addView(small("SRT") { srtTargetIndex = i; pickOneSrt.launch(arrayOf("*/*")) })
            row.addView(small("🗑") { clips.removeAt(i); refreshList(); loadPreviewBase() })
            listBox.addView(tv); listBox.addView(row)
        }
    }

    private fun loadPreviewBase() {
        previewBase = null
        val first = clips.firstOrNull()
        if (first == null) { updatePreview(); return }
        try {
            val r = MediaMetadataRetriever()
            r.setDataSource(this, first.uri)
            var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt()
            var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt()
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0
            if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
            outW = w and 1.inv(); outH = h and 1.inv()
            val pw = 720; val ph = (pw.toLong() * outH / outW).toInt()
            previewBase = r.getScaledFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, pw, ph)
            r.release()
        } catch (e: Exception) {
            status.text = "ما نجمتش نقرا الفيديو الأول: ${e.message}"
        }
        updatePreview()
    }

    private fun style() = SubStyle(sbSubY.progress / 100f, sbSubSize.progress / 1000f, swBox.isChecked)

    private fun updatePreview() {
        if (!::lbl.isInitialized || !::sbSubSize.isInitialized) return
        lbl[0].text = "بداية البلور (من فوق): ${sbBlurTop.progress}%"
        lbl[1].text = "نهاية البلور: ${sbBlurBottom.progress}%"
        lbl[2].text = "مكان الترجمة العربية (عمودياً): ${sbSubY.progress}%"
        lbl[3].text = "حجم الخط العربي: ${sbSubSize.progress}"
        val base = previewBase ?: Bitmap.createBitmap(720, 405, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.DKGRAY) }
        val bmp = base.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(bmp)
        if (swBlur.isChecked) {
            val p = Paint().apply { color = 0x66FF0000 }
            c.drawRect(0f, bmp.height * minOf(sbBlurTop.progress, sbBlurBottom.progress) / 100f,
                bmp.width.toFloat(), bmp.height * maxOf(sbBlurTop.progress, sbBlurBottom.progress) / 100f, p)
        }
        drawSubtitle(c, "مثال على الترجمة العربية", bmp.width, bmp.height, style())
        preview.setImageBitmap(bmp)
    }

    private fun startExport() {
        if (clips.isEmpty()) { status.text = "زيد فيديو على الأقل"; return }
        if (transformer != null) return
        val st = style()
        val top = minOf(sbBlurTop.progress, sbBlurBottom.progress) / 100f
        val bottom = maxOf(sbBlurTop.progress, sbBlurBottom.progress) / 100f
        val items = try {
            clips.map { c ->
                val fx = mutableListOf<Effect>()
                fx += Presentation.createForWidthAndHeight(outW, outH, Presentation.LAYOUT_SCALE_TO_FIT)
                if (swBlur.isChecked) fx += BlurBandEffect(1f - bottom, 1f - top)
                c.srt?.let { u ->
                    val raw = contentResolver.openInputStream(u)!!.use { String(it.readBytes(), Charsets.UTF_8) }
                    val cues = Srt.parse(raw)
                    if (cues.isNotEmpty()) fx += OverlayEffect(ImmutableList.of<TextureOverlay>(SubtitleOverlay(cues, outW, outH, st)))
                }
                EditedMediaItem.Builder(MediaItem.fromUri(c.uri)).setEffects(Effects(emptyList(), fx)).build()
            }
        } catch (e: Exception) { status.text = "خطأ في قراءة SRT: ${e.message}"; return }

        val composition = Composition.Builder(listOf(EditedMediaItemSequence(items))).build()
        val bitrate = (outW.toLong() * outH * 30 * 0.2).toLong().coerceIn(2_000_000L, 40_000_000L).toInt()
        val enc = DefaultEncoderFactory.Builder(this)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
            .build()
        val out = File(cacheDir, "merged.mp4").also { if (it.exists()) it.delete() }

        val t = Transformer.Builder(this)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setEncoderFactory(enc)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    finishUi(); saveToGallery(out)
                }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    finishUi(); status.text = "فشل الدمج: ${exportException.message}"
                }
            }).build()
        transformer = t
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        startBtn.isEnabled = false
        status.text = "الدمج شغال… خلي التطبيق مفتوح"
        t.start(composition, out.absolutePath)
        val holder = ProgressHolder()
        handler.post(object : Runnable {
            override fun run() {
                val tr = transformer ?: return
                if (tr.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    progress.progress = holder.progress
                    status.text = "الدمج شغال… ${holder.progress}%"
                }
                handler.postDelayed(this, 500)
            }
        })
    }

    private fun finishUi() {
        transformer = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        startBtn.isEnabled = true
    }

    private fun saveToGallery(file: File) {
        status.text = "نحفظ الفيديو…"
        Thread {
            try {
                val v = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, "merged_${System.currentTimeMillis()}.mp4")
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/VideoMerge")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v)!!
                contentResolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
                v.clear(); v.put(MediaStore.Video.Media.IS_PENDING, 0)
                contentResolver.update(uri, v, null, null)
                file.delete()
                runOnUiThread { progress.progress = 100; status.text = "✅ تم! الفيديو في Movies/VideoMerge" }
            } catch (e: Exception) {
                runOnUiThread { status.text = "فشل الحفظ: ${e.message}" }
            }
        }.start()
    }
}
