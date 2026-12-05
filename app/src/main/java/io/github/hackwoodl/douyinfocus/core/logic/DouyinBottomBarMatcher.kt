package io.github.hackwoodl.douyinfocus.core.logic

import io.github.hackwoodl.douyinfocus.core.model.ModuleConfig

enum class BottomTabKind {
    HOME,
    FRIENDS,
    MALL,
    PUBLISH,
    MESSAGES,
    PROFILE,
    OTHER
}

/**
 * 纯 Kotlin 的抖音底部导航栏 Tab 分类与显隐决策器。
 * 基于抖音 41.3.0 实机 DEX 验证的 BottomTab ID 与类型标识：
 * - homepage_home / HOME / 首页 -> HOME（永远保留）
 * - homepage_familiar / FAMILIAR / FRIENDS / 朋友 -> FRIENDS
 * - homepage_mall / homepage_shop / MALL / SHOP / 商城 -> MALL
 * - homepage_publish / PUBLISH / 拍摄 / 发布 / + -> PUBLISH
 * - homepage_notification / NOTIFICATION / 消息 -> MESSAGES
 * - homepage_profile / profile_my / USER / 我 -> PROFILE（永远保留）
 */
object DouyinBottomBarMatcher {

    const val TAG_HOME = "HOME"
    const val ID_HOME = "homepage_home"

    fun classifyTab(
        tabId: String? = null,
        tabType: String? = null,
        contentDesc: String? = null,
        labelText: String? = null
    ): BottomTabKind {
        classifyToken(tabId)?.let { return it }
        classifyToken(tabType)?.let { return it }
        classifyLabel(labelText)?.let { return it }
        classifyLabel(contentDesc)?.let { return it }
        return BottomTabKind.OTHER
    }

    private fun classifyToken(raw: String?): BottomTabKind? {
        val token = raw?.trim()?.lowercase()?.ifEmpty { null } ?: return null
        return when {
            token == "home" || token == "homepage_home" || token == "homepage_hot" -> BottomTabKind.HOME
            token == "user" || token == "profile" || token == "profile_my" ||
                token == "homepage_profile" || token == "homepage_personal" -> BottomTabKind.PROFILE
            token == "familiar" || token == "friends" || token == "homepage_familiar" ||
                token == "friends_tab" || token.contains("familiar") -> BottomTabKind.FRIENDS
            token == "mall" || token == "shop" || token == "homepage_mall" ||
                token == "homepage_shop" || token == "homepage_shopping" ||
                token.contains("mall") || token.contains("ecom") -> BottomTabKind.MALL
            token == "publish" || token == "shoot" || token == "homepage_publish" ||
                token == "homepage_camera" || token.contains("publish") || token.contains("shoot") -> BottomTabKind.PUBLISH
            token == "notification" || token == "inbox" || token == "message" ||
                token == "homepage_notification" || token.contains("notification") || token.contains("inbox") -> BottomTabKind.MESSAGES
            else -> null
        }
    }

    private fun classifyLabel(raw: String?): BottomTabKind? {
        val label = raw?.trim()?.lowercase()?.ifEmpty { null } ?: return null
        return when {
            label == "首页" || label == "home" || label.startsWith("首页") -> BottomTabKind.HOME
            label == "我" || label == "我的" || label == "me" || label == "profile" ||
                label.startsWith("我，") || label.startsWith("我,") -> BottomTabKind.PROFILE
            label == "朋友" || label == "好友" || label == "friends" ||
                label.startsWith("朋友") -> BottomTabKind.FRIENDS
            label == "商城" || label == "购物" || label == "shop" || label == "mall" ||
                label.startsWith("商城") -> BottomTabKind.MALL
            label == "+" || label == "拍摄" || label == "发布" || label == "创作" ||
                label == "publish" || label == "create" ||
                label.contains("拍摄") || label.contains("发布") -> BottomTabKind.PUBLISH
            label == "消息" || label == "私信" || label == "inbox" || label == "messages" ||
                label.startsWith("消息") -> BottomTabKind.MESSAGES
            else -> null
        }
    }

    /** 永远保留「首页」与「我」；模块总开关关闭时自动全部还原显示。 */
    fun shouldHideTab(kind: BottomTabKind, config: ModuleConfig): Boolean {
        if (!config.masterEnabled) return false
        return when (kind) {
            BottomTabKind.HOME, BottomTabKind.PROFILE, BottomTabKind.OTHER -> false
            BottomTabKind.FRIENDS -> config.hideFriendsTab
            BottomTabKind.MALL -> config.hideMallTab
            BottomTabKind.PUBLISH -> config.hidePublishButton
            BottomTabKind.MESSAGES -> config.hideMessagesTab
        }
    }

    /** 判断当前底部 Tab 是否属于被动信息流容器（首页 / 朋友 / 商城）；消息与个人主页返回 false。 */
    fun isFeedBottomTabTag(tag: String?): Boolean {
        if (tag.isNullOrBlank()) return true
        return when (classifyTab(tabId = tag, tabType = tag)) {
            BottomTabKind.MESSAGES, BottomTabKind.PROFILE, BottomTabKind.PUBLISH -> false
            else -> true
        }
    }
}
