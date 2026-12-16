package com.walkcam.app

import android.Manifest
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Rational
import android.view.OrientationEventListener
import android.view.Surface
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import java.util.Locale

enum class PipAspectOption(val label: String, val ratio: Rational) {
    PORTRAIT_3_4("3:4", Rational(3, 4)),
    TALL_9_16("9:16", Rational(9, 16)),
    SQUARE_1_1("1:1", Rational(1, 1)),
    LANDSCAPE_4_3("4:3", Rational(4, 3)),
    LANDSCAPE_16_9("16:9", Rational(16, 9))
}

class MainActivity : ComponentActivity() {

    private lateinit var cameraManager: WideCameraManager
    private lateinit var settings: WalkCamSettings

    private var hasCameraPermission by mutableStateOf(false)
    private var isInPipMode by mutableStateOf(false)
    private var selectedAspect by mutableStateOf(PipAspectOption.PORTRAIT_3_4)
    private var straightToPip by mutableStateOf(false)
    private var batterySaver by mutableStateOf(true)
    private var pipAutoRotate by mutableStateOf(true)
    private var pendingAutoPip by mutableStateOf(false)
    private var deviceLandscape = false
    private var orientationListener: OrientationEventListener? = null

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        updatePipParams()
    }

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_TOGGLE_WIDE -> cameraManager.toggleWideMode()
                ACTION_TOGGLE_ROTATE -> toggleAutoRotate()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        settings = WalkCamSettings(this)
        selectedAspect = settings.pipAspect
        straightToPip = settings.straightToPip
        batterySaver = settings.batterySaver
        pipAutoRotate = settings.pipAutoRotate
        pendingAutoPip = shouldStartInPip(intent)

        cameraManager = WideCameraManager(this)
        setupPipAutoRotate()
        hasCameraPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        ContextCompat.registerReceiver(
            this,
            pipActionReceiver,
            IntentFilter().apply {
                addAction(ACTION_TOGGLE_WIDE)
                addAction(ACTION_TOGGLE_ROTATE)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        if (!hasCameraPermission) {
            requestPermissionLauncher.launch(Manifest.permission.CAMERA)
        } else {
            updatePipParams()
        }

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val zoomState by cameraManager.zoomState.collectAsState()

                LaunchedEffect(zoomState.isBound, pendingAutoPip, hasCameraPermission) {
                    if (hasCameraPermission && zoomState.isBound && pendingAutoPip && !isInPipMode) {
                        pendingAutoPip = false
                        enterPip()
                    }
                }

                WalkCamScreen(
                    hasCameraPermission = hasCameraPermission,
                    isInPipMode = isInPipMode,
                    zoomState = zoomState,
                    selectedAspect = selectedAspect,
                    straightToPip = straightToPip,
                    batterySaver = batterySaver,
                    pipAutoRotate = pipAutoRotate,
                    onRequestPermission = {
                        requestPermissionLauncher.launch(Manifest.permission.CAMERA)
                    },
                    onOpenSettings = {
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", packageName, null)
                        )
                        startActivity(intent)
                    },
                    onToggleWide = { cameraManager.toggleWideMode() },
                    onToggleStraightToPip = {
                        straightToPip = !straightToPip
                        settings.straightToPip = straightToPip
                    },
                    onToggleBatterySaver = {
                        batterySaver = !batterySaver
                        settings.batterySaver = batterySaver
                        cameraManager.updateBatterySaver(batterySaver)
                    },
                    onToggleAutoRotate = { toggleAutoRotate() },
                    onCycleAspect = {
                        val options = PipAspectOption.entries
                        selectedAspect = options[(selectedAspect.ordinal + 1) % options.size]
                        settings.pipAspect = selectedAspect
                        updatePipParams()
                    },
                    onEnterPip = { enterPip() },
                    onBindPreview = { previewView ->
                        cameraManager.bindCamera(this, previewView, batterySaver)
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (shouldStartInPip(intent) && hasCameraPermission && !isInPictureInPictureMode) {
            if (cameraManager.zoomState.value.isBound) {
                enterPip()
            } else {
                pendingAutoPip = true
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted != hasCameraPermission) {
            hasCameraPermission = granted
        }
        updatePipParams()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            hasCameraPermission &&
            !isInPictureInPictureMode
        ) {
            enterPip()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            orientationListener?.enable()
        } else {
            orientationListener?.disable()
            cameraManager.setTargetRotation(null)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(pipActionReceiver)
        cameraManager.release()
    }

    private fun toggleAutoRotate() {
        pipAutoRotate = !pipAutoRotate
        settings.pipAutoRotate = pipAutoRotate
        if (!pipAutoRotate) {
            cameraManager.setTargetRotation(null)
            deviceLandscape = false
        }
        updatePipParams()
    }

    private fun autoRotateEnabled(): Boolean =
        Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 1

    private fun setupPipAutoRotate() {
        orientationListener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees == ORIENTATION_UNKNOWN || !isInPipMode || !pipAutoRotate || !autoRotateEnabled()) return
                val rotation = when {
                    degrees >= 315 || degrees < 45 -> Surface.ROTATION_0
                    degrees < 135 -> Surface.ROTATION_270
                    degrees < 225 -> Surface.ROTATION_180
                    else -> Surface.ROTATION_90
                }
                val landscape = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
                cameraManager.setTargetRotation(rotation)
                if (landscape != deviceLandscape) {
                    deviceLandscape = landscape
                    updatePipParams()
                }
            }
        }
    }

    private fun pipRatio(): Rational {
        val base = selectedAspect.ratio
        // Rotating the phone sideways flips the window shape (e.g. 3:4 <-> 4:3).
        return if (deviceLandscape) Rational(base.denominator, base.numerator) else base
    }

    private fun shouldStartInPip(intent: Intent?): Boolean {
        return (intent?.getBooleanExtra(EXTRA_START_IN_PIP, false) == true) ||
            settings.straightToPip
    }

    private fun enterPip() {
        if (!hasCameraPermission) return
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        enterPictureInPictureMode(buildPipParams())
    }

    private fun updatePipParams() {
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            setPictureInPictureParams(buildPipParams())
        }
    }

    private fun buildPipParams(): PictureInPictureParams {
        val toggleIntent = PendingIntent.getBroadcast(
            this,
            REQUEST_TOGGLE_WIDE,
            Intent(ACTION_TOGGLE_WIDE).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleAction = RemoteAction(
            Icon.createWithResource(this, R.drawable.ic_wide_angle),
            getString(R.string.toggle_wide_action),
            getString(R.string.toggle_wide_action),
            toggleIntent
        )

        val rotateIntent = PendingIntent.getBroadcast(
            this,
            REQUEST_TOGGLE_ROTATE,
            Intent(ACTION_TOGGLE_ROTATE).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val rotateTitle = getString(
            if (pipAutoRotate) R.string.rotate_on_action else R.string.rotate_off_action
        )
        val rotateAction = RemoteAction(
            Icon.createWithResource(
                this,
                if (pipAutoRotate) R.drawable.ic_rotate_on else R.drawable.ic_rotate_off
            ),
            rotateTitle,
            rotateTitle,
            rotateIntent
        )

        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(if (isInPipMode) pipRatio() else selectedAspect.ratio)
            .setActions(listOf(toggleAction, rotateAction))

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(hasCameraPermission)
            builder.setSeamlessResizeEnabled(true)
        }

        return builder.build()
    }

    companion object {
        const val EXTRA_START_IN_PIP = "com.walkcam.app.EXTRA_START_IN_PIP"
        private const val ACTION_TOGGLE_WIDE = "com.walkcam.app.ACTION_TOGGLE_WIDE"
        private const val ACTION_TOGGLE_ROTATE = "com.walkcam.app.ACTION_TOGGLE_ROTATE"
        private const val REQUEST_TOGGLE_WIDE = 101
        private const val REQUEST_TOGGLE_ROTATE = 102
    }
}

