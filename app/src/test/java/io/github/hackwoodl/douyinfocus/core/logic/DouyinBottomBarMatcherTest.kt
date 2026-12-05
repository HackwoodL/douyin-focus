package io.github.hackwoodl.douyinfocus.core.logic

import io.github.hackwoodl.douyinfocus.core.model.ModuleConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DouyinBottomBarMatcherTest {

    @Test
    fun classifiesDouyin41TabIdsAndLabelsAccurately() {
        assertEquals(BottomTabKind.HOME, DouyinBottomBarMatcher.classifyTab(tabId = "homepage_home"))
        assertEquals(BottomTabKind.HOME, DouyinBottomBarMatcher.classifyTab(tabType = "HOME"))
        assertEquals(BottomTabKind.HOME, DouyinBottomBarMatcher.classifyTab(labelText = "首页"))

        assertEquals(BottomTabKind.FRIENDS, DouyinBottomBarMatcher.classifyTab(tabId = "homepage_familiar"))
        assertEquals(BottomTabKind.FRIENDS, DouyinBottomBarMatcher.classifyTab(tabType = "FAMILIAR"))
        assertEquals(BottomTabKind.FRIENDS, DouyinBottomBarMatcher.classifyTab(labelText = "朋友"))

        assertEquals(BottomTabKind.MALL, DouyinBottomBarMatcher.classifyTab(tabId = "homepage_mall"))
        assertEquals(BottomTabKind.MALL, DouyinBottomBarMatcher.classifyTab(tabType = "MALL"))
        assertEquals(BottomTabKind.MALL, DouyinBottomBarMatcher.classifyTab(labelText = "商城"))

        assertEquals(BottomTabKind.PUBLISH, DouyinBottomBarMatcher.classifyTab(tabId = "homepage_publish"))
        assertEquals(BottomTabKind.PUBLISH, DouyinBottomBarMatcher.classifyTab(tabType = "PUBLISH"))
        assertEquals(BottomTabKind.PUBLISH, DouyinBottomBarMatcher.classifyTab(contentDesc = "拍摄"))

        assertEquals(BottomTabKind.MESSAGES, DouyinBottomBarMatcher.classifyTab(tabId = "homepage_notification"))
        assertEquals(BottomTabKind.MESSAGES, DouyinBottomBarMatcher.classifyTab(tabType = "NOTIFICATION"))
        assertEquals(BottomTabKind.MESSAGES, DouyinBottomBarMatcher.classifyTab(labelText = "消息"))

        assertEquals(BottomTabKind.PROFILE, DouyinBottomBarMatcher.classifyTab(tabId = "homepage_profile"))
        assertEquals(BottomTabKind.PROFILE, DouyinBottomBarMatcher.classifyTab(tabType = "USER"))
        assertEquals(BottomTabKind.PROFILE, DouyinBottomBarMatcher.classifyTab(labelText = "我"))
    }

    @Test
    fun homeAndProfileAreNeverHiddenEvenWhenAllTogglesEnabled() {
        val allHidden = ModuleConfig(
            masterEnabled = true,
            hideFriendsTab = true,
            hideMallTab = true,
            hidePublishButton = true,
            hideMessagesTab = true
        )
        assertFalse(DouyinBottomBarMatcher.shouldHideTab(BottomTabKind.HOME, allHidden))
        assertFalse(DouyinBottomBarMatcher.shouldHideTab(BottomTabKind.PROFILE, allHidden))
        assertFalse(DouyinBottomBarMatcher.shouldHideTab(BottomTabKind.OTHER, allHidden))

        assertTrue(DouyinBottomBarMatcher.shouldHideTab(BottomTabKind.FRIENDS, allHidden))
        assertTrue(DouyinBottomBarMatcher.shouldHideTab(BottomTabKind.MALL, allHidden))
        assertTrue(DouyinBottomBarMatcher.shouldHideTab(BottomTabKind.PUBLISH, allHidden))
        assertTrue(DouyinBottomBarMatcher.shouldHideTab(BottomTabKind.MESSAGES, allHidden))
    }

    @Test
    fun masterDisabledRestoresAllBottomTabs() {
        val disabled = ModuleConfig(
            masterEnabled = false,
            hideFriendsTab = true,
            hideMallTab = true,
            hidePublishButton = true,
            hideMessagesTab = true
        )
        for (kind in BottomTabKind.entries) {
            assertFalse(DouyinBottomBarMatcher.shouldHideTab(kind, disabled))
        }
    }

    @Test
    fun detectsFeedVsSafeBottomTabs() {
        assertTrue(DouyinBottomBarMatcher.isFeedBottomTabTag("HOME"))
        assertTrue(DouyinBottomBarMatcher.isFeedBottomTabTag("homepage_home"))
        assertTrue(DouyinBottomBarMatcher.isFeedBottomTabTag("FAMILIAR"))
        assertTrue(DouyinBottomBarMatcher.isFeedBottomTabTag("homepage_mall"))
        assertFalse(DouyinBottomBarMatcher.isFeedBottomTabTag("NOTIFICATION"))
        assertFalse(DouyinBottomBarMatcher.isFeedBottomTabTag("homepage_notification"))
        assertFalse(DouyinBottomBarMatcher.isFeedBottomTabTag("USER"))
        assertFalse(DouyinBottomBarMatcher.isFeedBottomTabTag("homepage_profile"))
    }
}
