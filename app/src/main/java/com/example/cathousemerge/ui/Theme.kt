package com.example.cathousemerge.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MonetizationOn
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.cathousemerge.R
import com.example.cathousemerge.game.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val Paper = Color(0xFFDCE89C)
internal val CardPaper = Color(0xFFFFF8DF)
internal val Ink = Color(0xFF624125)
internal val Muted = Color(0xFF795333)
internal val Wood = Color(0xFFF6B63F)
internal val DarkWood = Color(0xFFA96B36)
internal val Clay = Color(0xFFE2703A)
internal val Leaf = Color(0xFF345221)
internal val Line = Color(0xFFDCC39C)
internal val ErrorInk = Color(0xFFAD463C)
internal val Amber = Color(0xFFB45309)
internal val BodyFont = FontFamily(Font(R.font.noto_sans_sc))
internal val TitleFont = BodyFont

@Composable
internal fun CatTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Ink, onPrimary = CardPaper, secondary = DarkWood,
            background = Paper, onBackground = Ink, surface = CardPaper,
            onSurface = Ink, onSurfaceVariant = Muted, outline = Line,
            error = ErrorInk, secondaryContainer = Color(0xFFF0E1C9),
        ),
        typography = Typography(
            headlineLarge = androidx.compose.ui.text.TextStyle(fontFamily = TitleFont, fontSize = 32.sp, fontWeight = FontWeight.Bold),
            headlineMedium = androidx.compose.ui.text.TextStyle(fontFamily = TitleFont, fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
            titleLarge = androidx.compose.ui.text.TextStyle(fontFamily = TitleFont, fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
            titleMedium = androidx.compose.ui.text.TextStyle(fontFamily = BodyFont, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
            titleSmall = androidx.compose.ui.text.TextStyle(fontFamily = BodyFont, fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            bodyLarge = androidx.compose.ui.text.TextStyle(fontFamily = BodyFont, fontSize = 16.sp, lineHeight = 26.sp),
            bodyMedium = androidx.compose.ui.text.TextStyle(fontFamily = BodyFont, fontSize = 14.sp, lineHeight = 22.sp),
            bodySmall = androidx.compose.ui.text.TextStyle(fontFamily = BodyFont, fontSize = 12.sp, lineHeight = 18.sp),
            labelLarge = androidx.compose.ui.text.TextStyle(fontFamily = BodyFont, fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            labelMedium = androidx.compose.ui.text.TextStyle(fontFamily = BodyFont, fontSize = 12.sp, fontWeight = FontWeight.Medium),
        ),
        shapes = Shapes(medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(24.dp)),
        content = {
            val motionEnabled = LocalMotionEnabled.current && rememberSystemMotionEnabled()
            CompositionLocalProvider(LocalContentColor provides Ink, LocalMotionEnabled provides motionEnabled) { content() }
        },
    )
}

@Composable
internal fun GameImage(asset: String, description: String?, modifier: Modifier = Modifier, colorFilter: ColorFilter? = null) {
    val id = DrawableAssets[asset]
    if (id != null) Image(painterResource(id), description, modifier, contentScale = ContentScale.Fit, colorFilter = colorFilter)
    else Icon(Icons.Outlined.Pets, description, modifier, tint = DarkWood)
}

// Scene art is reused by the cover, the repair page, dialogue and the summary, so decoded
// bitmaps stay in memory (bounded to ~1/8 of the heap) instead of being decoded per visit.
private val sceneCacheBytes: Int =
    (Runtime.getRuntime().maxMemory() / 8).coerceIn(1L shl 20, Int.MAX_VALUE.toLong().minus(1L)).toInt()

private val sceneCache = object : LruCache<String, androidx.compose.ui.graphics.ImageBitmap>(sceneCacheBytes) {
    // ARGB_8888 decoding: 4 bytes per pixel is the size the heap actually holds.
    override fun sizeOf(key: String, value: androidx.compose.ui.graphics.ImageBitmap): Int =
        (value.width.toLong() * value.height.toLong() * 4L).coerceIn(1L, Int.MAX_VALUE.toLong().minus(1L)).toInt()
}

private fun cachedScene(path: String): androidx.compose.ui.graphics.ImageBitmap? = sceneCache.get(path)

private suspend fun decodeScene(context: Context, path: String): androidx.compose.ui.graphics.ImageBitmap? {
    cachedScene(path)?.let { return it }
    return withContext(Dispatchers.IO) {
        cachedScene(path) ?: runCatching {
            context.assets.open(path).use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
        }.getOrNull()?.also { sceneCache.put(path, it) }
    }
}

/** Warms [path] off the main thread so the first visible frame is the art, not the placeholder. */
internal suspend fun preloadScene(context: Context, path: String) {
    decodeScene(context, path)
}

/** The decoded scene at [path] (null until it loads), for callers that draw it themselves. */
@Composable
internal fun rememberSceneBitmap(path: String): androidx.compose.ui.graphics.ImageBitmap? {
    val context = LocalContext.current
    // A cache hit seeds the state synchronously, so there is no leading null/grey frame.
    var bitmap by remember(path) { mutableStateOf(cachedScene(path)) }
    LaunchedEffect(path) {
        if (bitmap == null) bitmap = decodeScene(context, path)
    }
    return bitmap
}

@Composable
internal fun SceneImage(
    path: String,
    description: String?,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.Center,
    placeholder: Color = Paper,
) {
    val bitmap = rememberSceneBitmap(path)
    Box(modifier.background(placeholder)) {
        bitmap?.let { Image(it, description, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = alignment) }
    }
}

@Composable
internal fun CatAvatar(cat: String, modifier: Modifier = Modifier, colorFilter: ColorFilter? = null) {
    GameImage("cat_$cat", catName(cat), modifier.clip(CircleShape).background(Paper).border(1.dp, Line, CircleShape), colorFilter = colorFilter)
}

@Composable
internal fun CoinAmount(coins: Int, light: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(Icons.Outlined.MonetizationOn, null, Modifier.size(18.dp), tint = if (light) Wood else DarkWood)
        Text(coins.toString(), style = MaterialTheme.typography.titleSmall, color = if (light) CardPaper else Ink)
    }
}

@Composable
internal fun SmallAction(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    TextButton(onClick, modifier.heightIn(min = 48.dp)) {
        Icon(icon, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

internal fun roomName(room: String): String = when (room) {
    "porch" -> "门廊"
    "entry" -> "玄关"
    "living" -> "客厅"
    "bedroom" -> "卧室"
    "kitchen" -> "厨房"
    "yard" -> "院子"
    "attic" -> "阁楼"
    else -> "全屋"
}

internal fun catName(cat: String): String = when (cat) {
    "daju" -> "大橘"
    "huahua" -> "花花"
    "tuanzi" -> "团子"
    "meiqiu" -> "煤球"
    "ali" -> "阿狸"
    "huzi" -> "虎子"
    "player" -> "小满"
    else -> "旁白"
}

internal fun catForDay(day: Int): String = when {
    day <= 6 -> "daju"
    day <= 9 -> "huahua"
    day <= 12 -> "tuanzi"
    day <= 15 -> "meiqiu"
    day <= 18 -> "ali"
    else -> "huzi"
}

internal fun pieceName(piece: Piece, content: GameContent): String =
    if (piece.kind == PieceKind.GENERATOR) "${content.chainById[piece.chain]?.name.orEmpty()}工具台"
    else content.itemById[piece.itemId]?.name ?: "物品"