@Composable
private fun WalkCamScreen(
    hasCameraPermission: Boolean,
    isInPipMode: Boolean,
    zoomState: CameraZoomUiState,
    selectedAspect: PipAspectOption,
    straightToPip: Boolean,
    batterySaver: Boolean,
    pipAutoRotate: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleWide: () -> Unit,
    onToggleStraightToPip: () -> Unit,
    onToggleBatterySaver: () -> Unit,
    onToggleAutoRotate: () -> Unit,
    onCycleAspect: () -> Unit,
    onEnterPip: () -> Unit,
    onBindPreview: (PreviewView) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color.Black
    ) {
        if (!hasCameraPermission) {
            PermissionPrompt(
                onRequestPermission = onRequestPermission,
                onOpenSettings = onOpenSettings
            )
            return@Surface
        }

        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    PreviewView(context).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        onBindPreview(this)
                    }
                }
            )

            if (!isInPipMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "WalkCam",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        val zoomLabel = String.format(Locale.US, "%.1fx", zoomState.currentZoomRatio)
                        val lensLabel = if (zoomState.isUltraWideActive) {
                            "$zoomLabel Ultra-Wide"
                        } else {
                            "$zoomLabel Lens"
                        }
                        Text(
                            text = if (batterySaver) "$lensLabel · Eco 24fps" else lensLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF7CE8FF)
                        )
                    }

                    FilledTonalButton(
                        onClick = onCycleAspect,
                        shape = RoundedCornerShape(50)
                    ) {
                        Text("PiP ${selectedAspect.label}")
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                            )
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                    ) {
                        FilterChip(
                            selected = straightToPip,
                            onClick = onToggleStraightToPip,
                            label = { Text("Open in PiP") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.FlashOn,
                                    contentDescription = null
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color.Black.copy(alpha = 0.55f),
                                labelColor = Color.White,
                                iconColor = Color.White
                            )
                        )

                        FilterChip(
                            selected = batterySaver,
                            onClick = onToggleBatterySaver,
                            label = { Text("Battery") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.BatterySaver,
                                    contentDescription = null
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color.Black.copy(alpha = 0.55f),
                                labelColor = Color.White,
                                iconColor = Color.White
                            )
                        )
                        FilterChip(
                            selected = pipAutoRotate,
                            onClick = onToggleAutoRotate,
                            label = { Text("PiP Rotate") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.ScreenRotation,
                                    contentDescription = null
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color.Black.copy(alpha = 0.55f),
                                labelColor = Color.White,
                                iconColor = Color.White
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "Swipe home, switch apps, or use the Quick Settings tile anytime.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.78f),
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (zoomState.minZoomRatio < 0.99f) {
                            OutlinedButton(
                                onClick = onToggleWide,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ZoomOutMap,
                                    contentDescription = null
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    if (zoomState.isUltraWideActive) "Switch to 1.0x" else "Ultra-Wide"
                                )
                            }
                        }

                        Button(
                            onClick = onEnterPip,
                            modifier = Modifier.weight(1.3f),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PictureInPictureAlt,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Enter PiP")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionPrompt(
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.CameraAlt,
            contentDescription = null,
            tint = Color(0xFF7CE8FF),
            modifier = Modifier
                .width(56.dp)
                .height(56.dp)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Camera Access Needed",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "WalkCam needs camera access to show the wide-angle view in Picture-in-Picture while you walk.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.75f),
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = onRequestPermission,
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Grant Camera Permission")
        }
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(
            onClick = onOpenSettings,
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Open App Settings")
        }
    }
}
