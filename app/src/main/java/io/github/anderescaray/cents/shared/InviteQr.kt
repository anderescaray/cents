package io.github.anderescaray.cents.shared

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.ButtonStyle
import io.github.anderescaray.cents.ui.components.CentsButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val QR_SIZE = 640

@Composable
fun InviteQr(code: String) {
    val bitmap by produceState<ImageBitmap?>(null, code) {
        value = null
        value =
            withContext(Dispatchers.Default) {
                BarcodeEncoder().encodeBitmap(code, BarcodeFormat.QR_CODE, QR_SIZE, QR_SIZE).asImageBitmap()
            }
    }
    bitmap?.let { Image(it, stringResource(R.string.sharing_qr), Modifier.size(208.dp)) }
}

@Composable
fun ScanInvite(onCode: (String) -> Unit) {
    val prompt = stringResource(R.string.sharing_scan)
    val scanner =
        rememberLauncherForActivityResult(ScanContract()) { result ->
            result.contents
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let(onCode)
        }
    CentsButton(
        text = prompt,
        style = ButtonStyle.TINTED,
        onClick = {
            scanner.launch(
                ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false).setPrompt(prompt),
            )
        },
    )
}
