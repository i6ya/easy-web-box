package com.xnksnmpy.webbox

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.xnksnmpy.webbox.data.Prefs
import com.xnksnmpy.webbox.data.SiteStore
import com.xnksnmpy.webbox.databinding.ActivitySettingsBinding
import com.xnksnmpy.webbox.web.WebProfileManager
import java.io.File

/** 设置页：自动刷新等全局行为开关 + 版本信息 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets()
        binding.btnBack.setOnClickListener { finish() }

        binding.switchAutoRefresh.isChecked = Prefs.autoRefresh(this)
        binding.switchAutoRefresh.setOnCheckedChangeListener { _, checked ->
            Prefs.setAutoRefresh(this, checked)
        }

        binding.btnClearData.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.clear_confirm_title)
                .setMessage(R.string.clear_confirm_msg)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.settings_clear_data_btn) { _, _ ->
                    val ids = SiteStore(File(filesDir, "sites.json")).load().map { it.id }
                    WebProfileManager.clearAllData(this, ids)
                    setResult(RESULT_OK)
                    Toast.makeText(this, R.string.clear_done, Toast.LENGTH_SHORT).show()
                }
                .show()
        }

        // 版本号来自 build.gradle.kts，每次发布改动时随之递增，用来确认装的是不是最新一版
        val info = packageManager.getPackageInfo(packageName, 0)
        @Suppress("DEPRECATION")
        val code = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        binding.textVersion.text = getString(R.string.settings_version, info.versionName, code)
    }

    /** targetSdk 35 强制 edge-to-edge：按系统栏 insets 内收 */
    private fun applySystemBarInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }
}
