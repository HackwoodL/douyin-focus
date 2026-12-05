package io.github.hackwoodl.douyinfocus.core.logic

/**
 * 纯 Kotlin 的抖音 Fragment 识别与安全名单规则引擎。
 * 适配抖音 41.3.0 及主流信息流页面，不依赖 Android 框架便于单元测试。
 */
object FeedMatcher {

    data class FeedRule(val keyword: String, val feedKey: String, val label: String)

    sealed interface MatchResult {
        data class Feed(val feedKey: String, val label: String) : MatchResult
        data object Excluded : MatchResult
        data object NonFeed : MatchResult
    }

    const val CATCHALL_KEY = "feed_catchall"
    const val FEED_FOLLOWING_KEY = "feed_following"

    val FEED_FRAGMENT_RULES: List<FeedRule> = listOf(
        FeedRule("recommendfragment", "feed_recommend", "推荐"),
        FeedRule("feedfollowfragment", FEED_FOLLOWING_KEY, "关注"),
        FeedRule("followpagecontainer", FEED_FOLLOWING_KEY, "关注"),
        FeedRule("feedfamiliar", "feed_friends", "朋友"),
        FeedRule("familiarfeed", "feed_friends", "朋友"),
        FeedRule("friendsfeed", "feed_friends", "朋友"),
        FeedRule("familiarrecfriends", "feed_friends", "朋友"),
        FeedRule("nearby", "feed_nearby", "同城"),
        FeedRule("ecmall", "feed_mall", "商城"),
        FeedRule("supermall", "feed_mall", "商城"),
        FeedRule("shoppingmall", "feed_mall", "商城"),
        FeedRule("livesquare", "feed_live", "直播"),
        FeedRule("livetabfeed", "feed_live", "直播"),
        FeedRule("livesubmultitab", "feed_live", "直播"),
        FeedRule("livefeed", "feed_live", "直播"),
        FeedRule("hotsearch", "feed_hot", "热点"),
        FeedRule("hotspot", "feed_hot", "热点"),
        FeedRule("newschannel", "feed_hot", "热点"),
        FeedRule("groupon", "feed_groupon", "团购"),
        FeedRule("locallife", "feed_groupon", "团购"),
        FeedRule("playlet", "feed_drama", "短剧"),
        FeedRule("theaterentrance", "feed_theater", "放映厅"),
        FeedRule("theatertoppage", "feed_theater", "放映厅"),
        FeedRule("doublecolumnfragment", "feed_c2", "双列流"),
        FeedRule("c2feedhometab", "feed_c2", "双列流")
    )

    val FEED_NAME_KEYWORDS = listOf(
        "feedfragment", "feedchannelfragment", "multitabfeedfragment",
        "feedhometab", "tabfeedchannel", "c2feed"
    )

    val HOME_CONTAINER_KEYWORDS = listOf(
        "mainfragment", "mainpagefragment", "mainrootfragment", "familiarfragment"
    )

    val CONTAINER_DENY_KEYWORDS = listOf(
        "mainfragment", "mainrootfragment", "mainpagefragment", "rootfragment",
        "familiarfragment", "socialtabfragment",
        "sidebar", "dialog", "popup", "halfscreen"
    )

    val EXCLUDE_FRAGMENT_KEYWORDS = listOf(
        "search", "result", "detail", "profile", "user",
        "message", "chat", "session", ".im.", "imchat", "immessage",
        "imsession", "imconversation", "imnotice", "imcontact",
        "notice", "notification", "feedliveshare",
        "comment", "setting", "login", "publish", "shoot", "record", "edit",
        "webview", "browser", "h5"
    )

    val VIDEO_MARKER_KEYWORDS = listOf(
        "VideoViewHolderRootView",
        "VideoPinchViewContainer"
    )

    fun isHomeContainerName(className: String): Boolean {
        val lower = className.lowercase()
        return HOME_CONTAINER_KEYWORDS.any { lower.contains(it) }
    }

    fun isContainerDenied(className: String): Boolean {
        val lower = className.lowercase()
        return CONTAINER_DENY_KEYWORDS.any { lower.contains(it) }
    }

    /** 识别抖音首页宿主 Activity（MainActivity / SplashActivity），排除子页面与私信独立主界面。 */
    fun isMainHostActivityName(className: String): Boolean {
        return className == "com.ss.android.ugc.aweme.main.MainActivity" ||
            className == "com.ss.android.ugc.aweme.splash.SplashActivity" ||
            className.endsWith(".main.MainActivity")
    }

    /**
     * 综合匹配一个 Fragment：
     * 1. 特例处理首页/朋友图文流（PhotosPageFragment 含 detail，但挂在首页或朋友容器下）；
     * 2. 安全名单排除（搜索 / 详情 / 主页 / 私信 / 评论 / 拍摄等绝不涂黑）；
     * 3. 精确 Feed 规则 -> 泛化名称关键词 -> FeedFragment 继承链首帧兜底 -> 视频视图结构兜底。
     */
    fun classify(
        fragmentClassName: String,
        isUnderHomeContainer: Boolean,
        hasVideoMarker: Boolean = false,
        isFeedSubclass: Boolean = false
    ): MatchResult {
        val lower = fragmentClassName.lowercase()

        if (lower.contains("photos")) {
            return if (isUnderHomeContainer) {
                MatchResult.Feed(CATCHALL_KEY, "精选图文")
            } else {
                MatchResult.Excluded
            }
        }

        if (EXCLUDE_FRAGMENT_KEYWORDS.any { lower.contains(it) }) {
            return MatchResult.Excluded
        }

        FEED_FRAGMENT_RULES.firstOrNull { lower.contains(it.keyword) }?.let {
            return MatchResult.Feed(it.feedKey, it.label)
        }

        if (FEED_NAME_KEYWORDS.any { lower.contains(it) }) {
            return MatchResult.Feed(CATCHALL_KEY, "信息流")
        }

        if (isFeedSubclass && !isContainerDenied(fragmentClassName)) {
            return MatchResult.Feed(CATCHALL_KEY, "信息流")
        }

        if (hasVideoMarker && !isContainerDenied(fragmentClassName)) {
            return MatchResult.Feed(CATCHALL_KEY, "视频流")
        }

        return MatchResult.NonFeed
    }
}
