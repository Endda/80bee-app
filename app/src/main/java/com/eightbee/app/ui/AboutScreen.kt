package com.eightbee.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.eightbee.app.R

private const val SUPPORT_EMAIL = "doug@80bee.com"
private const val PLAY_DEVELOPER_URL = "https://play.google.com/store/apps/developer?id=80bee"

private data class Faq(@param:StringRes val question: Int, @param:StringRes val answer: Int)

private val faqs = listOf(
    Faq(R.string.about_faq_q1, R.string.about_faq_a1),
    Faq(R.string.about_faq_q2, R.string.about_faq_a2),
    Faq(R.string.about_faq_q3, R.string.about_faq_a3),
    Faq(R.string.about_faq_q4, R.string.about_faq_a4),
    Faq(R.string.about_faq_q5, R.string.about_faq_a5),
    Faq(R.string.about_faq_q6, R.string.about_faq_a6),
    Faq(R.string.about_faq_q7, R.string.about_faq_a7),
    Faq(R.string.about_faq_q8, R.string.about_faq_a8)
)

@Composable
fun AboutTab() {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val versionName = remember(context) {
        try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        } catch (_: Exception) {
            null
        }
    }
    val emailSubject = stringResource(R.string.about_email_subject)
    val noEmailApp = stringResource(R.string.about_email_no_app, SUPPORT_EMAIL)

    val palette = rememberConsolePalette()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        AboutHeader(versionName, palette)
        Spacer(modifier = Modifier.height(20.dp))

        faqs.forEach { faq ->
            FaqCard(faq, palette)
            Spacer(modifier = Modifier.height(10.dp))
        }

        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.about_contact_title),
            modifier = Modifier.heading(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = palette.accentText
        )
        Spacer(modifier = Modifier.height(12.dp))
        ButtonRow(
            { modifier ->
                Button(
                    onClick = { uriHandler.openUri(PLAY_DEVELOPER_URL) },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.onAccent
                    ),
                    modifier = modifier
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.about_action_more), fontWeight = FontWeight.SemiBold)
                }
            },
            { modifier ->
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Intent.ACTION_SENDTO, "mailto:$SUPPORT_EMAIL".toUri())
                            .putExtra(Intent.EXTRA_SUBJECT, emailSubject)
                        try {
                            context.startActivity(intent)
                        } catch (_: ActivityNotFoundException) {
                            Toast.makeText(context, noEmailApp, Toast.LENGTH_LONG).show()
                        }
                    },
                    shape = CircleShape,
                    border = BorderStroke(1.dp, palette.border),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = palette.card,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = modifier
                ) {
                    Icon(Icons.Filled.Email, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.about_action_email))
                }
            }
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.about_contact_body),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
    }
}

@Composable
private fun AboutHeader(versionName: String?, palette: ConsolePalette) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(palette.accent),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(R.mipmap.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.size(46.dp)
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column {
            ScreenTitle(stringResource(R.string.app_name))
            Text(
                text = stringResource(R.string.about_tagline),
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (versionName != null) {
                Text(
                    text = stringResource(R.string.about_version_format, versionName),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun FaqCard(faq: Faq, palette: ConsolePalette) {
    var expanded by rememberSaveable(faq.question) { mutableStateOf(false) }
    val arrowRotation by animateFloatAsState(if (expanded) 180f else 0f, label = "faqArrow")
    val expandedState = stringResource(if (expanded) R.string.state_expanded else R.string.state_collapsed)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { expanded = !expanded }
                .semantics { stateDescription = expandedState }
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(faq.question),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).heading()
                )
                Spacer(modifier = Modifier.width(12.dp))
                Icon(
                    Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                    tint = palette.accentText,
                    modifier = Modifier.rotate(arrowRotation)
                )
            }
            AnimatedVisibility(visible = expanded) {
                Text(
                    text = stringResource(faq.answer),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }
        }
    }
}
