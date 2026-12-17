package com.example.iptvplayer

import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.rememberNavController
import com.example.iptvplayer.cast.CastSupport
import com.example.iptvplayer.navigation.AppNavGraph
import com.example.iptvplayer.ui.theme.IPTVPlayerTheme
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

// AppCompatActivity (rather than ComponentActivity) because the Cast button's
// device picker is a dialog fragment and needs a FragmentActivity host.
class MainActivity : AppCompatActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Initialise Cast early so device discovery / session resume start right away.
        CastSupport.castContext(this)

        // Android 12+: let the system move the video into the mini player
        // (Picture-in-Picture) by itself when the user goes Home. More reliable
        // than calling enterPictureInPictureMode() from onUserLeaveHint, and it
        // animates smoothly from the full-screen video.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            lifecycleScope.launch {
                combine(viewModel.isPlayerActive, viewModel.isCasting) { active, casting ->
                    active && !casting
                }.collect { pipAllowed ->
                    setPictureInPictureParams(
                        PictureInPictureParams.Builder()
                            .setAspectRatio(Rational(16, 9))
                            .setAutoEnterEnabled(pipAllowed)
                            .build()
                    )
                }
            }
        }

        setContent {
            IPTVPlayerTheme {
                val navController = rememberNavController()
                AppNavGraph(navController = navController, viewModel = viewModel)
            }
        }
    }

    // Called when the user presses Home, switches apps, or opens Recents —
    // i.e. actually leaving the app, as opposed to pressing Back inside it.
    // Only needed before Android 12; newer versions use auto-enter (above).
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            viewModel.isPlayerActive.value && !viewModel.isCasting.value
        ) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            try {
                enterPictureInPictureMode(params)
            } catch (e: IllegalStateException) {
                // PiP refused (e.g. disabled for this app in system settings):
                // the player screen just pauses until the user comes back.
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        viewModel.setInPipMode(isInPictureInPictureMode)
    }

    // Note: pausing/resuming playback when the app goes to the background (and
    // isn't in PiP) is handled by the player screen itself, which keeps the
    // channel/movie open so the user can carry on watching when they return.
}
