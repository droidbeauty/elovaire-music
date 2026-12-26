package elovaire.music.droidbeauty.app.ui.components

import elovaire.music.droidbeauty.app.ui.theme.FrostOpacity
import android.os.Build
import elovaire.music.droidbeauty.app.ui.i18n.LocalAppLanguage
import elovaire.music.droidbeauty.app.ui.i18n.artworkPlaceholderLabel

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import android.net.Uri
import androidx.palette.graphics.Palette
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import elovaire.music.droidbeauty.app.R
import elovaire.music.droidbeauty.app.data.artwork.ArtworkPurpose
import elovaire.music.droidbeauty.app.data.artwork.ArtworkBitmapCache
import elovaire.music.droidbeauty.app.data.artwork.ArtworkGradientCache
import elovaire.music.droidbeauty.app.data.artwork.artworkRequestKey
import elovaire.music.droidbeauty.app.data.library.network.ServerArtworkUri
import elovaire.music.droidbeauty.app.data.artwork.invalidateArtworkCaches as invalidateDataArtworkCaches
import elovaire.music.droidbeauty.app.data.artwork.loadArtworkBitmapAwaitingAdmission
import elovaire.music.droidbeauty.app.data.artwork.normalizeArtworkRequestSize
import elovaire.music.droidbeauty.app.domain.model.Album
import elovaire.music.droidbeauty.app.domain.model.Audiobook
import elovaire.music.droidbeauty.app.ui.LocalBackendResourceTracker
import elovaire.music.droidbeauty.app.ui.theme.ElovaireRadii
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun rememberAlbumArtworkUri(album: Album): Uri? {
    val candidates = remember(album.artUri, album.songs) {
        (listOf(album.artUri) + album.songs.map { it.artUri }).filterNotNull().distinct()
    }
    return rememberAvailableArtworkUri(candidates)
}

@Composable
internal fun rememberAudiobookArtworkUri(book: Audiobook): Uri? {
    val candidates = remember(book.artUri, book.parts) {
        (listOf(book.artUri) + book.parts.map { it.song.artUri }).filterNotNull().distinct()
    }
    return rememberAvailableArtworkUri(candidates)
}

@Composable
private fun artworkRevision(uris: List<Uri>): Long {
    if (uris.isEmpty()) return 0L
    val observer = remember(uris) { ArtworkGradientCache.Observation(uris) }
    DisposableEffect(observer) {
        observer.start()
        onDispose { observer.stop() }
    }
    return observer.changes.collectAsStateWithLifecycle().value
}

@Composable
internal fun rememberAvailableArtworkUri(candidates: List<Uri>): Uri? {
    val context = LocalContext.current
    val resourceTracker = LocalBackendResourceTracker.current
    if (candidates.size < 2) return candidates.firstOrNull()
    val revision = artworkRevision(candidates)
    return key(candidates, resourceTracker, revision) {
        produceState<Uri?>(candidates.first()) {
            for (candidate in candidates) {
                if (loadArtworkBitmapAwaitingAdmission(context, candidate, 384, resourceTracker = resourceTracker) != null) {
                    value = candidate
                    break
                }
            }
        }.value
    }
}

internal val SmallArtworkPlaceholderIconSize = 20.dp

@Composable
fun ArtworkImage(
    uri: Uri?,
    modifier: Modifier = Modifier,
    title: String = "",
    cornerRadius: Dp = ElovaireRadii.artwork,
    requestedSizePx: Int = 384,
    placeholderIconSize: Dp = 30.dp,
    @DrawableRes placeholderIconResId: Int = R.drawable.ic_lucide_music,
    showArtworkGlow: Boolean = false,
    overlay: (@Composable BoxScope.() -> Unit)? = null,
) {
    val image = rememberArtworkBitmap(uri = uri, size = requestedSizePx)
    ArtworkImageContent(
        artworkBitmap = image.value,
        uri = uri,
        modifier = modifier,
        title = title,
        cornerRadius = cornerRadius,
        requestedSizePx = requestedSizePx,
        placeholderIconSize = placeholderIconSize,
        placeholderIconResId = placeholderIconResId,
        showArtworkGlow = showArtworkGlow,
        overlay = overlay,
    )
}

