package com.walkcam.app

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.util.Log
import android.util.Range
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CameraZoomUiState(
    val minZoomRatio: Float = 1.0f,
    val maxZoomRatio: Float = 1.0f,
    val currentZoomRatio: Float = 1.0f,
    val isUltraWideActive: Boolean = false,
    val isBound: Boolean = false
)

class WideCameraManager(private val context: Context) {

    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var appliedInitialWideZoom = false
    private var lastLifecycleOwner: LifecycleOwner? = null
    private var lastPreviewView: PreviewView? = null
    private var currentBatterySaver = true
    private var preview: Preview? = null
    private var targetRotation: Int? = null

    private val _zoomState = MutableStateFlow(CameraZoomUiState())
    val zoomState: StateFlow<CameraZoomUiState> = _zoomState.asStateFlow()

    @OptIn(ExperimentalCamera2Interop::class)
    fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        batterySaver: Boolean
    ) {
        lastLifecycleOwner = lifecycleOwner
        lastPreviewView = previewView
        currentBatterySaver = batterySaver

        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            try {
                val provider = cameraProviderFuture.get()
                cameraProvider = provider

                val selector = selectWidestBackCamera(provider)
                val previewBuilder = Preview.Builder()

                if (batterySaver) {
                    val resolutionSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(720, 960),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                            )
                        )
                        .build()
                    previewBuilder.setResolutionSelector(resolutionSelector)
                    Camera2Interop.Extender(previewBuilder).setCaptureRequestOption(
                        CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                        Range(15, 24)
                    )
                }

                val preview = previewBuilder
                    .build()
                    .also { it.surfaceProvider = previewView.surfaceProvider }
                this.preview = preview
                targetRotation?.let { preview.targetRotation = it }

                provider.unbindAll()
                val boundCamera = provider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview
                )
                camera = boundCamera
                appliedInitialWideZoom = false

                boundCamera.cameraInfo.zoomState.observe(lifecycleOwner) { state ->
                    if (state == null) return@observe
                    if (!appliedInitialWideZoom && state.minZoomRatio < 0.99f) {
                        appliedInitialWideZoom = true
                        boundCamera.cameraControl.setZoomRatio(state.minZoomRatio)
                    } else if (!appliedInitialWideZoom) {
                        appliedInitialWideZoom = true
                    }

                    val isWide = state.zoomRatio <= (state.minZoomRatio + 0.05f) && state.minZoomRatio < 0.99f
                    _zoomState.value = CameraZoomUiState(
                        minZoomRatio = state.minZoomRatio,
                        maxZoomRatio = state.maxZoomRatio,
                        currentZoomRatio = state.zoomRatio,
                        isUltraWideActive = isWide,
                        isBound = true
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to bind wide-angle camera", e)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    /** Pass a Surface.ROTATION_* value, or null to follow the display again. */
    fun setTargetRotation(rotation: Int?) {
        targetRotation = rotation
        val p = preview ?: return
        val r = rotation ?: lastPreviewView?.display?.rotation ?: return
        p.targetRotation = r
    }

    fun updateBatterySaver(enabled: Boolean) {
        if (currentBatterySaver == enabled) return
        val owner = lastLifecycleOwner ?: return
        val preview = lastPreviewView ?: return
        bindCamera(owner, preview, enabled)
    }

    fun toggleWideMode() {
        val currentCamera = camera ?: return
        val state = _zoomState.value
        val targetZoom = if (state.isUltraWideActive) {
            1.0f.coerceIn(state.minZoomRatio, state.maxZoomRatio)
        } else {
            state.minZoomRatio
        }
        currentCamera.cameraControl.setZoomRatio(targetZoom)
    }

    fun setZoomRatio(ratio: Float) {
        val currentCamera = camera ?: return
        val state = _zoomState.value
        currentCamera.cameraControl.setZoomRatio(
            ratio.coerceIn(state.minZoomRatio, state.maxZoomRatio)
        )
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun selectWidestBackCamera(provider: ProcessCameraProvider): CameraSelector {
        val backCameras = provider.availableCameraInfos.filter {
            it.lensFacing == CameraSelector.LENS_FACING_BACK
        }
        if (backCameras.isEmpty()) {
            return CameraSelector.DEFAULT_BACK_CAMERA
        }

        // 1. Prefer a logical back camera that supports zoomRatio < 1.0 (e.g., 0.5x / 0.6x)
        val logicalWideCamera = backCameras.minByOrNull { info ->
            info.zoomState.value?.minZoomRatio ?: 1.0f
        }
        if (logicalWideCamera != null && (logicalWideCamera.zoomState.value?.minZoomRatio ?: 1.0f) < 0.99f) {
            return selectorForCameraInfo(logicalWideCamera)
        }

        // 2. Fallback: pick the back camera with the shortest focal length
        val shortestFocalCamera = backCameras.minByOrNull { info ->
            val focalLengths = Camera2CameraInfo.from(info)
                .getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            focalLengths?.minOrNull() ?: Float.MAX_VALUE
        }

        return if (shortestFocalCamera != null) {
            selectorForCameraInfo(shortestFocalCamera)
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun selectorForCameraInfo(target: CameraInfo): CameraSelector {
        val targetId = Camera2CameraInfo.from(target).cameraId
        return CameraSelector.Builder()
            .addCameraFilter { infos ->
                infos.filter { Camera2CameraInfo.from(it).cameraId == targetId }
            }
            .build()
    }

    fun release() {
        cameraProvider?.unbindAll()
        camera = null
    }

    companion object {
        private const val TAG = "WideCameraManager"
    }
}
