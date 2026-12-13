package cc.moka.sonora

import android.Manifest
import android.content.ComponentName
import android.content.ContentUris
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

data class Song(val id: Long, val title: String, val artist: String, val album: String,
                val albumId: Long, val duration: Long, val uri: Uri, val path: String?)

private val Bg = Color(0xFF101014)
private val Surface = Color(0xFF1B1B23)
private val Accent = Color(0xFFFF5B6A)
private val Muted = Color(0xFF9A9AA8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Accent, background = Bg, surface = Surface,
                onBackground = Color.White, onSurface = Color.White)) {
                Surface(Modifier.fillMaxSize(), color = Bg) { SonoraApp() }
            }
        }
    }
}

fun loadSongs(ctx: android.content.Context): List<Song> {
    val out = mutableListOf<Song>()
    val proj = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.DATA)
    val sel = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
    ctx.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj, sel, null,
        "${MediaStore.Audio.Media.TITLE} ASC")?.use { c ->
        while (c.moveToNext()) {
            val id = c.getLong(0)
            out += Song(id, c.getString(1) ?: "未知歌曲", c.getString(2) ?: "未知艺人",
                c.getString(3) ?: "未知专辑", c.getLong(4), c.getLong(5),
                ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id),
                c.getString(6))
        }
    }
    return out
}

fun Song.toMediaItem(): MediaItem = MediaItem.Builder().setUri(uri).setMediaId(id.toString())
    .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist)
        .setAlbumTitle(album)
        .setArtworkUri(Uri.parse("content://media/external/audio/albumart/$albumId")).build())
    .build()

data class LyricLine(val timeMs: Long, val text: String)

fun loadLyrics(song: Song?): List<LyricLine> {
    val path = song?.path ?: return emptyList()
    val lrc = File(path.substringBeforeLast('.') + ".lrc")
    if (!lrc.exists()) return emptyList()
    val re = Regex("""\[(\d+):(\d+(?:\.\d+)?)]""")
    return try {
        lrc.readLines().flatMap { line ->
            val matches = re.findAll(line).toList()
            val text = line.replace(re, "").trim()
            if (text.isEmpty()) emptyList() else matches.map { m ->
                LyricLine(m.groupValues[1].toLong() * 60000 +
                    (m.groupValues[2].toDouble() * 1000).toLong(), text)
            }
        }.sortedBy { it.timeMs }
    } catch (e: Exception) { emptyList() }
}

fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun AlbumArt(albumId: Long, size: Int) {
    val ctx = LocalContext.current
    val bmp by produceState<android.graphics.Bitmap?>(null, albumId) {
        value = withContext(Dispatchers.IO) {
            try {
                ctx.contentResolver.openInputStream(
                    Uri.parse("content://media/external/audio/albumart/$albumId"))
                    ?.use { BitmapFactory.decodeStream(it) }
            } catch (e: Exception) { null }
        }
    }
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(8.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF3A2B4A), Color(0xFF7A2E3F)))),
        contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Filled.MusicNote, null, tint = Color.White.copy(alpha = 0.7f))
    }
}

