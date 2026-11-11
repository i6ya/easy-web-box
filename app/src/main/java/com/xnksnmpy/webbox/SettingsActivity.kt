package com.xnksnmpy.webbox

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.xnksnmpy.webbox.data.Prefs
import com.xnksnmpy.webbox.databinding.ActivitySettingsBinding

/** 设置页：自动刷新等全局行为开关 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets()

        binding.switchAutoRefresh.isChecked = Prefs.autoRefresh(this)
        binding.switchAutoRefresh.setOnCheckedChangeListener { _, checked ->
            Prefs.setAutoRefresh(this, checked)
        }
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
