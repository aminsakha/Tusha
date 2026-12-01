package com.example.tusha.ui.settings

import android.app.Activity
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.tusha.R
import com.example.tusha.data.local.BankAccount
import com.example.tusha.data.preferences.Settings
import com.example.tusha.data.repository.Ledger
import com.example.tusha.data.sms.Bank
import com.example.tusha.ui.TushaViewModel
import com.example.tusha.ui.components.*
import com.example.tusha.ui.onboarding.BackgroundGuidance
import com.example.tusha.ui.onboarding.SmsPermissions
import java.util.UUID

@Composable
fun SettingsScreen(settings: Settings, vm: TushaViewModel, sync: WorkInfo?, recovery: WorkInfo?,
                   accounts: () -> Unit, tags: () -> Unit) {
    var fileAction by rememberSaveable { mutableStateOf<String?>(null) }
    var uri by remember { mutableStateOf<Uri?>(null) }
    var csvWarning by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        uri = if (it.resultCode == Activity.RESULT_OK) it.data?.data else null
        val result = uri
        if (result != null && fileAction == "csv") {
            vm.exportCsv(result)
            uri = null
        }
        if (uri == null) fileAction = null
    }
    val busy by vm.saving.collectAsStateWithLifecycle()
    Page {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column {
                    SettingsDestination("حساب‌های بانکی", onClick = accounts)
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    SettingsDestination("دسته‌بندی‌ها و محبوب‌ها", onClick = tags)
                }
            }
        }
        item { SmsPermissions(vm, sync) }
        item { PlanningReminderSettings(settings, vm, busy) }
        item {
            Panel {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("اعلان بررسی", style = MaterialTheme.typography.titleMedium)
                        Text("نمایش مبلغ و دسته‌های محبوب پس از باز کردن قفل.", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(settings.notifications, vm::notifications, enabled = !busy)
                }
                Text(if (recovery != null && !recovery.state.isFinished) "بررسی دوره‌ای زمان‌بندی شده است."
                    else "بررسی دوره‌ای پس از فعال‌سازی پیامک آغاز می‌شود.", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = vm::reprocess, enabled = !busy) { Text("بازخوانی پیامک‌های ذخیره‌شده") }
            }
        }
        item { BackgroundGuidance() }
        item {
            Panel {
                Section("حریم خصوصی و پشتیبان", "اطلاعات روی دستگاه می‌ماند. فایل پشتیبان با گذرواژه رمزگذاری می‌شود.")
                TextButton(onClick = {
                    fileAction = "export"
                    picker.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        type = "application/octet-stream"
                        addCategory(Intent.CATEGORY_OPENABLE)
                        putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                        putExtra(Intent.EXTRA_TITLE, "tusha-backup.tusha")
                    })
                }, enabled = !busy) { Text("خروجی پشتیبان محلی") }
                TextButton(onClick = { csvWarning = true }, enabled = !busy) { Text("خروجی CSV تراکنش‌های تأییدشده") }
                TextButton(onClick = {
                    fileAction = "restore"
                    picker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        type = "*/*"
                        addCategory(Intent.CATEGORY_OPENABLE)
                        putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                    })
                }, enabled = !busy) { Text("بازیابی از پشتیبان") }
            }
        }
    }
    if (csvWarning) AlertDialog(
        onDismissRequest = { csvWarning = false }, title = { Text("خروجی CSV") },
        text = { Text("این فایل مبلغ و دستهٔ تراکنش‌های تأییدشده را بدون رمزگذاری ذخیره می‌کند.") },
        confirmButton = { TextButton(onClick = {
            csvWarning = false
            fileAction = "csv"
            picker.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                type = "text/csv"
                addCategory(Intent.CATEGORY_OPENABLE)
                putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                putExtra(Intent.EXTRA_TITLE, "tusha-transactions.csv")
            })
        }) { Text("انتخاب محل ذخیره") } },
        dismissButton = { TextButton(onClick = { csvWarning = false }) { Text("انصراف") } },
    )
    uri?.let { file ->
        val restore = fileAction == "restore"
        var password by remember(file) { mutableStateOf("") }
        val dismiss = { uri = null; fileAction = null }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(if (restore) "بازیابی پشتیبان" else "رمزگذاری پشتیبان") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (restore) "بازیابی به دفتر بدون تراکنش و پیامک نیاز دارد. تنظیمات حساب‌ها و دسته‌ها از فایل خوانده می‌شوند."
                        else "برای باز کردن فایل به این گذرواژه نیاز دارید. حداقل ۱۲ نویسه وارد کنید.")
                    TushaTextField(password, { password = it.take(256) }, visualTransformation = PasswordVisualTransformation(),
                        label = { Text("گذرواژه") }, singleLine = true)
                }
            },
            confirmButton = { Button(onClick = {
                if (restore) vm.restore(file, password) else vm.export(file, password)
                dismiss()
            }, enabled = password.length >= 12 && !busy) { Text(if (restore) "بازیابی" else "ذخیره") } },
            dismissButton = { TextButton(onClick = dismiss) { Text("انصراف") } },
        )
    }
}

