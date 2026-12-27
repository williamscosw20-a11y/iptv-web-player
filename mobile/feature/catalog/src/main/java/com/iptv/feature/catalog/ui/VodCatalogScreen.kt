package com.iptv.feature.catalog.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Dialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import com.iptv.core.designsystem.components.ConfirmDeleteDialog
import com.iptv.core.designsystem.components.EmptyState
import com.iptv.core.designsystem.components.IptvAsyncImage
import com.iptv.core.designsystem.components.LoadingState
import com.iptv.core.storage.entity.CategoryEntity
import com.iptv.core.storage.entity.ChannelEntity
import com.iptv.core.storage.entity.DownloadEntity
import com.iptv.feature.catalog.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * Películas y Series: descubrimiento por carruseles con destacado, fila de
 * favoritos y una fila por categoría. "Ver todo" abre la parrilla paginada;
 * la búsqueda muestra resultados en parrilla.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VodCatalogScreen(
    kind: ContentKind,
    onItemClick: (Long) -> Unit,
    onResumeItem: ((Long) -> Unit)? = null,
    active: Boolean = true,
    viewModel: VodCatalogViewModel = hiltViewModel(key = kind.name),
) {
    // La VM de cada sección es una instancia keyed dentro del destino "home":
    // attach() fija la sección antes de que los flows se coleccionen.
    viewModel.attach(kind)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    val languages by viewModel.languages.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val browseLoaded by viewModel.browseLoaded.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val favOverride = viewModel::favOverride
    val content = viewModel.paging.collectAsLazyPagingItems()
    var showLanguagePicker by remember { mutableStateOf(false) }
    var showCategoryPicker by remember { mutableStateOf(false) }
    var categoryQuery by remember { mutableStateOf("") }
    // Borrar una descarga es destructivo: todos los puntos (menú del póster,
    // papelera de la lista, parrilla) piden confirmación antes de llamar al VM.
    var pendingDelete by remember { mutableStateOf<DownloadEntity?>(null) }

    // Android 13+: sin POST_NOTIFICATIONS la descarga funciona igual pero el
    // progreso no es visible. Se pide una vez, cuando hay algo descargándose.
    val context = LocalContext.current
    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    LaunchedEffect(downloads.isNotEmpty()) {
        if (downloads.isNotEmpty() &&
            Build.VERSION.SDK_INT >= 33 &&
            !viewModel.wasMediaPermsAsked() &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            viewModel.markMediaPermsAsked()
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    // La parrilla/búsqueda recargan vía LazyPagingItems: el indicador se
    // sostiene mientras dure ese refresh además del suelo del ViewModel.
    var pulledRefresh by remember { mutableStateOf(false) }
    LaunchedEffect(content.loadState.refresh) {
        if (content.loadState.refresh !is LoadState.Loading) pulledRefresh = false
    }

    // "Ver todo" y búsqueda activa son estados internos de la pantalla:
    // Atrás limpia la búsqueda o vuelve a los carruseles en lugar de salir.
    // Una pestaña oculta (keep alive) no debe capturar el gesto.
    BackHandler(enabled = active && showCategoryPicker) { showCategoryPicker = false }
    BackHandler(enabled = active && state.query.isNotBlank()) { viewModel.onQueryChange("") }
    BackHandler(enabled = active && state.grid != null && state.query.isBlank()) {
        viewModel.closeGrid()
    }

    // El mismo refresco lo dispara el pull-to-refresh táctil o el botón de
    // la cabecera que aparece en TV (donde no hay gesto de arrastre).
    val doRefresh = {
        pulledRefresh = true
        viewModel.refresh()
        content.refresh()
    }
    Column(Modifier.fillMaxSize().background(CinemaBlack)) {
        CatalogHeader(
            title = stringResource(titleFor(kind)),
            subtitle = stringResource(R.string.catalog_browse_subtitle),
            query = state.query,
            searchHint = stringResource(searchHintFor(kind)),
            onQueryChange = viewModel::onQueryChange,
            onFilter = if (categories.isNotEmpty()) {
                { showCategoryPicker = true }
            } else null,
            onRefresh = doRefresh,
        )
        PullToRefreshBox(
            isRefreshing = isRefreshing ||
                (pulledRefresh && content.loadState.refresh is LoadState.Loading),
            onRefresh = doRefresh,
            modifier = Modifier.weight(1f),
        ) {
            when {
                state.query.isNotBlank() -> SearchResults(
                    content = content,
                    kind = kind,
                    onItemClick = onItemClick,
                    onToggleFavorite = viewModel::toggleFavorite,
                    favOverride = favOverride,
                    downloads = downloads,
                    onPlay = onResumeItem,
                    onDownload = viewModel::enqueueDownload,
                    onCancelDownload = { viewModel.cancelDownload(it.id) },
                    onDeleteDownload = { pendingDelete = it },
                )
                state.grid != null -> GridMode(
                    grid = state.grid!!,
                    content = content,
                    kind = kind,
                    onBack = viewModel::closeGrid,
                    onItemClick = onItemClick,
                    onResumeItem = onResumeItem,
                    onToggleFavorite = viewModel::toggleFavorite,
                    favOverride = favOverride,
                    downloads = downloads,
                    onDownload = viewModel::enqueueDownload,
                    onCancelDownload = { viewModel.cancelDownload(it.id) },
                    onDeleteDownload = { pendingDelete = it },
                )
                else -> BrowseMode(
                    rows = rows,
                    loaded = browseLoaded,
                    kind = kind,
                    languages = languages,
                    categories = categories,
                    selectedLanguage = state.language,
                    onLanguageClick = { showLanguagePicker = true },
                    onCategoryClick = viewModel::openCategory,
                    onRowClick = viewModel::openGrid,
                    onItemClick = onItemClick,
                    onResumeItem = onResumeItem,
                    onToggleFavorite = viewModel::toggleFavorite,
                    favOverride = favOverride,
                    downloads = downloads,
                    onDownload = viewModel::enqueueDownload,
                    onCancelDownload = { viewModel.cancelDownload(it.id) },
                    onDeleteDownload = { pendingDelete = it },
                )
            }
        }
        if (showLanguagePicker) {
            LanguagePickerDialog(
                languages = languages,
                selected = state.language,
                onSelect = viewModel::selectLanguage,
                onDismiss = { showLanguagePicker = false },
            )
        }
        if (showCategoryPicker) {
            CategoryDrawer(
                kind = kind,
                categories = categories,
                query = categoryQuery,
                selected = (state.grid as? VodCatalogViewModel.Grid.Category)?.id,
                allSelected = state.grid is VodCatalogViewModel.Grid.All,
                onQueryChange = { categoryQuery = it },
                onSelectCategory = {
                    showCategoryPicker = false
                    categoryQuery = ""
                    viewModel.openCategory(it)
                },
                onSelectAll = {
                    showCategoryPicker = false
                    categoryQuery = ""
                    viewModel.openAll()
                },
                onDismiss = { showCategoryPicker = false },
            )
        }
        pendingDelete?.let { download ->
            ConfirmDeleteDialog(
                title = stringResource(R.string.catalog_download_delete_title),
                text = stringResource(
                    R.string.catalog_download_delete_confirm, download.title,
                ),
                onConfirm = {
                    viewModel.deleteDownload(download.id)
                    pendingDelete = null
                },
                onDismiss = { pendingDelete = null },
            )
        }
    }
}

@Composable
private fun BrowseMode(
    rows: List<VodCatalogViewModel.BrowseRow>,
    loaded: Boolean,
    kind: ContentKind,
    languages: List<Pair<String, Int>>,
    categories: List<CategoryEntity>,
    selectedLanguage: String?,
    onLanguageClick: () -> Unit,
    onCategoryClick: (CategoryEntity) -> Unit,
    onRowClick: (VodCatalogViewModel.BrowseRow) -> Unit,
    onItemClick: (Long) -> Unit,
    onResumeItem: ((Long) -> Unit)?,
    onToggleFavorite: (ChannelEntity) -> Unit,
    favOverride: (Long) -> Boolean?,
    downloads: Map<Long, DownloadEntity>,
    onDownload: (ChannelEntity) -> Unit,
    onCancelDownload: (ChannelEntity) -> Unit,
    onDeleteDownload: (DownloadEntity) -> Unit,
) {
    // Todo dentro del LazyColumn: es el hijo scrollable que necesita el
    // gesto de pull-to-refresh, también en los estados vacío y de carga.
    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "platforms") {
            val platforms = listOf(
                "Netflix", "Prime Video", "Disney+", "HBO Max",
                "Paramount+", "ViX", "Hulu", "Crunchyroll", "Apple TV+",
            )
            Column {
                Text(
                    text = "Plataformas",
                    color = MutedText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, bottom = 8.dp),
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                ) {
                    items(platforms) { platform ->
                        val key = platform.lowercase()
                            .replace("prime video", "prime")
                            .replace("apple tv+", "apple tv")
                            .replace("hbo max", "hbo")
                        CategoryChip(
                            label = platform,
                            selected = false,
                            onClick = {
                                categories.firstOrNull { category ->
                                    val name = category.name.lowercase()
                                    name.contains(key) ||
                                        (platform == "Netflix" && name.contains("netflix")) ||
                                        (platform == "Disney+" && name.contains("disney")) ||
                                        (platform == "Prime Video" && name.contains("amazon"))
                                }?.let(onCategoryClick)
                            },
                        )
                    }
                }
            }
        }
        if (languages.isNotEmpty()) {
            item(key = "language") {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    LanguageChip(selected = selectedLanguage, onClick = onLanguageClick)
                }
            }
        }
        when {
            !loaded -> item(key = "skeleton") { BrowseSkeleton() }
            // Aunque haya chip de idiomas, sin filas se muestra el estado
            // vacío: ocupa toda la lista y mantiene vivo el pull-to-refresh.
            rows.isEmpty() -> item(key = "empty") {
                EmptyState(
                    text = stringResource(emptyMessageFor(kind)),
                    modifier = Modifier.fillParentMaxSize(),
                )
            }
            else -> {
                // "Seguir viendo" y "Descargados" contienen episodios/películas
                // reproducibles sin ficha: si el héroe los tomaba, en Series
                // abría la ficha de un episodio (kind=VOD) y fallaba la carga.
                val featured = rows.flatMap { row ->
                    when (row) {
                        is VodCatalogViewModel.BrowseRow.Category ->
                            row.items.filterNot { isHeroExcluded(row.name, it.channel.name) }.map { it.channel }
                        is VodCatalogViewModel.BrowseRow.All ->
                            row.items.filterNot { isHeroExcluded("", it.channel.name) }.map { it.channel }
                        else -> emptyList()
                    }
                }.distinctBy { it.id }.take(5)
                if (featured.isNotEmpty()) {
                    item(key = "featured") {
                        FeaturedHero(featured.map { it.withFav(favOverride) }, onItemClick, onToggleFavorite)
                    }
                }
                items(rows, key = { rowKey(it) }) { row ->
                    // "Seguir viendo" y "Descargados" reproducen directo (los
                    // episodios descargados no tienen ficha); el resto la abre.
                    val itemClick = when (row) {
                        is VodCatalogViewModel.BrowseRow.ContinueWatching,
                        is VodCatalogViewModel.BrowseRow.Downloads,
                        -> onResumeItem ?: onItemClick
                        else -> onItemClick
                    }
                    // El menú contextual aplica a películas y a items ya
                    // descargados; un póster de serie no es reproducible ni
                    // descargable (sus episodios se gestionan en su ficha).
                    val menuEnabled = kind == ContentKind.MOVIES ||
                        row is VodCatalogViewModel.BrowseRow.Downloads
                    CatalogRow(
                        row = row,
                        onRowClick = onRowClick,
                        onItemClick = itemClick,
                        onToggleFavorite = onToggleFavorite,
                        favOverride = favOverride,
                        downloads = downloads,
                        onPlay = if (menuEnabled) onResumeItem else null,
                        onDownload = if (menuEnabled) onDownload else null,
                        onCancelDownload = onCancelDownload,
                        onDeleteDownload = onDeleteDownload,
                    )
                }
            }
        }
    }
}

