package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.model.AuditLogDoc
import com.example.data.model.BotConfigDoc
import com.example.data.model.ExchangeAdapterVendor
import com.example.data.model.ExchangeBalanceSummary
import com.example.data.model.OperatingMode
import com.example.data.model.RiskProfileDoc
import com.example.security.ExchangeCredentialStatus
import com.example.security.SecretVault
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CrimsonDim
import com.example.ui.theme.CrimsonRisk
import com.example.ui.theme.CyanVector
import com.example.ui.theme.EmeraldPulse
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.TradingViewModel

// 12. RISK MANAGEMENT
@Composable
fun RiskManagementScreen(
    vm: TradingViewModel,
    riskProfile: RiskProfileDoc
) {
    var leverageText by remember(riskProfile) { mutableStateOf(riskProfile.futuresLeverage.toString()) }
    var riskPctText by remember(riskProfile) { mutableStateOf(riskProfile.riskPerTradePct.toString()) }
    var maxPosText by remember(riskProfile) { mutableStateOf(riskProfile.maxSimultaneousPositions.toString()) }
    var dailyLossText by remember(riskProfile) { mutableStateOf(riskProfile.maxDailyLossPct.toString()) }
    var consecLossText by remember(riskProfile) { mutableStateOf(riskProfile.maxConsecutiveLosses.toString()) }
    var maxSpreadText by remember(riskProfile) { mutableStateOf(riskProfile.maxSpreadBps.toString()) }
    var minLiqText by remember(riskProfile) { mutableStateOf(riskProfile.minLiquidityUsdt.toLong().toString()) }
    var makerFeeText by remember(riskProfile) { mutableStateOf(riskProfile.estimatedMakerFeeBps.toString()) }
    var takerFeeText by remember(riskProfile) { mutableStateOf(riskProfile.estimatedTakerFeeBps.toString()) }
    var mandatorySl by remember(riskProfile) { mutableStateOf(riskProfile.mandatoryStopLoss) }
    var liveTradingEnabled by remember(riskProfile) { mutableStateOf(riskProfile.liveTradingEnabled) }
    var showLiveUnlockDialog by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text("Independent Risk Engine", style = MaterialTheme.typography.titleLarge)
            Text(
                "Final authority over execution. Demo defaults (1x lev, 0.25% risk/trade, max 2% daily loss) are testing baselines, not guaranteed safe limits.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }

        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
                colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = leverageText, onValueChange = { leverageText = it }, label = { Text("Futures Leverage (1..5x)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = riskPctText, onValueChange = { riskPctText = it }, label = { Text("Risk Per Trade (% of Equity)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = maxPosText, onValueChange = { maxPosText = it }, label = { Text("Max Simultaneous Positions") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = dailyLossText, onValueChange = { dailyLossText = it }, label = { Text("Max Daily Loss Circuit Breaker (%)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = consecLossText, onValueChange = { consecLossText = it }, label = { Text("Max Consecutive Losses") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = maxSpreadText, onValueChange = { maxSpreadText = it }, label = { Text("Max Allowed Spread (bps)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = minLiqText, onValueChange = { minLiqText = it }, label = { Text("Min 24h Liquidity (USDT)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = makerFeeText, onValueChange = { makerFeeText = it }, label = { Text("Estimated Maker Fee Fallback (bps)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = takerFeeText, onValueChange = { takerFeeText = it }, label = { Text("Estimated Taker Fee Fallback (bps)") }, modifier = Modifier.fillMaxWidth())

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Mandatory Stop Loss", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = mandatorySl, onCheckedChange = { mandatorySl = it })
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Account Live Mode Unlock", style = MaterialTheme.typography.bodyMedium)
                            Text("Disabled by default until 100+ Demo trades reviewed.", style = MaterialTheme.typography.labelSmall, color = AmberWarn)
                        }
                        Switch(
                            checked = liveTradingEnabled,
                            onCheckedChange = { wantEnable ->
                                if (wantEnable) showLiveUnlockDialog = true else liveTradingEnabled = false
                            }
                        )
                    }

                    Button(
                        onClick = {
                            vm.saveRiskProfile(
                                riskProfile.copy(
                                    futuresLeverage = (leverageText.toIntOrNull() ?: 1).coerceIn(1, 5),
                                    riskPerTradePct = (riskPctText.toDoubleOrNull() ?: 0.25).coerceIn(0.05, 5.0),
                                    maxSimultaneousPositions = (maxPosText.toIntOrNull() ?: 2).coerceIn(1, 10),
                                    maxDailyLossPct = (dailyLossText.toDoubleOrNull() ?: 2.0).coerceIn(0.5, 10.0),
                                    maxConsecutiveLosses = (consecLossText.toIntOrNull() ?: 3).coerceIn(1, 10),
                                    maxSpreadBps = (maxSpreadText.toDoubleOrNull() ?: 12.0).coerceIn(1.0, 100.0),
                                    minLiquidityUsdt = (minLiqText.toDoubleOrNull() ?: 5_000_000.0).coerceAtLeast(100_000.0),
                                    estimatedMakerFeeBps = (makerFeeText.toDoubleOrNull() ?: 10.0).coerceIn(0.0, 50.0),
                                    estimatedTakerFeeBps = (takerFeeText.toDoubleOrNull() ?: 10.0).coerceIn(0.0, 50.0),
                                    mandatoryStopLoss = mandatorySl,
                                    liveTradingEnabled = liveTradingEnabled
                                )
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("save_risk_profile_button")
                    ) {
                        Text("Save Risk Parameters")
                    }
                }
            }
        }
    }

    if (showLiveUnlockDialog) {
        AlertDialog(
            onDismissRequest = { showLiveUnlockDialog = false },
            title = { Text("Confirm Live Mode Unlock") },
            text = {
                Text("Live trading carries real capital loss risk. Ensure >=100 Demo trades are verified, IP restrictions are active, and withdrawals remain disabled. Are you sure?")
            },
            confirmButton = {
                TextButton(onClick = {
                    liveTradingEnabled = true
                    showLiveUnlockDialog = false
                }) { Text("Unlock Flag", color = CrimsonRisk) }
            },
            dismissButton = {
                TextButton(onClick = { showLiveUnlockDialog = false }) { Text("Keep Locked") }
            }
        )
    }
}

// 13. API CONNECTION SETTINGS (Isolated Per-User Demo & Live Vaults)
@Composable
fun ApiConnectionSettingsScreen(
    vm: TradingViewModel,
    credStatus: ExchangeCredentialStatus,
    balances: ExchangeBalanceSummary,
    riskProfile: RiskProfileDoc,
    accountLabel: String,
    onSignOut: () -> Unit = {}
) {
    var selectedEnvIsLive by remember { mutableStateOf(false) }

    // Demo key form state
    var spotKey by remember { mutableStateOf("") }
    var spotSecret by remember { mutableStateOf("") }
    var futKey by remember { mutableStateOf("") }
    var futSecret by remember { mutableStateOf("") }
    var demoPassphrase by remember { mutableStateOf("") }
    var demoVendor by remember(credStatus) { mutableStateOf(credStatus.demoAdapterVendor) }
    var demoCustomEndpoint by remember(credStatus) { mutableStateOf(credStatus.demoCustomEndpoint) }
    var demoIpRestricted by remember(credStatus) { mutableStateOf(credStatus.ipRestrictedConfirmed) }

    // Live key form state (strictly separate from Demo)
    var spotLiveKey by remember { mutableStateOf("") }
    var spotLiveSecret by remember { mutableStateOf("") }
    var futLiveKey by remember { mutableStateOf("") }
    var futLiveSecret by remember { mutableStateOf("") }
    var livePassphrase by remember { mutableStateOf("") }
    var liveVendor by remember(credStatus) { mutableStateOf(credStatus.liveAdapterVendor) }
    var liveCustomEndpoint by remember(credStatus) { mutableStateOf(credStatus.liveCustomEndpoint) }
    var liveIpRestricted by remember(credStatus) { mutableStateOf(credStatus.liveIpRestrictedConfirmed) }
    var liveWithdrawalsDisabled by remember(credStatus) { mutableStateOf(credStatus.liveWithdrawalsDisabledConfirmed) }
    var showLiveConfirmDialog by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text("Exchange API & Adapter Vault", style = MaterialTheme.typography.titleLarge)
            Text(
                "Encrypted per user on-device via Android KeyStore (AES-256-GCM). For 24/7 backend execution, keys are injected via server environment secrets—never exposed in UI, logs, or chat.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }

        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, CyanVector.copy(alpha = 0.5f), RoundedCornerShape(14.dp)),
                colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Isolated Account: $accountLabel", style = MaterialTheme.typography.titleSmall, color = CyanVector)
                        Text(
                            "Your Binance API keys & trade ledgers belong strictly to this signed-in Google account.",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = onSignOut,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("api_switch_account_button")
                    ) {
                        Text("Switch")
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilterChip(
                    selected = !selectedEnvIsLive,
                    onClick = { selectedEnvIsLive = false },
                    label = { Text("Demo Mode (demo-*.binance.com)") },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("api_env_demo_chip")
                )
                FilterChip(
                    selected = selectedEnvIsLive,
                    onClick = { selectedEnvIsLive = true },
                    label = { Text("Live Mode (api / fapi.binance.com)") },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("api_env_live_chip")
                )
            }
        }

        if (!selectedEnvIsLive) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
                    colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Demo Exchange Adapter & Optional Passphrase", style = MaterialTheme.typography.titleSmall, color = CyanVector)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            ExchangeAdapterVendor.entries.take(2).forEach { vendor ->
                                FilterChip(
                                    selected = demoVendor == vendor.name,
                                    onClick = { demoVendor = vendor.name },
                                    label = { Text(vendor.displayName.substringBefore(" ")) },
                                    modifier = Modifier.weight(1f).height(48.dp)
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            ExchangeAdapterVendor.entries.drop(2).forEach { vendor ->
                                FilterChip(
                                    selected = demoVendor == vendor.name,
                                    onClick = { demoVendor = vendor.name },
                                    label = { Text(vendor.displayName.substringBefore(" ")) },
                                    modifier = Modifier.weight(1f).height(48.dp)
                                )
                            }
                        }
                        OutlinedTextField(
                            value = demoPassphrase,
                            onValueChange = { demoPassphrase = it },
                            label = { Text(if (credStatus.demoPassphraseConfigured) "Optional Passphrase (Configured)" else "Optional Passphrase (OKX / Custom)") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = demoCustomEndpoint,
                            onValueChange = { demoCustomEndpoint = it },
                            label = { Text("Optional Demo Base URL (never Live URL)") },
                            isError = !SecretVault.isValidEndpointForEnv(demoCustomEndpoint, isLive = false),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
                    colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Binance Spot Demo (https://demo-api.binance.com)", style = MaterialTheme.typography.titleSmall, color = CyanVector)
                        Text(
                            if (credStatus.spotDemoConfigured) "Stored: ${credStatus.spotApiKeyMasked} | Connected=${balances.spotConnected} | Free $${"%.2f".format(balances.spotUsdtFree)}"
                            else "Not configured",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (credStatus.spotDemoConfigured) EmeraldPulse else TextSecondary
                        )
                        OutlinedTextField(value = spotKey, onValueChange = { spotKey = it }, label = { Text("Spot Demo API Key") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(
                            value = spotSecret,
                            onValueChange = { spotSecret = it },
                            label = { Text("Spot Demo Secret Key") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    vm.saveSpotDemoKeys(spotKey, spotSecret, demoIpRestricted, demoPassphrase, demoVendor, demoCustomEndpoint)
                                    spotKey = ""
                                    spotSecret = ""
                                    demoPassphrase = ""
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("save_spot_keys_button")
                            ) { Text("Encrypt & Save Spot Demo") }
                            if (credStatus.spotDemoConfigured) {
                                OutlinedButton(
                                    onClick = { vm.clearExchangeKeys(isFutures = false, isLive = false) },
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text("Clear")
                                }
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
                    colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Binance USD-M Futures Demo (https://demo-fapi.binance.com)", style = MaterialTheme.typography.titleSmall, color = CyanVector)
                        Text(
                            if (credStatus.futuresDemoConfigured) "Stored: ${credStatus.futuresApiKeyMasked} | Connected=${balances.futuresConnected} | Avail $${"%.2f".format(balances.futuresUsdtAvailable)}"
                            else "Not configured",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (credStatus.futuresDemoConfigured) EmeraldPulse else TextSecondary
                        )
                        OutlinedTextField(value = futKey, onValueChange = { futKey = it }, label = { Text("Futures Demo API Key") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(
                            value = futSecret,
                            onValueChange = { futSecret = it },
                            label = { Text("Futures Demo Secret Key") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("IP Restrictions Enabled on Demo Key", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = demoIpRestricted, onCheckedChange = { demoIpRestricted = it })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    vm.saveFuturesDemoKeys(futKey, futSecret, demoIpRestricted, demoPassphrase, demoVendor, demoCustomEndpoint)
                                    futKey = ""
                                    futSecret = ""
                                    demoPassphrase = ""
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("save_futures_keys_button")
                            ) { Text("Encrypt & Save Futures Demo") }
                            if (credStatus.futuresDemoConfigured) {
                                OutlinedButton(
                                    onClick = { vm.clearExchangeKeys(isFutures = true, isLive = false) },
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text("Clear")
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = { vm.syncDemoBalances() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("sync_demo_balances_button")
                        ) { Text("Test Demo Connection & Sync Balances") }
                        balances.lastError?.let { err ->
                            Text(err, style = MaterialTheme.typography.bodySmall, color = CrimsonRisk)
                        }
                    }
                }
            }
        } else {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, if (riskProfile.liveTradingEnabled) CrimsonRisk else AmberWarn, RoundedCornerShape(14.dp)),
                    colors = CardDefaults.cardColors(containerColor = CrimsonDim)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (riskProfile.liveTradingEnabled) "Live Trading UNLOCKED for Account" else "Live Trading LOCKED (Default)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (riskProfile.liveTradingEnabled) CrimsonRisk else AmberWarn
                                )
                                Text(
                                    "Disabled by default. Requires explicit account confirmation, IP restriction, disabled withdrawals, and mandatory stop-loss.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            Switch(
                                checked = riskProfile.liveTradingEnabled,
                                onCheckedChange = { wantEnable ->
                                    if (wantEnable) showLiveConfirmDialog = true else vm.setOwnerLiveModeEnabled(false)
                                },
                                modifier = Modifier.testTag("api_owner_live_toggle")
                            )
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("1. Live API IP Restrictions Active", style = MaterialTheme.typography.bodySmall)
                            Switch(
                                checked = liveIpRestricted,
                                onCheckedChange = { checked ->
                                    liveIpRestricted = checked
                                    vm.updateLiveSafetyChecklist(checked, liveWithdrawalsDisabled)
                                }
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("2. Withdrawals Disabled on Live Key", style = MaterialTheme.typography.bodySmall)
                            Switch(
                                checked = liveWithdrawalsDisabled,
                                onCheckedChange = { checked ->
                                    liveWithdrawalsDisabled = checked
                                    vm.updateLiveSafetyChecklist(liveIpRestricted, checked)
                                }
                            )
                        }
                        Text(
                            text = "3. Mandatory Stop Loss: ${if (riskProfile.mandatoryStopLoss) "ACTIVE" else "OFF (BLOCKED)"} • Emergency STOP: ${if (riskProfile.emergencyStopActive) "ACTIVE (BLOCKED)" else "CLEAR"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (riskProfile.mandatoryStopLoss && !riskProfile.emergencyStopActive) EmeraldPulse else CrimsonRisk
                        )
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
                    colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Live Exchange Adapter & Optional Passphrase", style = MaterialTheme.typography.titleSmall, color = AmberWarn)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            ExchangeAdapterVendor.entries.take(2).forEach { vendor ->
                                FilterChip(
                                    selected = liveVendor == vendor.name,
                                    onClick = { liveVendor = vendor.name },
                                    label = { Text(vendor.displayName.substringBefore(" ")) },
                                    modifier = Modifier.weight(1f).height(48.dp)
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            ExchangeAdapterVendor.entries.drop(2).forEach { vendor ->
                                FilterChip(
                                    selected = liveVendor == vendor.name,
                                    onClick = { liveVendor = vendor.name },
                                    label = { Text(vendor.displayName.substringBefore(" ")) },
                                    modifier = Modifier.weight(1f).height(48.dp)
                                )
                            }
                        }
                        OutlinedTextField(
                            value = livePassphrase,
                            onValueChange = { livePassphrase = it },
                            label = { Text(if (credStatus.livePassphraseConfigured) "Optional Live Passphrase (Configured)" else "Optional Live Passphrase (OKX / Custom)") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = liveCustomEndpoint,
                            onValueChange = { liveCustomEndpoint = it },
                            label = { Text("Optional Live Base URL (never Demo URL)") },
                            isError = !SecretVault.isValidEndpointForEnv(liveCustomEndpoint, isLive = true),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
                    colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Binance Spot Live (https://api.binance.com)", style = MaterialTheme.typography.titleSmall, color = AmberWarn)
                        Text(
                            if (credStatus.spotLiveConfigured) "Stored: ${credStatus.spotLiveApiKeyMasked} | Connected=${balances.spotLiveConnected} | Free $${"%.2f".format(balances.spotLiveUsdtFree)}"
                            else "Not configured",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (credStatus.spotLiveConfigured) EmeraldPulse else TextSecondary
                        )
                        OutlinedTextField(value = spotLiveKey, onValueChange = { spotLiveKey = it }, label = { Text("Spot Live API Key") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(
                            value = spotLiveSecret,
                            onValueChange = { spotLiveSecret = it },
                            label = { Text("Spot Live Secret Key") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    vm.saveSpotLiveKeys(spotLiveKey, spotLiveSecret, liveIpRestricted, liveWithdrawalsDisabled, livePassphrase, liveVendor, liveCustomEndpoint)
                                    spotLiveKey = ""
                                    spotLiveSecret = ""
                                    livePassphrase = ""
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("save_spot_live_keys_button")
                            ) { Text("Encrypt & Save Spot Live") }
                            if (credStatus.spotLiveConfigured) {
                                OutlinedButton(
                                    onClick = { vm.clearExchangeKeys(isFutures = false, isLive = true) },
                                    modifier = Modifier.height(48.dp)
                                ) { Text("Clear") }
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
                    colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Binance USD-M Futures Live (https://fapi.binance.com)", style = MaterialTheme.typography.titleSmall, color = AmberWarn)
                        Text(
                            if (credStatus.futuresLiveConfigured) "Stored: ${credStatus.futuresLiveApiKeyMasked} | Connected=${balances.futuresLiveConnected} | Avail $${"%.2f".format(balances.futuresLiveUsdtAvailable)}"
                            else "Not configured",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (credStatus.futuresLiveConfigured) EmeraldPulse else TextSecondary
                        )
                        OutlinedTextField(value = futLiveKey, onValueChange = { futLiveKey = it }, label = { Text("Futures Live API Key") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(
                            value = futLiveSecret,
                            onValueChange = { futLiveSecret = it },
                            label = { Text("Futures Live Secret Key") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    vm.saveFuturesLiveKeys(futLiveKey, futLiveSecret, liveIpRestricted, liveWithdrawalsDisabled, livePassphrase, liveVendor, liveCustomEndpoint)
                                    futLiveKey = ""
                                    futLiveSecret = ""
                                    livePassphrase = ""
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("save_futures_live_keys_button")
                            ) { Text("Encrypt & Save Futures Live") }
                            if (credStatus.futuresLiveConfigured) {
                                OutlinedButton(
                                    onClick = { vm.clearExchangeKeys(isFutures = true, isLive = true) },
                                    modifier = Modifier.height(48.dp)
                                ) { Text("Clear") }
                            }
                        }
                        OutlinedButton(
                            onClick = { vm.syncLiveBalances() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("sync_live_balances_button")
                        ) { Text("Test Live Connection & Sync Live Balances") }
                        balances.lastError?.let { err ->
                            Text(err, style = MaterialTheme.typography.bodySmall, color = CrimsonRisk)
                        }
                    }
                }
            }
        }
    }

    if (showLiveConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showLiveConfirmDialog = false },
            title = { Text("Confirm Account Live Mode Unlock") },
            text = {
                Text("Live Mode routes orders to https://api.binance.com or https://fapi.binance.com using real capital. Verify IP restrictions are enabled, withdrawals are disabled, and >=100 Demo trades were reviewed.")
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.setOwnerLiveModeEnabled(true)
                    showLiveConfirmDialog = false
                }) { Text("Confirm Unlock", color = CrimsonRisk) }
            },
            dismissButton = {
                TextButton(onClick = { showLiveConfirmDialog = false }) { Text("Keep Locked") }
            }
        )
    }
}

// 14. BOT CONFIGURATION & MODE CONTROLLER
@Composable
fun BotConfigurationScreen(
    vm: TradingViewModel,
    botConfig: BotConfigDoc,
    riskProfile: RiskProfileDoc,
    credStatus: ExchangeCredentialStatus,
    accountLabel: String,
    onSignOut: () -> Unit
) {
    var mode by remember(botConfig) { mutableStateOf(botConfig.safeOperatingMode()) }
    var autoScalp by remember(botConfig) { mutableStateOf(botConfig.autoScalpingEnabled) }
    var allowMarket by remember(botConfig) { mutableStateOf(botConfig.allowMarketOrders) }
    var scanSecText by remember(botConfig) { mutableStateOf(botConfig.scanIntervalSeconds.toString()) }
    var minConfText by remember(botConfig) { mutableStateOf(botConfig.minConfidenceScore.toString()) }
    var minRrText by remember(botConfig) { mutableStateOf(botConfig.minRiskReward.toString()) }
    var notifySig by remember(botConfig) { mutableStateOf(botConfig.notifyHighConfidence) }
    var notifyExec by remember(botConfig) { mutableStateOf(botConfig.notifyExecutions) }
    var notifyRisk by remember(botConfig) { mutableStateOf(botConfig.notifyRiskEvents) }
    var notifyNews by remember(botConfig) { mutableStateOf(botConfig.notifyNews) }
    var showLiveConfirmDialog by remember { mutableStateOf(false) }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val demoModes = listOf(OperatingMode.PAPER, OperatingMode.SPOT_DEMO, OperatingMode.FUTURES_DEMO)
    val liveModes = listOf(OperatingMode.SPOT_LIVE, OperatingMode.FUTURES_LIVE)

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text("Mode Controller & Bot Configuration", style = MaterialTheme.typography.titleLarge)
            Text("Single shared strategy, AI, fee & risk engine across Demo and Live modes. Never forces trades to hit daily targets.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }

        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
                colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Mode Controller — Simulation & Demo", style = MaterialTheme.typography.titleSmall, color = CyanVector)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        demoModes.forEach { m ->
                            FilterChip(
                                selected = mode == m,
                                onClick = { mode = m },
                                label = { Text(m.label.removePrefix("Binance ")) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            )
                        }
                    }

                    Text("Mode Controller — Live Trading (Locked by Default)", style = MaterialTheme.typography.titleSmall, color = AmberWarn)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Account Live Mode Confirmation", style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = if (riskProfile.liveTradingEnabled) "Unlocked (safety gates enforced)" else "Locked (Demo/Paper only)",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (riskProfile.liveTradingEnabled) CrimsonRisk else TextSecondary
                            )
                        }
                        Switch(
                            checked = riskProfile.liveTradingEnabled,
                            onCheckedChange = { wantEnable ->
                                if (wantEnable) showLiveConfirmDialog = true else {
                                    vm.setOwnerLiveModeEnabled(false)
                                    if (mode.isLive) mode = OperatingMode.SPOT_DEMO
                                }
                            },
                            modifier = Modifier.testTag("mode_controller_live_toggle")
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        liveModes.forEach { m ->
                            val blockers = vm.evaluateLiveModePrerequisites(m)
                            FilterChip(
                                selected = mode == m,
                                onClick = {
                                    if (blockers.isEmpty()) {
                                        mode = m
                                    } else {
                                        vm.switchOperatingMode(m)
                                    }
                                },
                                label = { Text(m.label.removePrefix("Binance ")) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            )
                        }
                    }

                    Text(
                        text = if (mode.isLive) {
                            "LIVE Endpoint: ${if (mode.isFutures) "https://fapi.binance.com" else "https://api.binance.com"} • Safety: IP=${credStatus.liveIpRestrictedConfirmed}, NoWithdraw=${credStatus.liveWithdrawalsDisabledConfirmed}"
                        } else {
                            "Demo/Sim Endpoint: ${
                                when (mode) {
                                    OperatingMode.SPOT_DEMO -> "https://demo-api.binance.com"
                                    OperatingMode.FUTURES_DEMO -> "https://demo-fapi.binance.com"
                                    else -> "Local Paper Ledger"
                                }
                            }"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (mode.isLive) CrimsonRisk else EmeraldPulse
                    )
                }
            }
        }

        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
                colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Automatic Scalping Execution", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = autoScalp, onCheckedChange = { autoScalp = it })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Allow Market Orders (Low Slippage Only)", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = allowMarket, onCheckedChange = { allowMarket = it })
                    }
                    OutlinedTextField(value = scanSecText, onValueChange = { scanSecText = it }, label = { Text("Scan Interval (seconds 5..300)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = minConfText, onValueChange = { minConfText = it }, label = { Text("Min Signal Confidence (0.30..0.99)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = minRrText, onValueChange = { minRrText = it }, label = { Text("Min Net Risk/Reward (1.0..10.0)") }, modifier = Modifier.fillMaxWidth())

                    Text("Notifications", style = MaterialTheme.typography.titleSmall, color = CyanVector)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("High-Confidence Signals", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = notifySig, onCheckedChange = { notifySig = it })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Executions, SL & TP", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = notifyExec, onCheckedChange = { notifyExec = it })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Daily Loss / API / Stale Alerts", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = notifyRisk, onCheckedChange = { notifyRisk = it })
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Breaking Macro/Crypto News", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = notifyNews, onCheckedChange = { notifyNews = it })
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        OutlinedButton(
                            onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) { Text("Grant Android Notification Permission") }
                    }

                    Button(
                        onClick = {
                            vm.saveBotConfig(
                                botConfig.copy(
                                    operatingMode = mode.name,
                                    autoScalpingEnabled = autoScalp,
                                    allowMarketOrders = allowMarket,
                                    scanIntervalSeconds = (scanSecText.toIntOrNull() ?: 20).coerceIn(5, 300),
                                    minConfidenceScore = (minConfText.toDoubleOrNull() ?: 0.65).coerceIn(0.3, 0.99),
                                    minRiskReward = (minRrText.toDoubleOrNull() ?: 1.6).coerceIn(1.0, 10.0),
                                    notifyHighConfidence = notifySig,
                                    notifyExecutions = notifyExec,
                                    notifyRiskEvents = notifyRisk,
                                    notifyNews = notifyNews
                                )
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("save_bot_config_button")
                    ) { Text("Save Bot & Mode Configuration") }

                    OutlinedButton(
                        onClick = onSignOut,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("sign_out_button")
                    ) {
                        Icon(Icons.Filled.Lock, contentDescription = "Sign Out")
                        Spacer(Modifier.width(6.dp))
                        Text("Sign Out ($accountLabel)")
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
                colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Autonomous Runtime & 24/7 Hosting Note", style = MaterialTheme.typography.titleSmall, color = CyanVector)
                    Text(
                        text = "The autonomous scanning, deterministic fee/risk validation, and protective SL/TP loop runs continuously while Mix Masti is open in the foreground. Uninterrupted 24/7 execution while your phone or browser is offline requires a dedicated always-on backend worker server.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        text = "Free-tier cloud hosting services typically impose idle sleep timers, cold starts, or monthly runtime caps—never rely on a sleeping free-tier instance for unattended live execution.",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberWarn
                    )
                }
            }
        }
    }

    if (showLiveConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showLiveConfirmDialog = false },
            title = { Text("Confirm Account Live Mode Unlock") },
            text = {
                Text("Unlocking Live Mode permits switching Mode Controller to https://api.binance.com or https://fapi.binance.com once Live API keys and safety checks are confirmed. Proceed?")
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.setOwnerLiveModeEnabled(true)
                    showLiveConfirmDialog = false
                }) { Text("Unlock Flag", color = CrimsonRisk) }
            },
            dismissButton = {
                TextButton(onClick = { showLiveConfirmDialog = false }) { Text("Keep Locked") }
            }
        )
    }
}

// 15. EMERGENCY STOP & AUDIT TRAIL
@Composable
fun EmergencyStopScreen(
    vm: TradingViewModel,
    riskProfile: RiskProfileDoc,
    auditLogs: List<AuditLogDoc>
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(2.dp, CrimsonRisk, RoundedCornerShape(16.dp)),
                colors = CardDefaults.cardColors(containerColor = CrimsonDim)
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Warning, contentDescription = "Emergency Stop", tint = CrimsonRisk)
                        Text("Global Emergency STOP", style = MaterialTheme.typography.headlineSmall, color = CrimsonRisk)
                    }
                    Text(
                        "Immediately halts the scalping bot, locks Live trading mode, blocks new entries, cancels eligible open Demo and Live orders on Binance, and logs an immutable audit event.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(
                        onClick = { vm.triggerEmergencyStop() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("emergency_stop_execute_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = CrimsonRisk, contentColor = ObsidianBg)
                    ) {
                        Text("ACTIVATE EMERGENCY STOP NOW")
                    }
                    if (riskProfile.emergencyStopActive) {
                        OutlinedButton(
                            onClick = { vm.resetEmergencyStop() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("emergency_stop_reset_button")
                        ) {
                            Text("Owner Reset Emergency STOP")
                        }
                    }
                }
            }
        }

        item {
            Text("Immutable Security & Risk Audit Logs (${auditLogs.size})", style = MaterialTheme.typography.titleMedium)
        }

        items(auditLogs, key = { it.id }) { log ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(12.dp)),
                colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("${log.category} • ${log.severity}", style = MaterialTheme.typography.labelSmall, color = if (log.severity == "CRITICAL") CrimsonRisk else CyanVector)
                    Text(log.message, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
