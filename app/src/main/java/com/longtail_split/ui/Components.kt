package com.longtail_split.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.longtail_split.R
import com.longtail_split.ui.theme.Amber
import com.longtail_split.ui.theme.Danger
import com.longtail_split.ui.theme.Down
import com.longtail_split.ui.theme.Line
import com.longtail_split.ui.theme.Mint
import com.longtail_split.ui.theme.Panel
import com.longtail_split.ui.theme.PanelHigh
import com.longtail_split.ui.theme.TextHi
import com.longtail_split.ui.theme.TextLo
import com.longtail_split.ui.theme.Up
import com.longtail_split.ui.theme.Violet
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat

const val COINGECKO_URL = "https://www.coingecko.com/en/api?utm_source=longtail-split&utm_medium=referral"

fun openUrl(context: android.content.Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** CoinGecko attribution per their guide: official logo, linked, with "Price data provided by". */
@Composable
fun CoinGeckoAttribution(modifier: Modifier = Modifier, label: String = "Price data provided by") {
    val context = LocalContext.current
    Row(
        modifier.clip(RoundedCornerShape(8.dp)).clickable { openUrl(context, COINGECKO_URL) }.padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = TextLo, fontSize = 11.sp)
        Spacer(Modifier.width(6.dp))
        Image(painterResource(R.drawable.coingecko_lockup), contentDescription = "CoinGecko", modifier = Modifier.height(16.dp), contentScale = ContentScale.FillHeight)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopBar(title: String, onBack: (() -> Unit)?, actions: @Composable () -> Unit = {}) {
    CenterAlignedTopAppBar(
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        navigationIcon = {
            if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        },
        actions = { actions() },
        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
}

@Composable
fun Card(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(16.dp), content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Panel).border(1.dp, Line, RoundedCornerShape(20.dp)).padding(padding),
        content = content,
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), modifier = modifier, color = TextLo, fontSize = 11.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
fun TokenIcon(symbol: String, image: String?, size: Dp = 36.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(PanelHigh), contentAlignment = Alignment.Center) {
        Text(symbol.take(1), color = TextHi, fontWeight = FontWeight.Bold)
        if (image != null) AsyncImage(model = image, contentDescription = symbol, modifier = Modifier.size(size).clip(CircleShape))
    }
}

@Composable
fun SeekerBadge(text: String = "Seeker verified") {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Violet.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Verified, null, tint = Violet, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(text, color = Violet, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 4.dp),
        color = color,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
fun ChangeText(pct: Double?, fontSize: Int = 13) {
    if (pct == null) return
    Text((if (pct >= 0) "▲ " else "▼ ") + String.format("%.1f%%", kotlin.math.abs(pct)), color = if (pct >= 0) Up else Down, fontSize = fontSize.sp, fontWeight = FontWeight.Medium)
}

@Composable
fun Sparkline(points: List<Double>, modifier: Modifier = Modifier) {
    if (points.size < 2) return
    val up = points.last() >= points.first()
    val color = if (up) Up else Down
    Canvas(modifier) {
        val min = points.min()
        val max = points.max()
        val span = (max - min).takeIf { it > 0 } ?: 1.0
        val dx = size.width / (points.size - 1)
        fun y(v: Double) = (size.height - ((v - min) / span * size.height)).toFloat()
        val line = Path().apply {
            moveTo(0f, y(points[0]))
            points.forEachIndexed { i, v -> if (i > 0) lineTo(i * dx, y(v)) }
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.25f), Color.Transparent)))
        drawPath(line, color, style = Stroke(width = 2.dp.toPx()))
        drawCircle(color, 3.dp.toPx(), Offset(size.width, y(points.last())))
    }
}

@Composable
fun QrCode(content: String, modifier: Modifier = Modifier) {
    val bitmap = remember(content) {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 720, 720, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 1))
        val bmp = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.RGB_565)
        for (x in 0 until matrix.width) for (y in 0 until matrix.height) bmp.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
        bmp.asImageBitmap()
    }
    Image(bitmap, contentDescription = "Bill QR code", modifier = modifier.clip(RoundedCornerShape(16.dp)).background(Color.White).padding(10.dp))
}

@Composable
fun WarningRow(severity: String, message: String) {
    val color = when (severity) {
        "danger" -> Danger
        "warn" -> Amber
        else -> TextLo
    }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.12f)).padding(10.dp), verticalAlignment = Alignment.Top) {
        Text(if (severity == "info") "ℹ" else "⚠", color = color, fontSize = 14.sp)
        Spacer(Modifier.width(8.dp))
        Text(message, color = if (severity == "info") TextLo else color, fontSize = 13.sp)
    }
}

@Composable
fun KeyValue(key: String, value: String, valueColor: Color = TextHi) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(key, color = TextLo, fontSize = 13.sp)
        Text(value, color = valueColor, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

fun shortAddress(a: String) = if (a.length > 10) a.take(4) + "…" + a.takeLast(4) else a

/** Human token amounts: 4 significant decimals for small numbers, grouping for big ones. */
fun fmtToken(amount: Double): String {
    if (amount == 0.0) return "0"
    val bd = BigDecimal(amount)
    return when {
        amount >= 1_000_000 -> DecimalFormat("#,##0").format(bd.setScale(0, RoundingMode.HALF_UP))
        amount >= 1_000 -> DecimalFormat("#,##0.##").format(bd)
        amount >= 1 -> DecimalFormat("#,##0.####").format(bd)
        else -> bd.round(java.math.MathContext(4)).stripTrailingZeros().toPlainString()
    }
}

fun fmtUsd(v: Double): String = when {
    v >= 1e6 -> String.format("$%.1fM", v / 1e6)
    v >= 1e3 -> String.format("$%.0fk", v / 1e3)
    else -> String.format("$%.0f", v)
}

/** Fiat price of a token, e.g. 0.1833 Kč or 1,390.27 Kč. */
fun fmtFiatPrice(v: Double, code: String): String {
    val nf = java.text.NumberFormat.getCurrencyInstance(com.longtail_split.core.Fiat.localeFor(code))
    runCatching { nf.currency = java.util.Currency.getInstance(code.uppercase()) }
    nf.maximumFractionDigits = when {
        v >= 100 -> 2
        v >= 1 -> 3
        v >= 0.01 -> 4
        else -> 8
    }
    nf.minimumFractionDigits = minOf(2, nf.maximumFractionDigits)
    return nf.format(v)
}

val MintColor = Mint