@Composable
fun SonoraApp() {
    val ctx = LocalContext.current
    val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
               else Manifest.permission.READ_EXTERNAL_STORAGE
    var granted by remember { mutableStateOf(
        ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) {
        if (!granted) launcher.launch(perm)
        if (Build.VERSION.SDK_INT >= 33) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    var songs by remember { mutableStateOf<List<Song>>(emptyList()) }
    LaunchedEffect(granted) {
        if (granted) songs = withContext(Dispatchers.IO) { loadSongs(ctx) }
    }

    var controller by remember { mutableStateOf<MediaController?>(null) }
    DisposableEffect(Unit) {
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val future = MediaController.Builder(ctx, token).buildAsync()
        future.addListener({ controller = future.get() }, MoreExecutors.directExecutor())
        onDispose { MediaController.releaseFuture(future) }
    }

    var currentId by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var queue by remember { mutableStateOf<List<Song>>(emptyList()) }
    DisposableEffect(controller) {
        val c = controller ?: return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                currentId = item?.mediaId
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
        }
        c.addListener(listener)
        currentId = c.currentMediaItem?.mediaId
        playing = c.isPlaying
        onDispose { c.removeListener(listener) }
    }
    LaunchedEffect(controller) {
        while (true) { position = controller?.currentPosition ?: 0L; delay(500) }
    }

    val current = songs.firstOrNull { it.id.toString() == currentId }
        ?: queue.firstOrNull { it.id.toString() == currentId }

    fun playList(list: List<Song>, index: Int) {
        val c = controller ?: return
        queue = list
        c.setMediaItems(list.map { it.toMediaItem() }, index, 0L)
        c.prepare(); c.play()
    }

    var tab by remember { mutableIntStateOf(0) }
    var detailTitle by remember { mutableStateOf<String?>(null) }
    var detailSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    var showPlayer by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Text("Sonora", fontSize = 30.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 4.dp))
            Text("本地音乐 · ${songs.size} 首", color = Muted, fontSize = 13.sp,
                modifier = Modifier.padding(start = 20.dp, bottom = 12.dp))
            if (!granted) {
                Column(Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("需要音乐权限才能扫描本地歌曲", color = Muted)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { launcher.launch(perm) }) { Text("授权") }
                }
            } else if (detailTitle != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { detailTitle = null }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                    Text(detailTitle!!, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                SongList(detailSongs, currentId) { i -> playList(detailSongs, i) }
            } else {
                when (tab) {
                    0 -> SongList(songs, currentId) { i -> playList(songs, i) }
                    1 -> GroupList(songs.groupBy { it.album }) { name, list ->
                        detailTitle = name; detailSongs = list }
                    2 -> GroupList(songs.groupBy { it.artist }) { name, list ->
                        detailTitle = name; detailSongs = list }
                    else -> {
                        OutlinedTextField(query, { query = it },
                            placeholder = { Text("搜索歌曲、艺人、专辑") },
                            leadingIcon = { Icon(Icons.Filled.Search, null) },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            singleLine = true, shape = RoundedCornerShape(14.dp))
                        val results = if (query.isBlank()) emptyList() else songs.filter {
                            it.title.contains(query, true) || it.artist.contains(query, true) ||
                            it.album.contains(query, true) }
                        SongList(results, currentId) { i -> playList(results, i) }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            if (current != null) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(16.dp)).background(Surface)
                    .clickable { showPlayer = true }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    AlbumArt(current.albumId, 48)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(current.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold)
                        Text(current.artist, color = Muted, fontSize = 13.sp, maxLines = 1)
                    }
                    IconButton(onClick = { controller?.seekToPreviousMediaItem() }) {
                        Icon(Icons.Filled.SkipPrevious, "上一首") }
                    IconButton(onClick = {
                        if (playing) controller?.pause() else controller?.play() }) {
                        Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            "播放/暂停", tint = Accent) }
                    IconButton(onClick = { controller?.seekToNextMediaItem() }) {
                        Icon(Icons.Filled.SkipNext, "下一首") }
                }
            }
            NavigationBar(containerColor = Surface) {
                listOf("歌曲" to Icons.Filled.MusicNote, "专辑" to Icons.Filled.Album,
                    "艺人" to Icons.Filled.Person, "搜索" to Icons.Filled.Search)
                    .forEachIndexed { i, (label, icon) ->
                        NavigationBarItem(selected = tab == i && detailTitle == null,
                            onClick = { tab = i; detailTitle = null },
                            icon = { Icon(icon, label) }, label = { Text(label) })
                    }
            }
        }

        if (showPlayer && current != null) {
            PlayerScreen(current, queue, currentId, playing, position,
                onClose = { showPlayer = false },
                onToggle = { if (playing) controller?.pause() else controller?.play() },
                onNext = { controller?.seekToNextMediaItem() },
                onPrev = { controller?.seekToPreviousMediaItem() },
                onSeek = { controller?.seekTo(it) },
                onQueueItem = { i -> controller?.seekTo(i, 0L); controller?.play() })
        }
    }
}

