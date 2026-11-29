package io.github.douyinhomehider.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import io.github.douyinhomehider.core.model.GateDecision
import io.github.douyinhomehider.core.model.ModuleConfig
import io.github.douyinhomehider.core.model.UsageSummary
import io.github.douyinhomehider.ui.components.AppIcons
import io.github.douyinhomehider.ui.screens.HomeTab
import io.github.douyinhomehider.ui.screens.InsightsTab
import io.github.douyinhomehider.ui.screens.RulesTab

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    config: ModuleConfig,
    summary: UsageSummary,
    gateDecision: GateDecision,
    installedDouyinVersion: String?,
    launcherIconHidden: Boolean,
    nowWallMs: Long,
    onUpdateConfig: (ModuleConfig) -> Unit,
    onEndBrowseEarly: () -> Unit,
    onToggleLauncherIconHidden: (Boolean) -> Unit,
    onClearStats: () -> Unit,
    onOpenDouyin: () -> Unit,
    initialTab: Int = 0
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(initialTab) }

    val titles = listOf("抖音自律", "自律规则", "统计与诊断")

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = titles[selectedTab],
                        fontWeight = FontWeight.SemiBold
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(AppIcons.Shield, contentDescription = "专注") },
                    label = { Text("专注") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(AppIcons.Tune, contentDescription = "规则") },
                    label = { Text("规则") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(AppIcons.Insights, contentDescription = "统计") },
                    label = { Text("统计") }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> HomeTab(
                    config = config,
                    summary = summary,
                    gateDecision = gateDecision,
                    installedDouyinVersion = installedDouyinVersion,
                    nowWallMs = nowWallMs,
                    onToggleMaster = { onUpdateConfig(config.copy(masterEnabled = it)) },
                    onEndBrowseEarly = onEndBrowseEarly,
                    onOpenDouyin = onOpenDouyin,
                    onGoRules = { selectedTab = 1 }
                )
                1 -> RulesTab(
                    config = config,
                    onUpdateConfig = onUpdateConfig
                )
                else -> InsightsTab(
                    config = config,
                    summary = summary,
                    installedDouyinVersion = installedDouyinVersion,
                    launcherIconHidden = launcherIconHidden,
                    onToggleLauncherIconHidden = onToggleLauncherIconHidden,
                    onToggleDiagnostic = { onUpdateConfig(config.copy(diagnosticEnabled = it)) },
                    onClearStats = onClearStats
                )
            }
        }
    }
}
