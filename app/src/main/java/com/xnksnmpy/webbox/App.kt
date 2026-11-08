package com.xnksnmpy.webbox

import android.app.Application
import android.content.ComponentCallbacks2
import com.xnksnmpy.webbox.web.WebViewPool

class App : Application() {

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // 内存紧张：释放暂存的页面（下次打开按 lastUrl 恢复），保 APP 活命
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            WebViewPool.destroyAll()
        }
    }
}