@Composable
internal fun ArtworkImageContent(
    artworkBitmap: ImageBitmap?,
    uri: Uri?,
    modifier: Modifier = Modifier,
    title: String = "",
    cornerRadius: Dp = ElovaireRadii.artwork,
    requestedSizePx: Int = 384,
    placeholderIconSize: Dp = 30.dp,
    @DrawableRes placeholderIconResId: Int = R.drawable.ic_lucide_music,
    showArtworkGlow: Boolean = false,
    overlay: (@Composable BoxScope.() -> Unit)? = null,
) {
    // A placeholder has no palette. Let the image request populate the cache first.
    val shadowTint = if (showArtworkGlow && artworkBitmap != null) rememberArtworkPaletteAccent(uri, requestedSizePx).value else null
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }

    Box(
        modifier = modifier,
    ) {
        ArtworkPaletteShadow(
            cornerRadius = cornerRadius,
            tint = shadowTint,
            blurRadius = 12.dp,
        )
        val surface = MaterialTheme.colorScheme.surfaceVariant
        val background = when {
            artworkBitmap != null -> Modifier.background(surface)
            placeholderIconResId == R.drawable.ic_lucide_music ->
                Modifier.recordSleeve(surface, MaterialTheme.colorScheme.onSurface)
            else -> Modifier.background(surface)
        }
        Box(modifier = Modifier.fillMaxSize().clip(shape).then(background)) {
            if (artworkBitmap != null) {
                Image(
                    bitmap = artworkBitmap,
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                if (surface.alpha < 1f) Box(Modifier.matchParentSize().background(surface))
                Icon(
                    painter = painterResource(id = placeholderIconResId),
                    contentDescription = title.ifBlank { artworkPlaceholderLabel(LocalAppLanguage.current) },
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    modifier = Modifier.align(Alignment.Center).size(placeholderIconSize),
                )
            }

            overlay?.invoke(this)
        }
    }
}

// A still pressing for missing album covers. At row size the existing glyph alone is clearer.
private fun Modifier.recordSleeve(surface: Color, ink: Color) = drawWithCache {
    val diameter = size.minDimension
    if (diameter < 80.dp.toPx()) return@drawWithCache onDrawBehind { drawRect(surface) }
    val glint = ink.copy(alpha = 0.13f)
    val quiet = ink.copy(alpha = 0.018f)
    val reflection = Brush.sweepGradient(listOf(quiet, glint, quiet, quiet, glint, quiet, quiet))
    val edge = Stroke(1.dp.toPx().coerceAtMost(diameter / 220f))
    val groove = ink.copy(alpha = 0.065f)
    val bands = if (diameter > 180.dp.toPx()) 12 else 6
    onDrawBehind {
        drawRect(surface)
        drawCircle(reflection, diameter * 0.43f)
        repeat(bands) { i ->
            drawCircle(groove, diameter * (0.43f - i * 0.22f / bands), style = edge)
        }
        drawCircle(surface, diameter * 0.20f)
        drawCircle(glint, diameter * 0.20f, style = edge)
    }
}

// Reuse the already loaded cover. The card clips the blur, never the text or controls.
@Composable
internal fun BoxScope.FrostedArtwork(bitmap: ImageBitmap?, muted: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val backing = if (muted) colors.surface else colors.background
    Box(Modifier.matchParentSize().background(backing)) {
        if (bitmap != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                // Dark artwork should tint light chrome without turning it charcoal.
                alpha = (if (colors.background.luminance() > 0.5f) 0.36f else 1f) *
                    (if (muted) 0.52f else 1f),
                modifier = Modifier.matchParentSize().blur(24.dp),
            )
        }
        Box(Modifier.matchParentSize().background(colors.surface.copy(alpha = FrostOpacity)))
    }
}

