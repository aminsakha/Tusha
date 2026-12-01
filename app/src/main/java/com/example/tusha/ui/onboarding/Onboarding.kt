package com.example.tusha.ui.onboarding

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.work.WorkInfo
import com.example.tusha.R
import com.example.tusha.ui.TushaViewModel
import com.example.tusha.ui.components.*
import com.example.tusha.ui.isSyncing
import com.example.tusha.ui.theme.Ink
import com.example.tusha.ui.theme.Lime

@Composable
fun Onboarding(vm: TushaViewModel, sync: WorkInfo?) {
    Page {
        item {
            Surface(color = Lime, contentColor = Ink, shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Glyph(R.drawable.ic_notification, modifier = Modifier.size(32.dp))
                    Text("توشا", style = MaterialTheme.typography.displaySmall)
                    Text("پول امروز، توشه فردا", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        item { Section("دفتر مالی شخصی", "پیامک‌های بانکی روی همین دستگاه بررسی می‌شوند. تأیید هر تراکنش با شماست.") }
        item { SmsPermissions(vm, sync) }
        item { BackgroundGuidance() }
        item {
            Button(onClick = vm::finishOnboarding, modifier = Modifier.fillMaxWidth()) {
                Text("ورود به توشا")
            }
        }
    }
}

@Composable
fun SmsPermissions(vm: TushaViewModel, sync: WorkInfo?) {
    val context = LocalContext.current
    var read by remember { mutableStateOf(context.granted(Manifest.permission.READ_SMS)) }
    var receive by remember { mutableStateOf(context.granted(Manifest.permission.RECEIVE_SMS)) }
    var notify by remember { mutableStateOf(Build.VERSION.SDK_INT < 33 || context.granted(Manifest.permission.POST_NOTIFICATIONS)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        read = context.granted(Manifest.permission.READ_SMS)
        receive = context.granted(Manifest.permission.RECEIVE_SMS)
        notify = Build.VERSION.SDK_INT < 33 || context.granted(Manifest.permission.POST_NOTIFICATIONS)
    }
    val requestSms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        read = context.granted(Manifest.permission.READ_SMS)
        receive = context.granted(Manifest.permission.RECEIVE_SMS)
        if (read) vm.sync()
    }
    val requestNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notify = it
    }
    Panel {
        Section("پیامک‌های بانکی", "توشا پیامک‌های بانکی و پیام‌های شبیه تراکنش را برای بررسی نگه می‌دارد.")
        Text("خواندن پیامک · ${if (read) "مجاز" else "غیرفعال"}   دریافت زنده · ${if (receive) "مجاز" else "غیرفعال"}",
            style = MaterialTheme.typography.bodySmall)
        if (!read || !receive) Button(onClick = {
            requestSms.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS))
        }) { Text("اجازهٔ دسترسی به پیامک") }
        if (read) OutlinedButton(onClick = vm::sync, enabled = !sync.isSyncing()) { Text("بررسی دورهٔ مالی جاری") }
        SyncProgress(sync)
        if (!notify && Build.VERSION.SDK_INT >= 33) {
            OutlinedButton(onClick = { requestNotify.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("اجازهٔ اعلان بررسی") }
        }
        if (!read || !receive || !notify) {
            TextButton(onClick = { context.appDetails() }) { Text("مجوزها در تنظیمات اندروید") }
        }
    }
}

@Composable
fun SyncProgress(sync: WorkInfo?) {
    if (sync == null) return
    val data = if (sync.state.isFinished) sync.outputData else sync.progress
    val total = data.getInt("total", 0)
    val processed = data.getInt("processed", 0)
    when (sync.state) {
        WorkInfo.State.RUNNING -> {
            if (total > 0) LinearProgressIndicator(progress = { (processed.toFloat() / total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth()) else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(if (total > 0) "${count(processed)} از ${count(total)} پیام بانکی" else "در حال خواندن پیامک‌ها…")
        }
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> Text("بررسی در صف اندروید است.")
        WorkInfo.State.SUCCEEDED -> Text("${count(processed)} پیام بانکی بررسی شد · ${count(data.getInt("new", 0))} مورد جدید برای بررسی")
        WorkInfo.State.FAILED -> Text("بررسی انجام نشد. مجوز پیامک را بررسی کنید و دوباره تلاش کنید.",
            color = MaterialTheme.colorScheme.error)
        WorkInfo.State.CANCELLED -> Text("بررسی متوقف شد.")
    }
}

@Composable
fun BackgroundGuidance() {
    val context = LocalContext.current
    Panel {
        Section("دریافت در پس‌زمینه")
        Text("در تنظیمات باتری برنامه، حالت «بدون محدودیت» را انتخاب کنید. در شیائومی، «شروع خودکار» را هم روشن کنید.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = {
                context.openSettings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }) { Text("تنظیمات باتری") }
            TextButton(onClick = { context.appDetails() }) { Text("اطلاعات برنامه") }
            if (Build.MANUFACTURER.equals("xiaomi", ignoreCase = true) ||
                Build.BRAND.equals("redmi", ignoreCase = true) || Build.BRAND.equals("poco", ignoreCase = true)) {
                TextButton(onClick = {
                    context.openSettings(Intent().setComponent(ComponentName("com.miui.securitycenter",
                        "com.miui.permcenter.autostart.AutoStartManagementActivity")))
                }) { Text("شروع خودکار") }
            }
        }
        Text("اندروید ممکن است بررسی پس‌زمینه را به تأخیر بیندازد.", style = MaterialTheme.typography.bodySmall)
    }
}

private fun Context.granted(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

private fun Context.appDetails() {
    runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
}

private fun Context.openSettings(intent: Intent) {
    runCatching { startActivity(intent) }.onFailure { appDetails() }
}