private fun isHeroExcluded(categoryName: String, itemName: String): Boolean {
    val text = "${categoryName} ${itemName}".lowercase()
        .replace('á', 'a').replace('é', 'e').replace('í', 'i')
        .replace('ó', 'o').replace('ú', 'u').replace('ü', 'u')
    return listOf(
        "karaoke",
        "videos musicales",
        "video musical",
        "concierto",
        "audiolibro",
        "adultos",
    ).any(text::contains)
}

@Composable
private fun CategoryDrawer(
    kind: ContentKind,
    categories: List<CategoryEntity>,
    query: String,
    selected: Long?,
    allSelected: Boolean,
    onQueryChange: (String) -> Unit,
    onSelectCategory: (CategoryEntity) -> Unit,
    onSelectAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.62f))
            .clickable(onClick = onDismiss),
    ) {
        Column(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().widthIn(max = 420.dp)
                .fillMaxWidth(0.9f).background(CinemaBlack).clickable(onClick = {}).padding(20.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (kind == ContentKind.MOVIES) "Categorías de Películas" else "Categorías de Series",
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Cerrar categorías", tint = Color.White)
                }
            }
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = {
                    Text(if (kind == ContentKind.MOVIES) "Buscar Películas..." else "Buscar Series...")
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Carmine,
                    cursorColor = Carmine,
                ),
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            )
            CategoryChoice(
                title = if (kind == ContentKind.MOVIES) "Todas las Películas" else "Todas las Series",
                selected = allSelected,
                onClick = onSelectAll,
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(categories.filter { it.name.contains(query.trim(), ignoreCase = true) }, key = { it.id }) {
                    CategoryChoice(it.name, it.id == selected) { onSelectCategory(it) }
                }
            }
            }
        }
    }
}