@Composable
internal fun BoxScope.ArtworkPaletteShadow(
    cornerRadius: Dp,
    tint: Color?,
    blurRadius: Dp = 18.dp,
    verticalOffset: Dp = 6.dp,
) {
    if (tint != null) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxSize()
                .offset(y = verticalOffset)
                .drawWithCache {
                    val center = Offset(size.width / 2f, size.height * 0.82f)
                    val radius = maxOf(size.width, size.height) * 0.52f +
                        blurRadius.toPx() + cornerRadius.toPx() * 0.1f
                    val shadow = Brush.radialGradient(
                        0f to tint.copy(alpha = 0.12f),
                        0.5f to tint.copy(alpha = 0.05f),
                        1f to Color.Transparent,
                        center = center,
                        radius = radius,
                    )
                    onDrawBehind {
                        scale(scaleX = 1f, scaleY = 0.55f, pivot = center) {
                            drawCircle(shadow, radius = radius, center = center)
                        }
                    }
                },
        )
    }
}

@Composable
fun rememberArtworkBitmap(
    uri: Uri?,
    size: Int,
): State<ImageBitmap?> {
    val context = LocalContext.current
    val resourceTracker = LocalBackendResourceTracker.current
    val invalidationRevision = artworkRevision(remember(uri) { listOfNotNull(uri) })
    val normalizedSize = normalizeArtworkRequestSize(size)
    val requestKey = remember(uri, normalizedSize) {
        artworkRequestKey(uri, normalizedSize, artworkPurposeForSize(normalizedSize))
    }
    val serverArtwork = remember(uri) { uri?.let(ServerArtworkUri::isServerArtwork) == true }
    if (requestKey == null) return rememberUpdatedState(null)
    // produceState keys restart the producer but retain its last value. Replace the state too,
    // so even the first committed frame belongs to this request.
    return key(requestKey, resourceTracker, invalidationRevision) {
        val exact = remember { if (serverArtwork) null else ArtworkBitmapCache[requestKey.cacheKey]?.asImageBitmap() }
        if (exact != null) {
            rememberUpdatedState(exact)
        } else {
            val fallback = remember {
                if (serverArtwork) null else {
                    ArtworkBitmapCache.bestForUri(requestKey.uri, requestKey.targetPx, requestKey.purpose)?.asImageBitmap()
                }
            }
            produceState(fallback) {
                val loaded = withContext(Dispatchers.IO) {
                    loadArtworkBitmapAwaitingAdmission(context, requestKey, resourceTracker)?.also { bitmap ->
                        bitmap.prepareToDraw()
                    }?.asImageBitmap()
                }
                if (loaded != null) value = loaded
            }
        }
    }
}

@Composable
fun rememberArtworkGradient(uri: Uri?): State<List<Color>> {
    val context = LocalContext.current
    val resourceTracker = LocalBackendResourceTracker.current
    val invalidationRevision = artworkRevision(remember(uri) { listOfNotNull(uri) })
    val fallbackColor = MaterialTheme.colorScheme.primary
    val foundation = MaterialTheme.colorScheme.background
    val cacheKey = remember(uri, fallbackColor, foundation) {
        rememberGradientCacheKey(uri, 512, fallbackColor, foundation)
    }
    val cached = remember(cacheKey, resourceTracker, invalidationRevision) {
        if (uri == null || ServerArtworkUri.isServerArtwork(uri)) null else {
            ArtworkGradientCache.gradient(cacheKey)?.toComposeColors()
        }
    }
    val initial = remember(cached, fallbackColor, foundation) {
        cached ?: defaultArtworkGradient(fallbackColor, foundation)
    }
    if (uri == null || cached != null) return rememberUpdatedState(initial)
    return key(cacheKey, resourceTracker, invalidationRevision) {
        produceState(initial) {
            val writeRevision = ArtworkGradientCache.invalidationRevision.value
            value = withContext(Dispatchers.IO) {
                val bitmap = loadArtworkBitmapAwaitingAdmission(context, uri, 512, resourceTracker = resourceTracker)
                (bitmap?.let { paletteFromBitmap(it, foundation) } ?: defaultArtworkGradient(fallbackColor, foundation)).also { gradient ->
                    ArtworkGradientCache.putGradient(cacheKey, gradient.map { it.toArgb() }, writeRevision)
                }
            }
        }
    }
}

