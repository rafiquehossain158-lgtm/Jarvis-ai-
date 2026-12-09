package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.agent.AgentStrings
import com.example.data.prefs.AppLanguage
import com.example.security.PasswordChecker
import com.example.security.SecurityFinding
import com.example.security.SecurityReport
import com.example.security.SecurityReportFormatter
import com.example.security.Severity
import com.example.security.UrlRiskAnalyzer
import com.example.ui.components.HudPanel
import com.example.ui.theme.LocalJarvisHudColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Security Assistant: a read-only device audit plus two offline helpers (link checker and
 * password strength). Nothing typed here is stored or sent anywhere.
 */
@Composable
fun SecurityScreen(
    strings: AgentStrings,
    language: AppLanguage,
    report: SecurityReport?,
    scanning: Boolean,
    onScan: () -> Unit,
    onReadAloud: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val hud = LocalJarvisHudColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("security_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // ---- Header + score
        HudPanel(modifier = Modifier.fillMaxWidth()) {
            Text(
                strings.secTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = hud.glowPrimary
            )
            Text(
                strings.secSubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = hud.textMuted
            )
            Spacer(Modifier.height(12.dp))

            if (report != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    ScoreRing(score = report.score, grade = report.grade)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            strings.scoreLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = hud.textMuted
                        )
                        Text(
                            "${report.score}/100",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            SimpleDateFormat("d MMM, hh:mm a", Locale.ENGLISH).format(Date(report.timestampMs)) +
                                " • ${report.scannedApps} apps",
                            style = MaterialTheme.typography.labelSmall,
                            color = hud.textMuted
                        )
                    }
                }
            } else {
                Text(
                    strings.noScanYet,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("security_no_scan")
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onScan,
                    enabled = !scanning,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("security_scan")
                ) {
                    if (scanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(strings.scanning)
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.scanNow)
                    }
                }
                if (report != null) {
                    OutlinedButton(onClick = onReadAloud, modifier = Modifier.testTag("security_read_aloud")) {
                        Icon(Icons.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.readAloud)
                    }
                }
            }
        }

        // ---- Findings
        if (report != null) {
            if (report.issues.isNotEmpty()) {
                HudPanel(modifier = Modifier.fillMaxWidth(), accentColor = hud.statusWarning) {
                    Text(
                        strings.issuesTitle,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = hud.statusWarning
                    )
                    Spacer(Modifier.height(6.dp))
                    report.issues.forEachIndexed { i, finding ->
                        if (i > 0) Spacer(Modifier.height(10.dp))
                        FindingRow(finding, strings, language)
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.openSettings)
                    }
                }
            }

            if (report.passed.isNotEmpty()) {
                HudPanel(modifier = Modifier.fillMaxWidth(), accentColor = hud.statusNominal) {
                    Text(
                        strings.passedTitle,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = hud.statusNominal
                    )
                    Spacer(Modifier.height(6.dp))
                    report.passed.forEach { finding ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 3.dp)
                        ) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = hud.statusNominal,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                SecurityReportFormatter.title(finding, language),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }

        LinkChecker(strings, language)
        PasswordCheck(strings, language)

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ScoreRing(score: Int, grade: String) {
    val hud = LocalJarvisHudColors.current
    val color = when {
        score >= 75 -> hud.statusNominal
        score >= 55 -> hud.statusWarning
        else -> hud.statusCritical
    }
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    Box(modifier = Modifier.size(84.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 9.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = track,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke)
            )
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = 360f * (score.coerceIn(0, 100) / 100f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
        Text(
            grade,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}

private fun severityColor(s: Severity, critical: Color, warning: Color, low: Color, ok: Color): Color = when (s) {
    Severity.CRITICAL, Severity.HIGH -> critical
    Severity.MEDIUM -> warning
    Severity.LOW -> low
    Severity.INFO -> ok
}

@Composable
private fun FindingRow(finding: SecurityFinding, strings: AgentStrings, language: AppLanguage) {
    val hud = LocalJarvisHudColors.current
    val color = severityColor(finding.severity, hud.statusCritical, hud.statusWarning, hud.glowPrimary, hud.statusNominal)
    val fix = SecurityReportFormatter.fix(finding, language)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                SecurityReportFormatter.severityLabel(finding.severity, language),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(color)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
            Text(
                SecurityReportFormatter.title(finding, language),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
        }
        if (fix.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                "${strings.fixLabel}: $fix",
                style = MaterialTheme.typography.bodySmall,
                color = hud.textMuted
            )
        }
    }
}

@Composable
private fun LinkChecker(strings: AgentStrings, language: AppLanguage) {
    val hud = LocalJarvisHudColors.current
    var input by rememberSaveable { mutableStateOf("") }
    var checked by rememberSaveable { mutableStateOf("") }

    // Pure offline heuristics, so it is safe to compute during composition.
    val risk = remember(checked) { if (checked.isBlank()) null else UrlRiskAnalyzer.analyze(checked) }

    HudPanel(modifier = Modifier.fillMaxWidth()) {
        Text(
            strings.urlTitle,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = hud.glowPrimary
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            placeholder = { Text(strings.urlHint) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("link_input")
        )
        Spacer(Modifier.height(6.dp))
        Button(
            onClick = { checked = input.trim() },
            enabled = input.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("link_check")
        ) { Text(strings.urlCheck) }

        if (risk != null) {
            Spacer(Modifier.height(8.dp))
            val color = severityColor(risk.level, hud.statusCritical, hud.statusWarning, hud.glowPrimary, hud.statusNominal)
            Text(
                risk.normalizedUrl.take(90),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = hud.textMuted
            )
            Spacer(Modifier.height(2.dp))
            Text(
                SecurityReportFormatter.urlVerdict(risk, language),
                style = MaterialTheme.typography.bodySmall,
                color = color,
                modifier = Modifier.testTag("link_verdict")
            )
        }
    }
}

@Composable
private fun PasswordCheck(strings: AgentStrings, language: AppLanguage) {
    val hud = LocalJarvisHudColors.current
    // Plain remember on purpose: a password must not be written into saved instance state.
    var pw by remember { mutableStateOf("") }
    val verdict = remember(pw) { if (pw.isEmpty()) null else PasswordChecker.evaluate(pw) }

    HudPanel(modifier = Modifier.fillMaxWidth()) {
        Text(
            strings.pwTitle,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = hud.glowPrimary
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = pw,
            onValueChange = { pw = it },
            placeholder = { Text(strings.pwHint) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("password_input")
        )
        Spacer(Modifier.height(4.dp))
        Text(strings.pwPrivacy, style = MaterialTheme.typography.labelSmall, color = hud.textMuted)

        if (verdict != null) {
            Spacer(Modifier.height(8.dp))
            val color = when {
                verdict.score >= 3 -> hud.statusNominal
                verdict.score == 2 -> hud.statusWarning
                else -> hud.statusCritical
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                for (i in 0 until 4) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(if (i < verdict.score) color else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                SecurityReportFormatter.passwordLabel(verdict.score, language),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = color,
                textAlign = TextAlign.Start,
                modifier = Modifier.testTag("password_label")
            )
            verdict.issues.forEach { id ->
                Text(
                    "• " + SecurityReportFormatter.passwordIssue(id, language),
                    style = MaterialTheme.typography.bodySmall,
                    color = hud.textMuted
                )
            }
        }
    }
}
