package com.spartan

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.play.core.review.ReviewManagerFactory
import com.spartan.ui.navigation.SpartanRoot
import com.spartan.ui.screens.MainViewModel
import com.spartan.ui.theme.SpartanTheme
import dagger.hilt.android.AndroidEntryPoint
import java.io.File

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // Tapjacking protection: drop touches delivered while another app's overlay obscures us —
        // consent, delete-all, and export live in this window and must not be click-hijackable.
        window.decorView.filterTouchesWhenObscured = true
        // Edge-to-edge with system-managed bar contrast (fixes forced-light bars in dark theme).
        enableEdgeToEdge()
        setContent {
            // Activity-scoped, so it survives rotation and other recreations (SpartanRoot gets this
            // same instance). The display settings come from its already-filled state, not a fresh
            // flow starting at false, so the first frame after a recreation is already calm and in
            // the right colours; a change made on You restyles at once.
            val viewModel: MainViewModel = hiltViewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            SpartanTheme(calmer = uiState.calmerTheme, wallpaperColours = uiState.wallpaperColours) {
                val notificationLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) { granted -> viewModel.onNotificationPermissionResult(granted) }
                // In-app review at positive moments only (rate-limited in the ViewModel); the Play
                // API decides whether a dialog is actually shown.
                LaunchedEffect(uiState.requestReview) {
                    if (uiState.requestReview) {
                        val manager = ReviewManagerFactory.create(this@MainActivity)
                        manager.requestReviewFlow().addOnCompleteListener { task ->
                            if (task.isSuccessful) {
                                manager.launchReviewFlow(this@MainActivity, task.result)
                            }
                            viewModel.onReviewPromptShown()
                        }
                    }
                }
                SpartanRoot(
                    viewModel = viewModel,
                    onShareExport = { exportText ->
                        // Share as a FileProvider URI, not EXTRA_TEXT: a real-data export exceeds
                        // the binder transaction limit as text, and receivers get a scoped,
                        // read-only grant instead of the whole dump in the intent. Stale exports
                        // are removed before each write; cacheDir is outside backups.
                        val dir = File(cacheDir, "exports").apply { deleteRecursively(); mkdirs() }
                        val file = File(dir, "spartan-export.txt").apply { writeText(exportText) }
                        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "Spartan local export")
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(Intent.createChooser(intent, "Share local export"))
                    },
                    onRequestNotifications = {
                        if (Build.VERSION.SDK_INT >= 33) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            // On older Android versions a blocked channel can only be changed in Settings.
                            viewModel.onNotificationPermissionResult(false)
                        }
                    },
                )
            }
        }
    }
}
