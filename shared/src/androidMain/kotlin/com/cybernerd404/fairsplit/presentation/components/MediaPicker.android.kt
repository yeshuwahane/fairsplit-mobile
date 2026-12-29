package com.cybernerd404.fairsplit.presentation.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.cybernerd404.fairsplit.data.local.compressReceiptImageFile
import com.cybernerd404.fairsplit.data.local.savePendingReceiptBytes
import com.cybernerd404.fairsplit.data.remote.datasource.RemoteSyncDataSource
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.mp.KoinPlatformTools
import java.io.File
import java.io.FileOutputStream

private const val PREFS_MEDIA = "fairsplit_media_prefs"
private const val KEY_PENDING_CAM = "key_pending_camera_path"
private val mediaUploadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

@Composable
actual fun rememberMediaPickerLauncher(
    onImagePicked: (uri: String) -> Unit,
    onPermissionDenied: ((permission: String) -> Unit)?,
    onImagePickedWithBase64: ((uri: String, base64: String?) -> Unit)?,
    folder: String,
    onImageProcessingStarted: ((localPreviewUri: String?) -> Unit)?
): MediaPickerLauncher {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var currentCameraPath by remember { mutableStateOf<String?>(null) }

    val syncDataSource = remember {
        try {
            KoinPlatformTools.defaultContext().get().getOrNull<RemoteSyncDataSource>()
        } catch (e: Exception) {
            null
        }
    }

    // Helper to compress image, upload to Supabase via backend, or persist offline for OutboxSyncManager
    // Runs on mediaUploadScope so closing a modal or navigating never cancels an in-flight upload
    fun uploadAndDeliverImage(file: File, fallbackUri: String? = null) {
        mediaUploadScope.launch {
            val compressedBytes = try {
                if (file.exists() && file.length() > 0) compressReceiptImageFile(file) else null
            } catch (e: Exception) {
                Napier.w("Image compression failed: ${e.message}")
                null
            }
            val base64 = compressedBytes?.let {
                android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP)
            }

            val remoteUrl = try {
                if (base64 != null) {
                    syncDataSource?.uploadImage(file.name, base64, "image/jpeg", folder)
                } else null
            } catch (e: Exception) {
                Napier.w("Image upload failed: ${e.message}")
                null
            }

            val finalUri = if (!remoteUrl.isNullOrBlank()) {
                // Cleanup temporary cache capture once uploaded to Supabase
                runCatching { file.delete() }
                remoteUrl
            } else if (compressedBytes != null && compressedBytes.isNotEmpty()) {
                // Save compressed copy in app filesDir/pending_receipts so OS cache cleanup never deletes offline receipts
                runCatching {
                    val savedFile = savePendingReceiptBytes(context, compressedBytes, file.name)
                    runCatching { file.delete() }
                    savedFile.absolutePath
                }.getOrElse {
                    if (file.exists()) file.absolutePath else fallbackUri ?: ""
                }
            } else {
                if (file.exists()) file.absolutePath else fallbackUri ?: ""
            }

            withContext(Dispatchers.Main) {
                onImagePicked(finalUri)
                onImagePickedWithBase64?.invoke(finalUri, base64)
            }
        }
    }

    // Process picked gallery Uri safely
    fun handlePickedGalleryUri(uri: Uri?) {
        if (uri == null) return
        onImageProcessingStarted?.invoke(uri.toString())
        mediaUploadScope.launch {
            try {
                val tempFile = File(context.cacheDir, "gallery_${System.currentTimeMillis()}.jpg")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        input.copyTo(output)
                    }
                }
                uploadAndDeliverImage(tempFile, uri.toString())
            } catch (e: Exception) {
                Napier.e("Failed to process picked gallery image: ${e.message}", e)
                withContext(Dispatchers.Main) {
                    onImagePicked(uri.toString())
                    onImagePickedWithBase64?.invoke(uri.toString(), null)
                }
            }
        }
    }

    // Modern Photo Picker (API 30+)
    val pickVisualMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        handlePickedGalleryUri(uri)
    }

    // Legacy GetContent fallback
    val galleryFallbackLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        handlePickedGalleryUri(uri)
    }

    // High-Resolution Native Camera Launcher
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        val prefs = context.getSharedPreferences(PREFS_MEDIA, Context.MODE_PRIVATE)
        val savedPath = prefs.getString(KEY_PENDING_CAM, null)
        val path = savedPath ?: currentCameraPath

        if (success && path != null) {
            val file = File(path)
            if (file.exists() && file.length() > 0) {
                onImageProcessingStarted?.invoke(file.absolutePath)
                uploadAndDeliverImage(file)
            }
        }
    }

    fun launchCameraInternal() {
        try {
            val storageDir = File(context.cacheDir, "camera_receipts")
            if (!storageDir.exists()) {
                storageDir.mkdirs()
            }
            val photoFile = File.createTempFile(
                "receipt_cam_${System.currentTimeMillis()}_",
                ".jpg",
                storageDir
            )
            currentCameraPath = photoFile.absolutePath
            context.getSharedPreferences(PREFS_MEDIA, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_PENDING_CAM, photoFile.absolutePath)
                .apply()

            val photoUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                photoFile
            )
            cameraLauncher.launch(photoUri)
        } catch (e: Exception) {
            Napier.e("Failed to launch camera: ${e.message}", e)
        }
    }

    // Permission launcher for Camera
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            launchCameraInternal()
        } else {
            onPermissionDenied?.invoke("Camera")
        }
    }

    return remember(pickVisualMediaLauncher, galleryFallbackLauncher, cameraLauncher, permissionLauncher, context) {
        object : MediaPickerLauncher {
            override fun launch(source: ImageSource) {
                when (source) {
                    ImageSource.GALLERY -> {
                        try {
                            pickVisualMediaLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        } catch (e: Exception) {
                            try {
                                galleryFallbackLauncher.launch("image/*")
                            } catch (e2: Exception) {
                                Napier.e("Failed to launch gallery: ${e2.message}", e2)
                            }
                        }
                    }
                    ImageSource.CAMERA -> {
                        val hasPermission = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED

                        if (hasPermission) {
                            launchCameraInternal()
                        } else {
                            try {
                                permissionLauncher.launch(Manifest.permission.CAMERA)
                            } catch (e: Exception) {
                                Napier.e("Failed to request camera permission: ${e.message}", e)
                            }
                        }
                    }
                }
            }
        }
    }
}
