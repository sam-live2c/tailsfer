package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.AppToastMessage
import com.example.ui.TailsferViewModel
import com.example.ui.ToastTone
import com.example.ui.components.ConnectionStatusLabel
import com.example.ui.components.FloatingStatusToast
import com.example.ui.components.NativeQrScannerDialog
import com.example.ui.components.QrCodeDisplayDialog
import com.example.ui.screens.TransferScreen
import com.example.ui.theme.TailsferTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    private val viewModel: TailsferViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TailsferTheme {
                TailsferApp(viewModel = viewModel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TailsferApp(viewModel: TailsferViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var activeToast by remember { mutableStateOf<AppToastMessage?>(null) }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { message ->
            activeToast = message
        }
    }

    LaunchedEffect(activeToast) {
        if (activeToast != null) {
            delay(3200L)
            activeToast = null
        }
    }

    val shareFile: (File, String) -> Unit = { file, mimeType ->
        runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType.ifBlank { "application/octet-stream" }
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share ${file.name}"))
        }.onFailure { err ->
            coroutineScope.launch {
                activeToast = AppToastMessage(
                    "Unable to share file: ${err.message}",
                    ToastTone.Failed
                )
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineMedium
                        )
                    },
                    actions = {
                        ConnectionStatusLabel(
                            status = state.connectionStatus,
                            modifier = Modifier.padding(end = 16.dp)
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            }
        ) { innerPadding ->
            TransferScreen(
                state = state,
                onFilesPicked = viewModel::onFilesPicked,
                onClearFiles = viewModel::clearSelectedFiles,
                onToggleReceivePolicy = viewModel::toggleReceivePolicy,
                onOpenQrGenerator = viewModel::openQrGenerator,
                onOpenQrScanner = viewModel::openQrScanner,
                onStartTransfer = viewModel::startTransfer,
                onStopMidTransfer = viewModel::stopMidTransfer,
                onAcceptOffer = { viewModel.respondToPendingOffer(true) },
                onRejectOffer = { viewModel.respondToPendingOffer(false) },
                onDismissActiveTransfer = viewModel::dismissActiveTransfer,
                onClearHistory = viewModel::clearHistory,
                onShareFile = shareFile,
                modifier = Modifier.padding(innerPadding)
            )
        }

        AnimatedVisibility(
            visible = activeToast != null,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
        ) {
            activeToast?.let { toast ->
                FloatingStatusToast(toast = toast)
            }
        }
    }

    if (state.showQrSheet) {
        QrCodeDisplayDialog(
            deviceName = state.localDeviceName,
            qrMatrix = state.qrMatrix,
            onDismiss = viewModel::closeQrGenerator
        )
    }

    if (state.showScanner) {
        NativeQrScannerDialog(
            onQrCodeDetected = viewModel::onQrScanned,
            onPairLoopback = viewModel::pairSelfLoopback,
            onDismiss = viewModel::closeQrScanner
        )
    }
}