@Composable
fun ColumnScope.SongList(list: List<Song>, currentId: String?, onPlay: (Int) -> Unit) {
    if (list.isEmpty()) {
        Text("没有歌曲", color = Muted, modifier = Modifier.padding(24.dp))
        return
    }
    LazyColumn(Modifier.weight(1f, fill = false)) {
        itemsIndexed(list) { i, song ->
            val active = song.id.toString() == currentId
            Row(Modifier.fillMaxWidth().clickable { onPlay(i) }
                .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                AlbumArt(song.albumId, 52)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (active) Accent else Color.White,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                    Text("${song.artist} · ${song.album}", color = Muted, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(fmt(song.duration), color = Muted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun ColumnScope.GroupList(groups: Map<String, List<Song>>,
                          onOpen: (String, List<Song>) -> Unit) {
    val entries = groups.entries.sortedBy { it.key.lowercase() }
    LazyColumn(Modifier.weight(1f, fill = false)) {
        items(entries) { (name, list) ->
            Row(Modifier.fillMaxWidth().clickable { onOpen(name, list) }
                .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                AlbumArt(list.first().albumId, 52)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold)
                    Text("${list.size} 首", color = Muted, fontSize = 13.sp)
                }
                Icon(Icons.Filled.ChevronRight, null, tint = Muted)
            }
        }
    }
}

@Composable
fun PlayerScreen(song: Song, queue: List<Song>, currentId: String?, playing: Boolean,
                 position: Long, onClose: () -> Unit, onToggle: () -> Unit,
                 onNext: () -> Unit, onPrev: () -> Unit, onSeek: (Long) -> Unit,
                 onQueueItem: (Int) -> Unit) {
    var showQueue by remember { mutableStateOf(false) }
    val lyrics = remember(song.id) { loadLyrics(song) }
    val activeLine = lyrics.indexOfLast { it.timeMs <= position }
    Column(Modifier.fillMaxSize()
        .background(Brush.verticalGradient(listOf(Color(0xFF2A1E33), Bg)))
        .padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.KeyboardArrowDown, "关闭") }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { showQueue = !showQueue }) {
                Icon(Icons.AutoMirrored.Filled.QueueMusic, "队列",
                    tint = if (showQueue) Accent else Color.White) }
        }
        if (showQueue) {
            Text("播放队列", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.weight(1f)) {
                itemsIndexed(queue) { i, s ->
                    Row(Modifier.fillMaxWidth().clickable { onQueueItem(i) }
                        .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        AlbumArt(s.albumId, 44)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (s.id.toString() == currentId) Accent else Color.White)
                            Text(s.artist, color = Muted, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
            }
        } else {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                if (lyrics.isEmpty()) {
                    AlbumArt(song.albumId, 260)
                } else {
                    LazyColumn(Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        contentPadding = PaddingValues(vertical = 120.dp)) {
                        itemsIndexed(lyrics) { i, line ->
                            Text(line.text,
                                color = if (i == activeLine) Color.White else Muted,
                                fontSize = if (i == activeLine) 22.sp else 17.sp,
                                fontWeight = if (i == activeLine) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.padding(vertical = 6.dp))
                        }
                    }
                }
            }
        }
        Text(song.title, fontSize = 24.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${song.artist} · ${song.album}", color = Muted, maxLines = 1)
        Spacer(Modifier.height(12.dp))
        Slider(value = position.toFloat(),
            onValueChange = { onSeek(it.toLong()) },
            valueRange = 0f..song.duration.coerceAtLeast(1).toFloat(),
            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent))
        Row(Modifier.fillMaxWidth()) {
            Text(fmt(position), color = Muted, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(fmt(song.duration), color = Muted, fontSize = 12.sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrev, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Filled.SkipPrevious, "上一首", Modifier.size(36.dp)) }
            FilledIconButton(onClick = onToggle, modifier = Modifier.size(72.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Accent)) {
                Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    "播放/暂停", Modifier.size(40.dp), tint = Color.White) }
            IconButton(onClick = onNext, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Filled.SkipNext, "下一首", Modifier.size(36.dp)) }
        }
        Spacer(Modifier.height(16.dp))
    }
}
