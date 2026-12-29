@file:OptIn(ExperimentalForeignApi::class)

package com.cybernerd404.fairsplit.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.interop.UIKitView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cybernerd404.fairsplit.getPlatform
import io.github.aakira.napier.Napier
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import platform.AVFoundation.*
import platform.CoreGraphics.CGRectZero
import platform.UIKit.UIColor
import platform.UIKit.UIView
import platform.darwin.*

private class QrScanDelegate(
    private val onScanned: (String) -> Unit
) : NSObject(), AVCaptureMetadataOutputObjectsDelegateProtocol {
    override fun captureOutput(
        output: AVCaptureOutput,
        didOutputMetadataObjects: List<*>,
        fromConnection: AVCaptureConnection
    ) {
        didOutputMetadataObjects.firstOrNull()?.let { obj ->
            (obj as? AVMetadataMachineReadableCodeObject)?.stringValue?.let { value ->
                dispatch_async(dispatch_get_main_queue()) {
                    onScanned(value)
                }
            }
        }
    }
}

private class CameraPreviewUIView : UIView(frame = CGRectZero.readValue()) {
    var previewLayer: AVCaptureVideoPreviewLayer? = null
    var captureSession: AVCaptureSession? = null
    // Strong reference so AVFoundation's weak delegate reference does not get released by ARC
    var scanDelegate: QrScanDelegate? = null

    override fun layoutSubviews() {
        super.layoutSubviews()
        previewLayer?.frame = bounds
    }
}

@Composable
actual fun QrScannerScreen(
    onCodeScanned: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val latestOnCodeScanned by rememberUpdatedState(onCodeScanned)
    var scanned by remember { mutableStateOf(false) }

    val isSimulator = remember { getPlatform().isEmulator }
    val hasHardwareCamera = remember {
        !isSimulator && AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo) != null
    }

    var authStatus by remember {
        mutableStateOf(
            if (hasHardwareCamera) {
                AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)
            } else {
                AVAuthorizationStatusDenied
            }
        )
    }

    var activeSession by remember { mutableStateOf<AVCaptureSession?>(null) }

    LaunchedEffect(hasHardwareCamera) {
        scanned = false
        if (hasHardwareCamera && authStatus == AVAuthorizationStatusNotDetermined) {
            AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
                dispatch_async(dispatch_get_main_queue()) {
                    authStatus = if (granted) AVAuthorizationStatusAuthorized else AVAuthorizationStatusDenied
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            scanned = false
            val sessionToStop = activeSession
            if (sessionToStop != null) {
                dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT.toLong(), 0uL)) {
                    if (sessionToStop.isRunning()) {
                        sessionToStop.stopRunning()
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        when {
            !hasHardwareCamera -> {
                Text(
                    text = if (isSimulator) {
                        "Camera is not available on the iOS Simulator.\nTest QR scanning on a physical iPhone or enter the invite code manually."
                    } else {
                        "No camera hardware available on this device."
                    },
                    color = Color.White,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 28.dp)
                )
            }

            authStatus == AVAuthorizationStatusAuthorized -> {
                UIKitView(
                    factory = {
                        val containerView = CameraPreviewUIView().apply {
                            backgroundColor = UIColor.blackColor
                        }

                        val session = AVCaptureSession().apply {
                            sessionPreset = AVCaptureSessionPresetHigh
                        }

                        val device = AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo)
                        if (device != null) {
                            try {
                                val input = AVCaptureDeviceInput.deviceInputWithDevice(device, null)
                                if (input != null && session.canAddInput(input)) {
                                    session.addInput(input)
                                }

                                val metadataOutput = AVCaptureMetadataOutput()
                                if (session.canAddOutput(metadataOutput)) {
                                    session.addOutput(metadataOutput)

                                    val delegate = QrScanDelegate { value ->
                                        if (!scanned) {
                                            scanned = true
                                            latestOnCodeScanned(value)
                                        }
                                    }
                                    containerView.scanDelegate = delegate
                                    metadataOutput.setMetadataObjectsDelegate(
                                        objectsDelegate = delegate,
                                        queue = dispatch_get_main_queue()
                                    )
                                    if (metadataOutput.availableMetadataObjectTypes.contains(AVMetadataObjectTypeQRCode)) {
                                        metadataOutput.metadataObjectTypes = listOf(AVMetadataObjectTypeQRCode)
                                    }
                                }

                                val previewLayer = AVCaptureVideoPreviewLayer.layerWithSession(session).apply {
                                    videoGravity = AVLayerVideoGravityResizeAspectFill
                                    frame = containerView.bounds
                                }
                                containerView.previewLayer = previewLayer
                                containerView.captureSession = session
                                containerView.layer.addSublayer(previewLayer)

                                activeSession = session
                                dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT.toLong(), 0uL)) {
                                    session.startRunning()
                                }
                            } catch (e: Exception) {
                                Napier.e("QR scanner setup failed: ${e.message}")
                            }
                        }
                        containerView
                    },
                    modifier = Modifier.fillMaxSize()
                )

                Text(
                    text = "Point camera at an Epic QR code",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 100.dp)
                )
            }

            authStatus == AVAuthorizationStatusNotDetermined -> {
                Text(
                    text = "Requesting camera access...",
                    color = Color.White,
                    fontSize = 14.sp
                )
            }

            else -> {
                Text(
                    text = "Camera permission is disabled.\nEnable Camera access for FairSplit in iOS Settings.",
                    color = Color.White,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 28.dp)
                )
            }
        }

        // Close button
        IconButton(
            onClick = onDismiss,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp)
                .size(44.dp)
                .background(Color.Black.copy(alpha = 0.6f), CircleShape)
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Close Scanner",
                tint = Color.White
            )
        }
    }
}
