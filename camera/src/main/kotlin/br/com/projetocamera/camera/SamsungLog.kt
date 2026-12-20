package br.com.projetocamera.camera

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import br.com.projetocamera.ui.ErrorLog

/** Opens the system picker already in the Samsung camera folder (DCIM/Camera) via EXTRA_INITIAL_URI. */
class OpenCameraFolder : ActivityResultContracts.OpenMultipleDocuments() {
    override fun createIntent(context: Context, input: Array<String>): Intent = super.createIntent(context, input).apply {
        putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:DCIM/Camera"))
    }
}

/** Samsung's camera app (the only public way to record Samsung Log, D3); generic camera as fallback. */
fun openSamsungCamera(ctx: Context, action: String = MediaStore.INTENT_ACTION_VIDEO_CAMERA): Boolean {
    val i = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return runCatching { ctx.startActivity(Intent(i).setPackage("com.sec.android.app.camera")) }.recoverCatching { ctx.startActivity(i) }.isSuccess
}

/** "Gravar em Samsung Log": steps + open the Samsung camera + import the last recording. */
@Composable
fun SamsungLogDialog(onDismiss: () -> Unit, onImported: (List<Uri>) -> Unit) {
    val ctx = LocalContext.current
    val noApp = stringResource(R.string.log_no_camera_app)
    val picker = rememberLauncherForActivityResult(OpenCameraFolder()) { if (it.isNotEmpty()) onImported(it) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.log_title)) },
        text = { Text(stringResource(R.string.log_steps)) },
        confirmButton = { TextButton(onClick = { if (!openSamsungCamera(ctx)) ErrorLog.record("log", noApp); onDismiss() }) { Text(stringResource(R.string.log_open_samsung)) } },
        dismissButton = { TextButton(onClick = { picker.launch(arrayOf("video/*")) }) { Text(stringResource(R.string.log_import_last)) } },
    )
}
