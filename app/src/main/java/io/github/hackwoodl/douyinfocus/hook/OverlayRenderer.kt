package io.github.hackwoodl.douyinfocus.hook

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import io.github.hackwoodl.douyinfocus.XLog
import io.github.hackwoodl.douyinfocus.core.i18n.AppStrings
import io.github.hackwoodl.douyinfocus.core.logic.TimeFormatter
import io.github.hackwoodl.douyinfocus.core.model.BlockReason
import io.github.hackwoodl.douyinfocus.core.model.GateDecision
import io.github.hackwoodl.douyinfocus.core.model.ModuleConfig

/**
 * 宿主进程内的 Material 3 Dark 零依赖视觉渲染器。
 * 1:1 复刻极简 AMOLED 纯黑遮罩、快捷时长选择弹窗（5 / 10 / 15 / 自定义）与放风微胶囊，
 * 完整支持中英文热切换，不向抖音注入任何 Compose/AndroidX 运行时依赖。
 */
class OverlayRenderer(
    private val evaluateCurrentGate: () -> GateDecision,
    private val onStartBrowseRequested: (minutes: Int, context: Context) -> Unit,
    private val onEndBrowseEarlyRequested: (context: Context) -> Unit
) {

    private var floatingPill: TextView? = null

    /**
     * 确保遮罩存在且为最新配置版本；返回 true 表示本次新建或重建了遮罩。
     */
    fun ensureOverlay(root: ViewGroup, config: ModuleConfig, decision: GateDecision.Block): Boolean {
        val existing = root.getTag(HookAnchors.KEY_OVERLAY_REF) as? View
        val existingVer = root.getTag(HookAnchors.KEY_OVERLAY_VERSION) as? Long
        if (existing != null && existing.parent === root && existingVer == config.configVersion) {
            if (existing.visibility != View.VISIBLE) existing.visibility = View.VISIBLE
            if (root.childCount > 0 && root.getChildAt(root.childCount - 1) !== existing) {
                existing.bringToFront()
            }
            refreshOverlayBindings(existing, config, decision)
            return false
        }

        if (existing != null) {
            try { (existing.parent as? ViewGroup)?.removeView(existing) } catch (_: Throwable) {}
        }

        val ctx = root.context
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()
        fun dpf(v: Float): Float = v * d
        val s = AppStrings.of(config.language)

        val overlay = FrameLayout(ctx).apply {
            tag = HookAnchors.OVERLAY_TAG
            setBackgroundColor(Color.BLACK)
            isClickable = true
            isFocusable = true
        }

        val contentCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(24), dp(28), dp(24))
        }

        // 1. 顶部状态徽章芯片
        val badgeView = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(5), dp(12), dp(5))
        }
        contentCol.addView(badgeView, wrapLp(bottomMargin = dp(18)))

        // 2. 主标题
        val titleView = TextView(ctx).apply {
            text = s.overlayTitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            setTextColor(Color.parseColor("#F1F4F8"))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
        }
        contentCol.addView(titleView, wrapLp(bottomMargin = dp(10)))

        // 3. 自定义自律提示语（随 showHint 开关控制）
        val quoteView = TextView(ctx).apply {
            text = s.resolveQuote(config.customQuote)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(Color.parseColor("#9AA3B0"))
            gravity = Gravity.CENTER
            setLineSpacing(dpf(4f), 1f)
            visibility = if (config.showHint) View.VISIBLE else View.GONE
        }
        contentCol.addView(quoteView, wrapLp(bottomMargin = dp(16)))

        // 4. 今日配额/拦截微摘要
        val statsView = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.parseColor("#7E8A99"))
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = roundedRect(
                fillColor = Color.parseColor("#14FFFFFF"),
                strokeColor = Color.TRANSPARENT,
                strokePx = 0,
                radiusPx = dpf(12f)
            )
        }
        contentCol.addView(statsView, wrapLp(bottomMargin = dp(24)))

        // 5. Material 3 胶囊动作按钮
        val actionButton = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            minHeight = dp(48)
            minWidth = dp(188)
            setPadding(dp(26), dp(12), dp(26), dp(12))
            isClickable = true
            isFocusable = true
        }
        contentCol.addView(actionButton, wrapLp(bottomMargin = dp(10)))

        // 6. 按钮下方默认规则说明
        val actionCaption = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.parseColor("#6D7785"))
            gravity = Gravity.CENTER
        }
        contentCol.addView(actionCaption, wrapLp(bottomMargin = dp(24)))

        // 7. 底部极简导航提示（随「显示提示语」开关一并隐藏）
        val footerView = TextView(ctx).apply {
            text = s.overlayFooterHint
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.parseColor("#545D6A"))
            gravity = Gravity.CENTER
            visibility = if (config.showHint) View.VISIBLE else View.GONE
        }
        contentCol.addView(footerView, wrapLp())

        val holder = OverlayHolder(
            badgeView = badgeView,
            titleView = titleView,
            quoteView = quoteView,
            statsView = statsView,
            actionButton = actionButton,
            actionCaption = actionCaption,
            footerView = footerView,
            density = d
        )
        overlay.setTag(TAG_HOLDER, holder)

        actionButton.setOnClickListener { view ->
            onActionPillClicked(view)
        }

        overlay.addView(
            contentCol,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        root.addView(
            overlay,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        overlay.bringToFront()
        root.setTag(HookAnchors.KEY_OVERLAY_REF, overlay)
        root.setTag(HookAnchors.KEY_OVERLAY_VERSION, config.configVersion)

        refreshOverlayBindings(overlay, config, decision)
        startOverlayTicker(overlay)
        return true
    }

    fun removeOverlay(root: ViewGroup) {
        try {
            val ov = root.getTag(HookAnchors.KEY_OVERLAY_REF) as? View ?: return
            (ov.parent as? ViewGroup)?.removeView(ov)
            root.setTag(HookAnchors.KEY_OVERLAY_REF, null)
            root.setTag(HookAnchors.KEY_OVERLAY_VERSION, null)
        } catch (_: Throwable) {}
    }

    private fun refreshOverlayBindings(overlay: View, config: ModuleConfig, decision: GateDecision.Block) {
        val holder = overlay.getTag(TAG_HOLDER) as? OverlayHolder ?: return
        val s = AppStrings.of(config.language)
        val statsText = buildStatsCaption(config, decision, s)
        val cooldownSec = if (decision.reason == BlockReason.COOLDOWN) {
            ((decision.cooldownRemainingMs.coerceAtLeast(0L) + 999L) / 1000L)
        } else {
            -1L
        }
        val stateSig = "${s.isEnglish}|${decision.reason}|$cooldownSec|$statsText|${config.timerEnabled}|${config.showQuotaOnOverlay}|${config.defaultSessionMinutes}|${config.cooldownMinutes}|${decision.curfewWindowText}"
        if (holder.lastStateSig == stateSig) return
        holder.lastStateSig = stateSig
        val d = holder.density

        if (holder.lastIsEnglish != s.isEnglish) {
            holder.titleView.text = s.overlayTitle
            holder.quoteView.text = s.resolveQuote(config.customQuote)
            holder.footerView.text = s.overlayFooterHint
        }

        // 徽章样式与文案
        if (holder.lastBadgeReason != decision.reason || holder.lastIsEnglish != s.isEnglish) {
            holder.lastBadgeReason = decision.reason
            holder.lastIsEnglish = s.isEnglish
            when (decision.reason) {
                BlockReason.READY_TO_BROWSE -> {
                    holder.badgeView.text = s.badgeFocus
                    holder.badgeView.setTextColor(Color.parseColor("#80CBC4"))
                    holder.badgeView.background = roundedRect(Color.parseColor("#1D2E30"), Color.parseColor("#3380CBC4"), (1 * d).toInt(), 999f)
                }
                BlockReason.TIMER_DISABLED -> {
                    holder.badgeView.text = s.badgeHardcore
                    holder.badgeView.setTextColor(Color.parseColor("#B0BEC5"))
                    holder.badgeView.background = roundedRect(Color.parseColor("#1D2228"), Color.parseColor("#2AFFFFFF"), (1 * d).toInt(), 999f)
                }
                BlockReason.COOLDOWN -> {
                    holder.badgeView.text = s.badgeCooldown
                    holder.badgeView.setTextColor(Color.parseColor("#FFCC80"))
                    holder.badgeView.background = roundedRect(Color.parseColor("#2E2314"), Color.parseColor("#44FFCC80"), (1 * d).toInt(), 999f)
                }
                BlockReason.CURFEW -> {
                    holder.badgeView.text = s.badgeCurfew
                    holder.badgeView.setTextColor(Color.parseColor("#CE93D8"))
                    holder.badgeView.background = roundedRect(Color.parseColor("#281D30"), Color.parseColor("#44CE93D8"), (1 * d).toInt(), 999f)
                }
                BlockReason.DAILY_MINUTES_EXCEEDED, BlockReason.DAILY_SESSIONS_EXCEEDED -> {
                    holder.badgeView.text = s.badgeQuotaFull
                    holder.badgeView.setTextColor(Color.parseColor("#EF9A9A"))
                    holder.badgeView.background = roundedRect(Color.parseColor("#2F1B1D"), Color.parseColor("#44EF9A9A"), (1 * d).toInt(), 999f)
                }
            }
        }

        // 今日摘要
        if (config.showQuotaOnOverlay && statsText != null) {
            if (holder.statsView.text?.toString() != statsText) holder.statsView.text = statsText
            if (holder.statsView.visibility != View.VISIBLE) holder.statsView.visibility = View.VISIBLE
        } else {
            if (holder.statsView.visibility != View.GONE) holder.statsView.visibility = View.GONE
        }

        // 主胶囊按钮
        if (!config.timerEnabled) {
            holder.actionButton.visibility = View.GONE
            holder.actionCaption.visibility = View.GONE
            return
        }

        holder.actionButton.visibility = View.VISIBLE
        when (decision.reason) {
            BlockReason.READY_TO_BROWSE -> {
                holder.actionButton.text = s.overlayBrowseButton
                holder.actionButton.setTextColor(Color.parseColor("#003735"))
                holder.actionButton.background = roundedRect(
                    fillColor = Color.parseColor("#80CBC4"),
                    strokeColor = Color.TRANSPARENT,
                    strokePx = 0,
                    radiusPx = 28f * d
                )
                holder.actionButton.alpha = 1f
                val cdText = s.formatDuration(config.cooldownMinutes)
                holder.actionCaption.text = if (config.cooldownMinutes > 0) {
                    s.overlayBrowseCaptionWithCooldown(config.defaultSessionMinutes, cdText)
                } else {
                    s.overlayBrowseCaptionNoCooldown(config.defaultSessionMinutes)
                }
                holder.actionCaption.visibility = View.VISIBLE
            }
            BlockReason.COOLDOWN -> {
                holder.actionButton.text = s.overlayCooldownButton(TimeFormatter.formatCountdown(decision.cooldownRemainingMs))
                holder.actionButton.setTextColor(Color.parseColor("#C2C9D2"))
                holder.actionButton.background = roundedRect(
                    fillColor = Color.parseColor("#191D24"),
                    strokeColor = Color.parseColor("#30FFFFFF"),
                    strokePx = (1 * d).toInt(),
                    radiusPx = 28f * d
                )
                holder.actionButton.alpha = 0.85f
                holder.actionCaption.text = s.overlayCooldownCaption
                holder.actionCaption.visibility = View.VISIBLE
            }
            BlockReason.CURFEW -> {
                holder.actionButton.text = s.overlayCurfewButton(decision.curfewWindowText ?: "")
                holder.actionButton.setTextColor(Color.parseColor("#C5B4CC"))
                holder.actionButton.background = roundedRect(
                    fillColor = Color.parseColor("#1D1924"),
                    strokeColor = Color.parseColor("#30CE93D8"),
                    strokePx = (1 * d).toInt(),
                    radiusPx = 28f * d
                )
                holder.actionButton.alpha = 0.85f
                holder.actionCaption.text = s.overlayCurfewCaption
                holder.actionCaption.visibility = View.VISIBLE
            }
            BlockReason.DAILY_MINUTES_EXCEEDED -> {
                holder.actionButton.text = s.overlayDailyMinButton
                holder.actionButton.setTextColor(Color.parseColor("#D9B0B2"))
                holder.actionButton.background = roundedRect(
                    fillColor = Color.parseColor("#24191B"),
                    strokeColor = Color.parseColor("#30EF9A9A"),
                    strokePx = (1 * d).toInt(),
                    radiusPx = 28f * d
                )
                holder.actionButton.alpha = 0.85f
                holder.actionCaption.text = s.overlayDailyMinCaption(TimeFormatter.formatClockMinute(config.dayResetHour * 60))
                holder.actionCaption.visibility = View.VISIBLE
            }
            BlockReason.DAILY_SESSIONS_EXCEEDED -> {
                holder.actionButton.text = s.overlayDailySessButton
                holder.actionButton.setTextColor(Color.parseColor("#D9B0B2"))
                holder.actionButton.background = roundedRect(
                    fillColor = Color.parseColor("#24191B"),
                    strokeColor = Color.parseColor("#30EF9A9A"),
                    strokePx = (1 * d).toInt(),
                    radiusPx = 28f * d
                )
                holder.actionButton.alpha = 0.85f
                holder.actionCaption.text = s.overlayDailySessCaption(decision.dailySessionsUsed, decision.dailyMaxSessions)
                holder.actionCaption.visibility = View.VISIBLE
            }
            BlockReason.TIMER_DISABLED -> {
                holder.actionButton.visibility = View.GONE
                holder.actionCaption.visibility = View.GONE
            }
        }
    }

    private fun buildStatsCaption(config: ModuleConfig, decision: GateDecision.Block, s: AppStrings): String? {
        val parts = ArrayList<String>()
        if (decision.interceptedToday > 0) {
            parts.add(s.overlayStatIntercepted(decision.interceptedToday))
        }
        if (config.dailyLimitEnabled) {
            parts.add(s.overlayStatBrowsedOf(decision.dailyUsedMinutes, decision.dailyMaxMinutes))
        } else if (decision.dailyUsedMinutes > 0) {
            parts.add(s.overlayStatBrowsed(decision.dailyUsedMinutes))
        }
        return if (parts.isEmpty()) null else parts.joinToString("  |  ")
    }

    private fun startOverlayTicker(overlay: View) {
        val ticker = object : Runnable {
            override fun run() {
                if (!overlay.isAttachedToWindow) return
                val decision = evaluateCurrentGate()
                if (decision is GateDecision.Block) {
                    refreshOverlayBindings(overlay, HostBridgeClient.config, decision)
                    val interval = if (decision.reason == BlockReason.COOLDOWN) 1000L else 5000L
                    overlay.postDelayed(this, interval)
                }
            }
        }
        overlay.postDelayed(ticker, 1000L)
    }

    private fun onActionPillClicked(view: View) {
        try {
            HostBridgeClient.refreshConfigIfNeeded(bypassThrottle = true)
            val cfg = HostBridgeClient.config
            val s = AppStrings.of(cfg.language)
            val decision = evaluateCurrentGate()
            if (decision !is GateDecision.Block) return
            when (decision.reason) {
                BlockReason.READY_TO_BROWSE -> {
                    showDurationPickerDialog(view.context, cfg, decision)
                }
                BlockReason.COOLDOWN -> {
                    val left = TimeFormatter.formatCountdown(decision.cooldownRemainingMs)
                    toast(view.context, s.toastCooldownWait(left))
                }
                BlockReason.CURFEW -> {
                    toast(view.context, s.toastCurfewActive(decision.curfewWindowText ?: ""))
                }
                BlockReason.DAILY_MINUTES_EXCEEDED -> {
                    toast(view.context, s.toastDailyMinFull)
                }
                BlockReason.DAILY_SESSIONS_EXCEEDED -> {
                    toast(view.context, s.toastDailySessFull)
                }
                BlockReason.TIMER_DISABLED -> {}
            }
        } catch (t: Throwable) {
            XLog.e("处理放风按钮点击异常", t)
        }
    }

    /**
     * Material 3 Dark 快捷时长选择弹窗：支持 5 / 10 / 15 分钟与自定义，默认高亮 15 分钟。
     */
    private fun showDurationPickerDialog(
        context: Context,
        config: ModuleConfig,
        decision: GateDecision.Block
    ) {
        val s = AppStrings.of(config.language)
        val act = findActivity(context) ?: run {
            toast(context, s.toastDialogFailed)
            return
        }
        val d = act.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()
        fun dpf(v: Float): Float = v * d

        val allowedMax = decision.allowedMaxMinutes.coerceAtLeast(1)
        val initialMinutes = config.defaultSessionMinutes.coerceIn(1, allowedMax)
        var selectedMinutes = initialMinutes
        var customMode = initialMinutes !in ModuleConfig.QUICK_DURATIONS_MIN

        val dialog = Dialog(act)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedRect(
                fillColor = Color.parseColor("#1A1E26"),
                strokeColor = Color.parseColor("#26FFFFFF"),
                strokePx = dp(1),
                radiusPx = dpf(28f)
            )
            setPadding(dp(22), dp(22), dp(22), dp(18))
        }

        // 标题
        card.addView(TextView(act).apply {
            text = s.pickerTitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTextColor(Color.parseColor("#F1F4F8"))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }, wrapLp(bottomMargin = dp(6)))

        // 副标题说明
        val cdLabel = if (config.cooldownMinutes > 0) s.formatDuration(config.cooldownMinutes) else null
        val remDaily = if (config.dailyLimitEnabled) allowedMax else null
        card.addView(TextView(act).apply {
            text = s.pickerSubtitle(cdLabel, remDaily)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Color.parseColor("#9AA3B0"))
            setLineSpacing(dpf(3f), 1f)
        }, wrapLp(bottomMargin = dp(18)))

        // 快捷胶囊行：5 / 10 / 15 / 自定义
        val chipRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val customContainer = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedRect(
                fillColor = Color.parseColor("#11151B"),
                strokeColor = Color.parseColor("#24FFFFFF"),
                strokePx = dp(1),
                radiusPx = dpf(16f)
            )
            setPadding(dp(12), dp(8), dp(12), dp(8))
            visibility = if (customMode) View.VISIBLE else View.GONE
        }

        val customEdit = EditText(act).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(selectedMinutes.toString())
            setSelection(text.length)
            setTextColor(Color.parseColor("#F1F4F8"))
            setHintTextColor(Color.parseColor("#6D7785"))
            hint = "1 - $allowedMax"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            background = null
            minWidth = dp(64)
        }

        val chipViews = ArrayList<Pair<Int?, TextView>>()

        fun refreshChips() {
            for ((mins, tv) in chipViews) {
                val enabled = mins == null || mins <= allowedMax
                val isSelected = if (mins == null) customMode else (!customMode && selectedMinutes == mins)
                tv.isEnabled = enabled
                tv.alpha = if (enabled) 1f else 0.35f
                if (isSelected) {
                    tv.setTextColor(Color.parseColor("#80CBC4"))
                    tv.background = roundedRect(
                        fillColor = Color.parseColor("#1E3638"),
                        strokeColor = Color.parseColor("#80CBC4"),
                        strokePx = dp(1),
                        radiusPx = dpf(14f)
                    )
                } else {
                    tv.setTextColor(Color.parseColor("#C7CFD9"))
                    tv.background = roundedRect(
                        fillColor = Color.parseColor("#232833"),
                        strokeColor = Color.parseColor("#18FFFFFF"),
                        strokePx = dp(1),
                        radiusPx = dpf(14f)
                    )
                }
            }
            customContainer.visibility = if (customMode) View.VISIBLE else View.GONE
        }

        val options: List<Pair<Int?, String>> =
            ModuleConfig.QUICK_DURATIONS_MIN.map { it to s.pickerQuickChip(it) } + (null to s.pickerCustomChip)

        options.forEachIndexed { idx, (mins, label) ->
            val chip = TextView(act).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                minHeight = dp(40)
                setPadding(dp(8), dp(8), dp(8), dp(8))
                setOnClickListener {
                    if (mins == null) {
                        customMode = true
                        customEdit.setText(selectedMinutes.toString())
                        customEdit.setSelection(customEdit.text.length)
                    } else if (mins <= allowedMax) {
                        customMode = false
                        selectedMinutes = mins
                    }
                    refreshChips()
                }
            }
            chipViews.add(mins to chip)
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx > 0) leftMargin = dp(8)
            }
            chipRow.addView(chip, lp)
        }
        card.addView(chipRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(12)
        })

        // 自定义步进与输入区
        fun makeStepper(label: String, delta: Int) = TextView(act).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(Color.parseColor("#E0E6EE"))
            gravity = Gravity.CENTER
            minWidth = dp(40)
            minHeight = dp(36)
            background = roundedRect(Color.parseColor("#242A35"), Color.TRANSPARENT, 0, dpf(10f))
            setOnClickListener {
                val cur = customEdit.text?.toString()?.trim()?.toIntOrNull() ?: selectedMinutes
                val next = (cur + delta).coerceIn(1, allowedMax)
                selectedMinutes = next
                customEdit.setText(next.toString())
                customEdit.setSelection(customEdit.text.length)
            }
        }
        customContainer.addView(makeStepper("-", -1))
        customContainer.addView(customEdit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        customContainer.addView(TextView(act).apply {
            text = s.pickerCustomUnit
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Color.parseColor("#8D96A3"))
            setPadding(0, 0, dp(10), 0)
        })
        customContainer.addView(makeStepper("+", 1))

        card.addView(customContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(18)
        })
        refreshChips()

        // 底部操作按钮行
        val btnRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        val cancelBtn = TextView(act).apply {
            text = s.pickerCancel
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(Color.parseColor("#9AA3B0"))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener { dialog.dismiss() }
        }
        val startBtn = TextView(act).apply {
            text = s.pickerStart
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(Color.parseColor("#003735"))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = roundedRect(Color.parseColor("#80CBC4"), Color.TRANSPARENT, 0, dpf(20f))
            setPadding(dp(20), dp(10), dp(20), dp(10))
            setOnClickListener {
                val chosen = if (customMode) {
                    (customEdit.text?.toString()?.trim()?.toIntOrNull() ?: selectedMinutes).coerceIn(1, allowedMax)
                } else {
                    selectedMinutes.coerceIn(1, allowedMax)
                }
                dialog.dismiss()
                onStartBrowseRequested(chosen, act)
            }
        }
        btnRow.addView(cancelBtn, wrapLp(rightMargin = dp(8)))
        btnRow.addView(startBtn)
        card.addView(btnRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        dialog.setContentView(card)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.68f)
            val widthPx = (act.resources.displayMetrics.widthPixels * 0.88f).toInt()
            setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        try {
            dialog.show()
        } catch (t: Throwable) {
            XLog.e("显示放风选择弹窗失败", t)
        }
    }

    /**
     * 放风期间的顶部悬浮微胶囊（显示剩余时间；点击可弹窗确认提前结束）。
     */
    fun showOrUpdateFloatingPill(activity: Activity?, remainingMs: Long, isFinalCountdown: Boolean) {
        val act = activity ?: return
        if (act.isDestroyed || act.isFinishing) return
        val decor = (try { act.window?.decorView } catch (_: Throwable) { null }) as? ViewGroup ?: return
        try {
            val d = act.resources.displayMetrics.density
            val s = AppStrings.of(HostBridgeClient.config.language)
            var tv = floatingPill
            if (tv == null || tv.parent !== decor) {
                (tv?.parent as? ViewGroup)?.removeView(tv)
                tv = TextView(act).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    gravity = Gravity.CENTER
                    setPadding((d * 11).toInt(), (d * 5).toInt(), (d * 11).toInt(), (d * 5).toInt())
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { showEarlyEndDialog(act) }
                }
                val statusBarH = getStatusBarHeight(act, (d * 34).toInt())
                val lp = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.END
                ).apply {
                    topMargin = statusBarH + (d * 56).toInt()
                    rightMargin = (d * 12).toInt()
                }
                decor.addView(tv, lp)
                floatingPill = tv
            }

            if (isFinalCountdown) {
                val sec = ((remainingMs + 999L) / 1000L).toInt().coerceAtLeast(1)
                tv.text = s.pillFinalCountdown(sec)
                tv.setTextColor(Color.parseColor("#FFE0B2"))
                tv.background = roundedRect(
                    fillColor = Color.parseColor("#D95C2B00"),
                    strokeColor = Color.parseColor("#88FFB74D"),
                    strokePx = (1 * d).toInt(),
                    radiusPx = 16f * d
                )
            } else if (remainingMs <= ModuleConfig.LAST_MINUTE_PILL_SECONDS * 1000L) {
                val sec = ((remainingMs + 999L) / 1000L).toInt().coerceAtLeast(1)
                tv.text = s.pillLastMinute(sec)
                tv.setTextColor(Color.parseColor("#E2E8F0"))
                tv.background = roundedRect(
                    fillColor = Color.parseColor("#B814181F"),
                    strokeColor = Color.parseColor("#38FFFFFF"),
                    strokePx = (1 * d).toInt(),
                    radiusPx = 16f * d
                )
            } else {
                tv.text = s.pillBrowsing(TimeFormatter.formatCountdown(remainingMs))
                tv.setTextColor(Color.parseColor("#E2E8F0"))
                tv.background = roundedRect(
                    fillColor = Color.parseColor("#B814181F"),
                    strokeColor = Color.parseColor("#38FFFFFF"),
                    strokePx = (1 * d).toInt(),
                    radiusPx = 16f * d
                )
            }
            tv.bringToFront()
        } catch (_: Throwable) {}
    }

    fun removeFloatingPill() {
        try { floatingPill?.let { (it.parent as? ViewGroup)?.removeView(it) } } catch (_: Throwable) {}
        floatingPill = null
    }

    private fun showEarlyEndDialog(act: Activity) {
        if (act.isDestroyed || act.isFinishing) return
        val d = act.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()
        fun dpf(v: Float): Float = v * d

        val cfg = HostBridgeClient.config
        val s = AppStrings.of(cfg.language)
        val dialog = Dialog(act)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedRect(
                fillColor = Color.parseColor("#1A1E26"),
                strokeColor = Color.parseColor("#26FFFFFF"),
                strokePx = dp(1),
                radiusPx = dpf(24f)
            )
            setPadding(dp(22), dp(20), dp(22), dp(16))
        }
        card.addView(TextView(act).apply {
            text = s.earlyEndDialogTitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(Color.parseColor("#F1F4F8"))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }, wrapLp(bottomMargin = dp(8)))

        val cdText = s.formatDuration(cfg.cooldownMinutes)
        card.addView(TextView(act).apply {
            text = if (cfg.cooldownMinutes > 0) {
                s.earlyEndDialogBodyWithCooldown(cdText)
            } else {
                s.earlyEndDialogBodyNoCooldown
            }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Color.parseColor("#9AA3B0"))
        }, wrapLp(bottomMargin = dp(18)))

        val btnRow = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val keepBtn = TextView(act).apply {
            text = s.earlyEndKeepBrowsing
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(Color.parseColor("#9AA3B0"))
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener { dialog.dismiss() }
        }
        val stopBtn = TextView(act).apply {
            text = s.earlyEndLockNow
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(Color.parseColor("#003735"))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = roundedRect(Color.parseColor("#80CBC4"), Color.TRANSPARENT, 0, dpf(20f))
            setPadding(dp(18), dp(10), dp(18), dp(10))
            setOnClickListener {
                dialog.dismiss()
                onEndBrowseEarlyRequested(act)
            }
        }
        btnRow.addView(keepBtn, wrapLp(rightMargin = dp(8)))
        btnRow.addView(stopBtn)
        card.addView(btnRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        dialog.setContentView(card)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.65f)
            setLayout((act.resources.displayMetrics.widthPixels * 0.82f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        try { dialog.show() } catch (_: Throwable) {}
    }

    private fun getStatusBarHeight(ctx: Context, fallbackPx: Int): Int {
        return try {
            val resId = ctx.resources.getIdentifier("status_bar_height", "dimen", "android")
            if (resId > 0) ctx.resources.getDimensionPixelSize(resId) else fallbackPx
        } catch (_: Throwable) {
            fallbackPx
        }
    }

    private fun findActivity(c: Context?): Activity? {
        var ctx = c
        var guard = 0
        while (guard < 12) {
            if (ctx is Activity) return ctx
            ctx = (ctx as? ContextWrapper)?.baseContext ?: break
            guard++
        }
        return null
    }

    private fun roundedRect(fillColor: Int, strokeColor: Int, strokePx: Int, radiusPx: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fillColor)
            if (strokePx > 0 && strokeColor != Color.TRANSPARENT) {
                setStroke(strokePx, strokeColor)
            }
        }

    private fun wrapLp(
        topMargin: Int = 0,
        bottomMargin: Int = 0,
        rightMargin: Int = 0
    ): LinearLayout.LayoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply {
        this.topMargin = topMargin
        this.bottomMargin = bottomMargin
        this.rightMargin = rightMargin
    }

    private fun toast(context: Context, msg: String) {
        try { Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() } catch (_: Throwable) {}
    }

    private data class OverlayHolder(
        val badgeView: TextView,
        val titleView: TextView,
        val quoteView: TextView,
        val statsView: TextView,
        val actionButton: TextView,
        val actionCaption: TextView,
        val footerView: TextView,
        val density: Float,
        var lastStateSig: String? = null,
        var lastBadgeReason: BlockReason? = null,
        var lastIsEnglish: Boolean? = null
    )

    companion object {
        private const val TAG_HOLDER = 0x5EED_CAFE
    }
}