@Composable
fun rememberArtworkPaletteAccent(
    uri: Uri?,
    size: Int = 512,
): State<Color?> {
    val context = LocalContext.current
    val resourceTracker = LocalBackendResourceTracker.current
    val invalidationRevision = artworkRevision(remember(uri) { listOfNotNull(uri) })
    val normalizedSize = normalizeArtworkRequestSize(size)
    val cacheKey = remember(uri, normalizedSize) { rememberPaletteAccentCacheKey(uri, normalizedSize) }
    if (cacheKey == null) return rememberUpdatedState(null)
    return key(cacheKey, resourceTracker, invalidationRevision) {
        val cached = remember {
            if (uri != null && ServerArtworkUri.isServerArtwork(uri)) null else ArtworkGradientCache.accent(cacheKey)
        }
        if (cached != null) {
            rememberUpdatedState(Color(cached))
        } else {
            produceState<Color?>(null) {
                val writeRevision = ArtworkGradientCache.invalidationRevision.value
                val bitmap = withContext(Dispatchers.IO) {
                    loadArtworkBitmapAwaitingAdmission(context, uri, normalizedSize, resourceTracker = resourceTracker)
                }
                val accent = bitmap?.let {
                    withContext(Dispatchers.Default) {
                        val palette = Palette.from(it).generate()
                        val swatch = palette.darkMutedSwatch
                            ?: palette.mutedSwatch
                            ?: palette.dominantSwatch
                            ?: palette.darkVibrantSwatch
                            ?: palette.vibrantSwatch
                        swatch?.rgb?.let(::mutedPaletteColor)
                    }
                }
                value = accent
                if (accent != null) {
                    ArtworkGradientCache.putAccent(cacheKey, accent.toArgb(), writeRevision)
                }
            }
        }
    }
}

private fun mutedPaletteColor(rgb: Int): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(rgb, hsv)
    hsv[1] = (hsv[1] * 0.58f).coerceAtMost(0.62f)
    hsv[2] = hsv[2].coerceAtMost(0.78f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

internal fun invalidateArtworkCaches(uris: Collection<Uri?>) {
    invalidateDataArtworkCaches(uris)
}

private fun List<Int>.toComposeColors(): List<Color> = map(::Color)

private fun rememberGradientCacheKey(
    uri: Uri?,
    size: Int,
    fallbackColor: Color,
    foundation: Color,
): String {
    val requestKey = artworkRequestKey(
        uri = uri,
        targetPx = size,
        purpose = ArtworkPurpose.UiLarge,
    )?.cacheKey.orEmpty()
    return "$requestKey|gradient|${fallbackColor.toArgb()}|${foundation.toArgb()}"
}

private fun rememberPaletteAccentCacheKey(
    uri: Uri?,
    size: Int,
): String? {
    return artworkRequestKey(
        uri = uri,
        targetPx = size,
        purpose = artworkPurposeForSize(size),
    )?.let { "${it.cacheKey}|accent" }
}

private fun artworkPurposeForSize(size: Int): ArtworkPurpose {
    return if (size <= 256) ArtworkPurpose.UiGrid else ArtworkPurpose.UiLarge
}

private fun paletteFromBitmap(
    bitmap: Bitmap,
    foundation: Color,
): List<Color> {
    var red = 0L
    var green = 0L
    var blue = 0L
    var samples = 0L
    val stepX = (bitmap.width / 18).coerceAtLeast(1)
    val stepY = (bitmap.height / 18).coerceAtLeast(1)

    for (x in 0 until bitmap.width step stepX) {
        for (y in 0 until bitmap.height step stepY) {
            val color = bitmap.getPixel(x, y)
            red += android.graphics.Color.red(color)
            green += android.graphics.Color.green(color)
            blue += android.graphics.Color.blue(color)
            samples++
        }
    }

    if (samples == 0L) return defaultArtworkGradient(Color(0xFF6F5840), foundation)

    val base = Color(
        android.graphics.Color.argb(
            255,
            (red / samples).toInt(),
            (green / samples).toInt(),
            (blue / samples).toInt(),
        ),
    )
    return defaultArtworkGradient(base, foundation)
}

private fun defaultArtworkGradient(
    base: Color,
    foundation: Color,
): List<Color> {
    val softened = base.copy(alpha = 0.16f).compositeOver(foundation)
    val accent = base.copy(alpha = 0.08f).compositeOver(foundation)
    return listOf(softened, foundation, accent)
}
