package dev.silly.flight

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/** Small native dialog; only the user's active update flow may open the system installer. */
class UpdateDialog(private val activity: Activity, private val updater: AppUpdater, private val theme: NativeTheme = NativeTheme()) {
    private var dialog: AlertDialog? = null
    private var detail: TextView? = null
    private var progress: ProgressBar? = null
    private var foreground = false
    private val observer: () -> Unit = { render(); advance() }
    init { updater.listener = observer }
    fun resume() { foreground = true; render(); advance() }
    fun pause() { foreground = false }
    fun destroy() {
        if (updater.listener === observer) updater.listener = null
        dialog?.setOnDismissListener(null); dialog?.dismiss(); dialog = null
        detail = null; progress = null
    }
    fun show() {
        if (dialog?.isShowing == true) return
        fun dp(n: Int) = (n * activity.resources.displayMetrics.density).toInt()
        val form = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(12), dp(24), dp(8))
        }
        detail = TextView(activity).apply { textSize = 14f; theme.bind(this, NativeTheme.Role.MUTED); setLineSpacing(dp(4).toFloat(), 1f) }
        progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; theme.bind(this, NativeTheme.Role.PROGRESS) }
        form.addView(detail)
        form.addView(progress, LinearLayout.LayoutParams(-1, dp(8)).apply { topMargin = dp(18) })
        dialog = AlertDialog.Builder(activity).setTitle("앱 업데이트").setView(form)
            .setPositiveButton("업데이트하기", null).setNegativeButton("닫기", null).create().also { box ->
                box.setCanceledOnTouchOutside(false)
                box.setOnCancelListener { updater.cancel() }
                box.setOnDismissListener { if (dialog === box) { dialog = null; detail = null; progress = null } }
                box.show()
                theme.watch(box)
                box.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { updater.cancel(); box.dismiss() }
                box.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    when (updater.state.phase) {
                        AppUpdater.Phase.AVAILABLE -> updater.download()
                        AppUpdater.Phase.READY -> {
                            if (updater.canInstall()) updater.install()
                            else try {
                                activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
                            } catch (_: Exception) {
                                detail?.text = "설정에서 SillyTavern의 ‘이 출처의 앱 설치 허용’을 켜고 돌아와 주세요."
                            }
                        }
                        AppUpdater.Phase.CONFIRM -> advance()
                        AppUpdater.Phase.INSTALLING -> updater.retryInstall()
                        else -> updater.check()
                    }
                }
            }
        if (updater.state.phase in setOf(AppUpdater.Phase.IDLE, AppUpdater.Phase.CURRENT, AppUpdater.Phase.ERROR)) updater.check()
        render(); advance()
    }
    private fun render() {
        val box = dialog ?: return
        val state = updater.state; val phase = state.phase
        val version = "현재 ${updater.currentVersion}"
        detail?.text = when (phase) {
            AppUpdater.Phase.AVAILABLE -> "$version\n새 버전 ${updater.candidate?.tag?.removePrefix("v")}\n\n설치하면 앱이 잠시 종료됩니다. 답장·번역 작업을 마친 뒤 진행해 주세요."
            AppUpdater.Phase.READY -> if (updater.canInstall()) "설치 파일 확인을 마쳤습니다." else "처음 한 번만 SillyTavern의 ‘이 출처의 앱 설치 허용’을 켜 주세요. 돌아오시면 설치를 이어서 진행합니다."
            AppUpdater.Phase.DOWNLOADING -> "${state.message} ${state.percent}%\n다운로드 폴더에는 파일이 남지 않습니다."
            else -> "$version\n\n${state.message.ifEmpty { "새 버전을 확인해 주세요." }}"
        }
        val busy = phase in setOf(AppUpdater.Phase.CHECKING, AppUpdater.Phase.DOWNLOADING, AppUpdater.Phase.STAGING)
        progress?.visibility = if (busy) View.VISIBLE else View.GONE
        progress?.isIndeterminate = phase != AppUpdater.Phase.DOWNLOADING
        progress?.progress = state.percent
        box.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            visibility = if (busy || phase == AppUpdater.Phase.CURRENT) View.GONE else View.VISIBLE
            text = when (phase) {
                AppUpdater.Phase.AVAILABLE -> "업데이트하기"
                AppUpdater.Phase.READY -> if (updater.canInstall()) "설치하기" else "설치 허용하기"
                AppUpdater.Phase.CONFIRM -> "설치 확인"
                AppUpdater.Phase.INSTALLING -> "다시 시도"
                else -> "다시 확인"
            }
        }
        box.getButton(AlertDialog.BUTTON_NEGATIVE).text = if (phase in setOf(AppUpdater.Phase.CHECKING, AppUpdater.Phase.DOWNLOADING, AppUpdater.Phase.READY)) "취소" else "닫기"
    }
    private fun advance() {
        if (!foreground || activity.isFinishing || activity.isDestroyed || dialog?.isShowing != true) return
        if (updater.state.phase == AppUpdater.Phase.READY && updater.canInstall()) updater.install()
        if (updater.state.phase == AppUpdater.Phase.CONFIRM) {
            val intent = updater.takeConfirmation() ?: return
            try { activity.startActivity(intent) }
            catch (_: Exception) { updater.retryInstall() }
        }
    }
}