@Composable
private fun CategoryChoice(title: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (selected) GraphiteLight else Color.Transparent)
            .tvFocusAffordance(shape = RoundedCornerShape(10.dp), focusedScale = 1.02f)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Apps, contentDescription = null, tint = Carmine, modifier = Modifier.size(20.dp))
        Text(title, color = Color.White, modifier = Modifier.weight(1f).padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (selected) Icon(Icons.Filled.Check, contentDescription = "Seleccionada", tint = Carmine)
    }
}

@Composable
private fun FeaturedHero(
    items: List<ChannelEntity>,
    onClick: (Long) -> Unit,
    onToggleFavorite: (ChannelEntity) -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { items.size })
    LaunchedEffect(pagerState, items.size) {
        if (items.size < 2) return@LaunchedEffect
        snapshotFlow { pagerState.isScrollInProgress }.collectLatest { scrolling ->
            if (!scrolling) {
                delay(4_000)
                if (!pagerState.isScrollInProgress) {
                    pagerState.animateScrollToPage((pagerState.currentPage + 1) % items.size)
                }
            }
        }
    }
    Box(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            .fillMaxWidth()
            .height(220.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(GraphiteLight),
    ) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
            val item = items[page]
            Box(Modifier.fillMaxSize().clickable { onClick(item.id) }) {
                IptvAsyncImage(
                    model = item.logoUrl,
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f), Color.Black.copy(alpha = 0.9f)),
                        ),
                    ),
                )
                IconButton(
                    onClick = { onToggleFavorite(item) },
                    modifier = Modifier.align(Alignment.TopEnd).size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = stringResource(R.string.catalog_cd_favorite),
                        tint = if (item.isFavorite) Carmine else Color.White.copy(alpha = 0.82f),
                    )
                }
                Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
                    Text(
                        text = stringResource(R.string.catalog_featured),
                        color = Carmine,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = item.name,
                        color = Color.White,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { onClick(item.id) },
                        colors = ButtonDefaults.buttonColors(containerColor = Carmine, contentColor = Color.White),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.catalog_play), fontWeight = FontWeight.Bold)
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        repeat(items.size) { index ->
                            Box(
                                Modifier.padding(horizontal = 3.dp)
                                    .size(if (index == pagerState.currentPage) 8.dp else 6.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (index == pagerState.currentPage) Carmine
                                        else Color.White.copy(alpha = 0.45f),
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Devuelve la fila con el favorito optimista aplicado (si el usuario lo pulsó). */
private fun ChannelEntity.withFav(favOverride: (Long) -> Boolean?): ChannelEntity =
    favOverride(id)?.let { copy(isFavorite = it) } ?: this

@Composable
private fun CatalogRow(
    row: VodCatalogViewModel.BrowseRow,
    onRowClick: (VodCatalogViewModel.BrowseRow) -> Unit,
    onItemClick: (Long) -> Unit,
    onToggleFavorite: (ChannelEntity) -> Unit,
    favOverride: (Long) -> Boolean?,
    downloads: Map<Long, DownloadEntity>,
    onPlay: ((Long) -> Unit)?,
    onDownload: ((ChannelEntity) -> Unit)?,
    onCancelDownload: (ChannelEntity) -> Unit,
    onDeleteDownload: (DownloadEntity) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = rowTitle(row),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { onRowClick(row) }) {
                Text(stringResource(R.string.catalog_see_all), color = Carmine)
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = Carmine,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
        ) {
            items(row.items, key = { it.channel.id }) { item ->
                val channel = item.channel.withFav(favOverride)
                val download = downloads[channel.id]
                if (onPlay != null) {
                    PosterCardWithMenu(
                        item = channel,
                        download = download,
                        progress = item.progress,
                        onClick = { onItemClick(channel.id) },
                        onPlay = { onPlay(channel.id) },
                        onToggleFavorite = { onToggleFavorite(channel) },
                        onDownload = onDownload?.let { dl -> { dl(channel) } },
                        onCancelDownload = { onCancelDownload(channel) },
                        onDeleteDownload = { download?.let(onDeleteDownload) },
                        modifier = Modifier.width(128.dp),
                    )
                } else {
                    PosterCard(
                        item = channel,
                        progress = item.progress,
                        download = download,
                        onClick = { onItemClick(channel.id) },
                        onToggleFavorite = { onToggleFavorite(channel) },
                        modifier = Modifier.width(128.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun GridMode(
    grid: VodCatalogViewModel.Grid,
    content: LazyPagingItems<ChannelEntity>,
    kind: ContentKind,
    onBack: () -> Unit,
    onItemClick: (Long) -> Unit,
    onResumeItem: ((Long) -> Unit)?,
    onToggleFavorite: (ChannelEntity) -> Unit,
    favOverride: (Long) -> Boolean?,
    downloads: Map<Long, DownloadEntity>,
    onDownload: (ChannelEntity) -> Unit,
    onCancelDownload: (ChannelEntity) -> Unit,
    onDeleteDownload: (DownloadEntity) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.details_back),
                    tint = Color.White,
                )
            }
            Text(
                text = gridTitle(grid),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.weight(1f)) {
            if (content.loadState.refresh is LoadState.Loading && content.itemCount == 0) {
                LoadingState()
            } else if (content.itemCount == 0) {
                EmptyState(
                    text = stringResource(
                        when (grid) {
                            is VodCatalogViewModel.Grid.Favorites -> R.string.catalog_empty_favorites
                            is VodCatalogViewModel.Grid.Downloads -> R.string.catalog_downloads_empty
                            else -> emptyMessageFor(kind)
                        },
                    ),
                )
            } else {
                // Los descargados se listan con su progreso y reproducen
                // directo (un episodio no tiene ficha); el menú de descarga
                // sólo aplica a películas en el resto de parrillas.
                val isDownloads = grid is VodCatalogViewModel.Grid.Downloads
                if (isDownloads) {
                    DownloadsList(
                        content = content,
                        downloads = downloads,
                        onClick = onResumeItem ?: onItemClick,
                        onDownload = onDownload,
                        onCancelDownload = onCancelDownload,
                        onDeleteDownload = onDeleteDownload,
                    )
                } else {
                    val withMenu = kind == ContentKind.MOVIES
                    val cardClick = if (grid is VodCatalogViewModel.Grid.ContinueWatching) {
                        onResumeItem ?: onItemClick
                    } else {
                        onItemClick
                    }
                    PosterGrid(
                        content = content,
                        onClick = cardClick,
                        onToggleFavorite = onToggleFavorite,
                        favOverride = favOverride,
                        downloads = downloads,
                        onPlay = if (withMenu) onResumeItem?.let { fn -> { fn(it.id) } } else null,
                        onDownload = if (withMenu) onDownload else null,
                        onCancelDownload = onCancelDownload,
                        onDeleteDownload = onDeleteDownload,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchResults(
    content: LazyPagingItems<ChannelEntity>,
    kind: ContentKind,
    onItemClick: (Long) -> Unit,
    onToggleFavorite: (ChannelEntity) -> Unit,
    favOverride: (Long) -> Boolean?,
    downloads: Map<Long, DownloadEntity>,
    onPlay: ((Long) -> Unit)?,
    onDownload: (ChannelEntity) -> Unit,
    onCancelDownload: (ChannelEntity) -> Unit,
    onDeleteDownload: (DownloadEntity) -> Unit,
) {
    when {
        content.loadState.refresh is LoadState.Loading && content.itemCount == 0 -> LoadingState()
        content.itemCount == 0 -> LazyColumn(Modifier.fillMaxSize()) {
            // Scrollable para que el pull-to-refresh funcione también aquí.
            item {
                EmptyState(
                    text = stringResource(R.string.catalog_empty_search),
                    modifier = Modifier.fillParentMaxSize(),
                )
            }
        }
        else -> PosterGrid(
            content = content,
            onClick = onItemClick,
            onToggleFavorite = onToggleFavorite,
            favOverride = favOverride,
            downloads = downloads,
            onPlay = if (kind == ContentKind.MOVIES) {
                onPlay?.let { fn -> { fn(it.id) } }
            } else {
                null
            },
            onDownload = if (kind == ContentKind.MOVIES) onDownload else null,
            onCancelDownload = onCancelDownload,
            onDeleteDownload = onDeleteDownload,
        )
    }
}

@Composable
private fun rowTitle(row: VodCatalogViewModel.BrowseRow): String = when (row) {
    is VodCatalogViewModel.BrowseRow.ContinueWatching -> stringResource(R.string.catalog_continue_watching)
    is VodCatalogViewModel.BrowseRow.Favorites -> stringResource(R.string.catalog_favorites)
    is VodCatalogViewModel.BrowseRow.Downloads -> stringResource(R.string.catalog_downloads_row)
    is VodCatalogViewModel.BrowseRow.Category -> row.name
    is VodCatalogViewModel.BrowseRow.Uncategorized -> stringResource(R.string.catalog_more)
    is VodCatalogViewModel.BrowseRow.All -> stringResource(R.string.catalog_all)
}

@Composable
private fun gridTitle(grid: VodCatalogViewModel.Grid): String = when (grid) {
    is VodCatalogViewModel.Grid.Category -> grid.title
    is VodCatalogViewModel.Grid.Favorites -> stringResource(R.string.catalog_favorites)
    is VodCatalogViewModel.Grid.Downloads -> stringResource(R.string.catalog_downloads_row)
    is VodCatalogViewModel.Grid.ContinueWatching -> stringResource(R.string.catalog_continue_watching)
    is VodCatalogViewModel.Grid.Uncategorized -> stringResource(R.string.catalog_more)
    is VodCatalogViewModel.Grid.All -> stringResource(R.string.catalog_all)
}

private fun rowKey(row: VodCatalogViewModel.BrowseRow): String = when (row) {
    is VodCatalogViewModel.BrowseRow.ContinueWatching -> "continue-watching"
    is VodCatalogViewModel.BrowseRow.Downloads -> "downloads"
    is VodCatalogViewModel.BrowseRow.Favorites -> "favorites"
    is VodCatalogViewModel.BrowseRow.Category -> "category-${row.id}"
    is VodCatalogViewModel.BrowseRow.Uncategorized -> "uncategorized"
    is VodCatalogViewModel.BrowseRow.All -> "all"
}

private fun titleFor(kind: ContentKind): Int = when (kind) {
    ContentKind.TV -> R.string.catalog_title_tv
    ContentKind.MOVIES -> R.string.catalog_title_movies
    ContentKind.SERIES -> R.string.catalog_title_series
}