@Composable
private fun PlanningReminderSettings(settings: Settings, vm: TushaViewModel, busy: Boolean) {
    val context = LocalContext.current
    val notifications = remember(context) { NotificationManagerCompat.from(context) }
    var canNotify by remember { mutableStateOf(notifications.areNotificationsEnabled()) }
    var exact by remember { mutableStateOf(vm.canSchedulePlanningExactly()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        canNotify = notifications.areNotificationsEnabled()
        vm.refreshPlanningReminder()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        exact = vm.canSchedulePlanningExactly()
        canNotify = notifications.areNotificationsEnabled()
    }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("یادآور برنامه‌ریزی ماهانه", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(
                settings.planningReminder,
                { vm.configurePlanning(it, settings.planningDay, settings.planningHour) },
                enabled = !busy,
            )
        }
        if (settings.planningReminder) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Select("روز شمسی", settings.planningDay, (1..31).toList(), ::count, Modifier.weight(1f), enabled = !busy) {
                    vm.configurePlanning(true, it, settings.planningHour)
                }
                Select("ساعت تهران", settings.planningHour, (0..23).toList(), { count(it) + ":۰۰" },
                    Modifier.weight(1f), enabled = !busy) { vm.configurePlanning(true, settings.planningDay, it) }
            }
            if (settings.planningDay > 29) {
                Text("در ماه کوتاه‌تر، یادآور در آخرین روز می‌رسد.", style = MaterialTheme.typography.bodySmall)
            }
            if (!canNotify) {
                TextButton(onClick = {
                    if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else context.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Text("اجازهٔ اعلان") }
            }
            if (Build.VERSION.SDK_INT >= 31 && !exact) {
                Text("بدون دسترسی به یادآور دقیق، اعلان ممکن است با تأخیر برسد.",
                    style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.fromParts("package", context.packageName, null))) }
                }) { Text("فعال‌کردن یادآور دقیق") }
            }
        }
    }
}

@Composable
private fun SettingsDestination(title: String, onClick: () -> Unit) {
    ListItem(
        trailingContent = { Glyph(R.drawable.ic_back, modifier = Modifier.size(20.dp).scale(scaleX = -1f, scaleY = 1f)) },
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    ) { Text(title) }
}

@Composable
fun AccountsScreen(ledger: Ledger, vm: TushaViewModel) {
    var edit by rememberSaveable { mutableStateOf<String?>(null) }
    val busy by vm.saving.collectAsStateWithLifecycle()
    Page {
        item { Button(onClick = { edit = "new" }, modifier = Modifier.fillMaxWidth()) { Text("افزودن حساب") } }
        items(ledger.accounts, key = { it.id }) { account ->
            BankCard(account.bank) {
                Row(
                    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BankLogo(account.bank)
                    Text(account.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { edit = account.id }) { Text("ویرایش") }
                }
            }
        }
    }
    edit?.let { id ->
        val existing = ledger.accountsById[id]
        val newId = rememberSaveable(id) { UUID.randomUUID().toString() }
        var name by rememberSaveable(id) { mutableStateOf(existing?.name.orEmpty()) }
        var identifier by remember(id) { mutableStateOf(existing?.identifier.orEmpty()) }
        var bank by rememberSaveable(id) { mutableStateOf(existing?.bank ?: Bank.OTHER) }
        val hasNumber = bank in setOf(Bank.PASARGAD, Bank.WEPOD, Bank.BLU)
        AlertDialog(
            onDismissRequest = { edit = null }, title = { Text("مشخصات حساب") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TushaTextField(name, { name = it.take(60) }, label = { Text("نام حساب") }, singleLine = true)
                    if (existing == null) Select("", bank,
                        Bank.entries.filter { it != Bank.BLU || ledger.accounts.none { a -> a.bank == Bank.BLU } },
                        ::bankName) { bank = it; identifier = "" }
                    if (hasNumber) TushaTextField(identifier, { identifier = it.take(28) }, singleLine = true,
                        textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                        label = { Text(if (bank == Bank.BLU) "شمارهٔ شبا" else "شمارهٔ حساب") })
                }
            },
            confirmButton = { Button(onClick = {
                vm.saveAccount(BankAccount(existing?.id ?: newId, name, bank, identifier.takeIf { hasNumber })) { edit = null }
            }, enabled = name.isNotBlank() && !busy) { Text("ذخیره") } },
            dismissButton = { TextButton(onClick = { edit = null }) { Text("انصراف") } },
        )
    }
}

private fun bankName(bank: Bank) = when (bank) {
    Bank.PASARGAD -> "پاسارگاد"
    Bank.WEPOD -> "ویپاد"
    Bank.BLU -> "بلوبانک"
    Bank.CASH -> "نقدی"
    Bank.OTHER -> "حساب دیگر"
}
