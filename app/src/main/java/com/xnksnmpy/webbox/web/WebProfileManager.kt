package com.xnksnmpy.webbox.web

import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature

/**
 * 会话隔离核心：每个站点对应一个独立命名的 WebView Profile。
 * Profile 拥有独立的 Cookie / localStorage / 缓存，数据由系统 WebView 持久化到磁盘，
 * 重开 APP 后登录态不丢；不同 Profile 之间、以及与系统浏览器之间完全隔离。
 */
object WebProfileManager {

    /** MULTI_PROFILE 需要较新的系统 WebView 组件（Chromium 116+）支持 */
    val profileSupported: Boolean
        get() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    private fun profileName(siteId: String) = "site_$siteId"

    /** 取或创建站点专属 Profile；不支持时返回 null（降级为共享默认会话） */
    fun profileFor(siteId: String): Profile? {
        if (!profileSupported) return null
        return try {
            ProfileStore.getInstance().getOrCreateProfile(profileName(siteId))
        } catch (e: Exception) {
            null
        }
    }

    /** 删除站点会话容器及其落盘数据（登录信息一并清除）。有 WebView 正在使用时会失败，尽力而为 */
    fun deleteProfile(siteId: String) {
        if (!profileSupported) return
        try {
            val store = ProfileStore.getInstance()
            val name = profileName(siteId)
            store.getProfile(name)?.cookieManager?.removeAllCookies(null)
            store.deleteProfile(name)
        } catch (_: Exception) {
        }
    }
}
