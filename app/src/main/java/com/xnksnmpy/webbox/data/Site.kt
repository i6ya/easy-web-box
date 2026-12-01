package com.xnksnmpy.webbox.data

/**
 * 一个站点 = 一个独立会话容器
 *
 * @param id        随机 uuid（hex），同时用作 WebView Profile 名后缀，创建后不可变
 * @param name      用户自定义名称，首页卡片与浏览页顶栏展示，用于辨认登录身份
 * @param url       站点首页地址
 * @param lastUrl   上次浏览到的页面地址，重开 APP 恢复用
 * @param desktopUa true 时使用桌面版 User-Agent
 * @param keepAlive true 时切走站点保留页面状态（WebView 暂存不销毁），切回来不刷新
 * @param hideUrl   true 时只展示自定义名称，不显示网址与网页标题（抽屉副标题、顶栏地址栏）
 */
data class Site(
    val id: String,
    val name: String,
    val url: String,
    val lastUrl: String? = null,
    val desktopUa: Boolean = false,
    val keepAlive: Boolean = false,
    val hideUrl: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)
