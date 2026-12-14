package fr.doubledammit.bulle.system

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Toast

/**
 * Activité transparente : obtient l'accord de capture d'écran (MediaProjection)
 * ou fait choisir une image dans la galerie, puis renvoie le résultat au service.
 */
class CaptureActivity : Activity() {
    private var question = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        question = intent.getStringExtra(EXTRA_QUESTION).orEmpty()
        if (savedInstanceState != null) return
        when (intent.getStringExtra(EXTRA_MODE)) {
            MODE_SCREEN -> {
                val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                @Suppress("DEPRECATION")
                startActivityForResult(mpm.createScreenCaptureIntent(), REQ_SCREEN)
            }
            else -> {
                val pick = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
                @Suppress("DEPRECATION")
                startActivityForResult(Intent.createChooser(pick, "Choisir une image"), REQ_PICK)
            }
        }
    }

    @Deprecated("API plateforme simple, sans dépendance AndroidX Activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_SCREEN -> {
                if (resultCode == RESULT_OK && data != null) {
                    startService(
                        Intent(this, OverlayService::class.java)
                            .setAction(OverlayService.ACTION_CAPTURE_GRANTED)
                            .putExtra(OverlayService.EXTRA_RESULT_CODE, resultCode)
                            .putExtra(OverlayService.EXTRA_RESULT_DATA, data)
                            .putExtra(EXTRA_QUESTION, question),
                    )
                } else {
                    Toast.makeText(this, "Capture d'écran annulée.", Toast.LENGTH_SHORT).show()
                    notifyCancelled()
                }
            }
            REQ_PICK -> {
                val uri = data?.data
                val file = if (resultCode == RESULT_OK && uri != null) runCatching { ImageTools.fromUri(this, uri) }.getOrNull() else null
                if (file != null) {
                    startService(
                        Intent(this, OverlayService::class.java)
                            .setAction(OverlayService.ACTION_IMAGE_READY)
                            .putExtra(OverlayService.EXTRA_IMAGE_PATH, file.absolutePath)
                            .putExtra(EXTRA_QUESTION, question),
                    )
                } else {
                    notifyCancelled()
                }
            }
        }
        finish()
    }

    private fun notifyCancelled() {
        startService(Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_CAPTURE_CANCELLED))
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val EXTRA_QUESTION = "question"
        const val MODE_SCREEN = "screen"
        const val MODE_PICK = "pick"
        private const val REQ_SCREEN = 1
        private const val REQ_PICK = 2

        fun start(context: Context, mode: String, question: String) {
            context.startActivity(
                Intent(context, CaptureActivity::class.java)
                    .putExtra(EXTRA_MODE, mode)
                    .putExtra(EXTRA_QUESTION, question)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
        }
    }
}
