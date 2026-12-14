package com.medicineboxassistant

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val model = ViewModelProvider(this)[MedicineViewModel::class.java]
        setContent {
            val density = LocalDensity.current
            // Respect system font scaling; the optional app control adds another modest increase.
            CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * if (model.large) 1.15f else 1f)) {
                MaterialTheme(colorScheme = lightColorScheme(
                    primary = Color(0xFF2455A6), onPrimary = Color.White,
                    primaryContainer = Color(0xFFEAF0FC), onPrimaryContainer = Color(0xFF173B78),
                    secondary = Color(0xFF2455A6), onSecondary = Color.White,
                    secondaryContainer = Color(0xFFEAF0FC), onSecondaryContainer = Color(0xFF173B78),
                    background = Color(0xFFF5F7FB), onBackground = Color(0xFF18263D),
                    surface = Color.White, onSurface = Color(0xFF18263D),
                    surfaceVariant = Color(0xFFEDF1F8), onSurfaceVariant = Color(0xFF526079),
                    outline = Color(0xFF748197), outlineVariant = Color(0xFFD8DFEB)
                ), typography = Typography(
                    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 26.sp),
                    bodyMedium = TextStyle(fontSize = 17.sp, lineHeight = 26.sp),
                    bodySmall = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
                    labelLarge = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium)
                )) { MedicineApp(model) }
            }
        }
    }
}

@Composable
private fun MedicineApp(model: MedicineViewModel) {
    val context = LocalContext.current
    var permissionRevision by remember { mutableIntStateOf(0) }
    val localNetworkPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionRevision++
    }
    LaunchedEffect(model.demo, model.server) {
        if (!model.demo && LocalServerAccess.missing(context, model.server)) {
            localNetworkPermission.launch(LocalServerAccess.PERMISSION)
        }
    }
    var pickPhotoSource by rememberSaveable { mutableStateOf(false) }
    var detailsId by rememberSaveable { mutableStateOf<String?>(null) }
    val packageDetails = model.saved.firstOrNull { it.entryId == detailsId }.takeIf { model.page == Page.CABINET }
    var pickSaved by rememberSaveable { mutableStateOf(false) }
    var pickFromAvailablePlaces by rememberSaveable { mutableStateOf(false) }
    var pickReachablePlaces by rememberSaveable { mutableStateOf(false) }
    var reachablePlaces by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    val availablePlaces = reachablePlaces?.filter { it in model.places } ?: listOf(model.selectedPlace)
    var showPackage by remember { mutableStateOf(false) }
    var editingPackage by remember { mutableStateOf<SavedMedicine?>(null) }
    var addPlace by remember { mutableStateOf(false) }
    var allPlaces by rememberSaveable { mutableStateOf(false) }
    var generalQuestion by rememberSaveable { mutableStateOf("") }
    var generalQuestions by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var generalAnswers by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var clarification by rememberSaveable { mutableStateOf("") }
    var clarificationCount by rememberSaveable { mutableIntStateOf(0) }
    var lastModelQuestion by rememberSaveable { mutableStateOf("") }
    var clarificationInput by rememberSaveable { mutableStateOf("") }
    var generalContext by rememberSaveable { mutableStateOf("") }
    var attachedContext by rememberSaveable { mutableStateOf("") }
    var indicationQuery by remember { mutableStateOf("") }
    var indicationMatches by remember { mutableStateOf(emptyMap<String, String>()) }
    var catalogueMatches by remember { mutableStateOf(emptyList<Pair<MedicineProduct, String>>()) }
    var indicationStatus by remember { mutableStateOf("") }
    val indicationCandidates = model.cabinetResults("", true).filter {
        it.place in availablePlaces && !it.demo && !it.product.sample
    }
    LaunchedEffect(indicationQuery, indicationCandidates, model.server, model.demo, permissionRevision) {
        indicationMatches = emptyMap()
        catalogueMatches = emptyList()
        if (indicationQuery.isBlank()) return@LaunchedEffect
        if (model.demo) {
            indicationStatus = "Поиск по инструкциям доступен при подключении к серверу."
            return@LaunchedEffect
        }
        indicationStatus = "Проверяю разделы показаний…"
        val matches = mutableMapOf<String, String>()
        var failed = false
        val api = MedboxApi(model.server)
        indicationStatus = "Проверяю, нужна ли срочная помощь…"
        val triage = try {
            api.symptomTriage(indicationQuery)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        when (triage) {
            "URGENT" -> {
                indicationStatus = "Обратитесь за срочной медицинской помощью."
                return@LaunchedEffect
            }
            "CLARIFY" -> {
                val nextQuestion = if (Regex("головн.{0,8} бол|болит голов|голов[ауе] болит")
                        .containsMatchIn(indicationQuery.lowercase())) {
                    "Боль сразу стала очень сильной или усиливалась постепенно?"
                } else {
                    "Симптомы мешают вам заниматься обычными делами?"
                }
                if (clarificationCount < 3 && nextQuestion != lastModelQuestion) {
                    indicationStatus = ""
                    clarification = nextQuestion
                    lastModelQuestion = nextQuestion
                    clarificationCount++
                    return@LaunchedEffect
                }
                indicationStatus = "По описанию срочность осталась неясной. Свяжитесь с врачом для оценки состояния."
                return@LaunchedEffect
            }
            "CONTINUE" -> indicationStatus = "Проверяю разделы показаний…"
            else -> {
                indicationStatus = "Не удалось оценить срочность. Если вас беспокоит состояние, обратитесь за медицинской помощью."
                return@LaunchedEffect
            }
        }
        val index = try {
            api.indicationsIndex()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            indicationStatus = "Индекс показаний недоступен. Проверьте подключение и версию сервера."
            return@LaunchedEffect
        }
        suspend fun matchSource(id: String): String? {
            try {
                val indications = index[id].orEmpty()
                if (indications.isEmpty()) return null
                if (matchesIndications(indicationQuery, indications.joinToString("\n") { it.text })) {
                    return indications.first().sourceUrl
                }

                // The answer endpoint retrieves and validates quotes. Accept evidence only
                // from this package's indications, even if another section ranked higher.
                val response = api.ask(id,
                    "Упоминается ли описанная жалоба в показаниях? " +
                        "Найди дословное подтверждение в разделе «Показания к применению». " +
                        "Описание жалобы: ${indicationQuery.take(1000)}")
                if (response.status == "ANSWERED" && response.quotes.isNotEmpty() &&
                    response.quotes.all { quote ->
                        quote.text.isNotBlank() && indications.any { entry ->
                            entry.passageId == quote.passageId && entry.sourceUrl == quote.sourceUrl &&
                                entry.text.contains(quote.text)
                        }
                    }) return response.quotes.first().sourceUrl
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            }
            return null
        }
        val cabinetIds = indicationCandidates.map { it.product.id }.toSet()
        for (id in cabinetIds) matchSource(id)?.let { matches[id] = it }
        if (matches.isEmpty()) {
            indicationStatus = "Проверяю инструкции в каталоге…"
            try {
                catalogueMatches = api.catalogue().filter { !it.sample && it.id !in cabinetIds }.mapNotNull { product ->
                    matchSource(product.id)?.let { product to it }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            }
        }
        indicationMatches = matches
        indicationStatus = when {
            failed && matches.isEmpty() && catalogueMatches.isEmpty() -> "Не удалось завершить поиск по инструкциям. Проверьте подключение к серверу."
            failed -> "Показаны совпадения из доступных инструкций. Поиск выполнен не по всем записям."
            catalogueMatches.isNotEmpty() -> "В аптечках совпадений нет. Ниже — препараты из каталога, в показаниях которых упоминаются эти симптомы."
            matches.isEmpty() -> "В инструкциях аптечки и каталога совпадений нет. Если симптомы сохраняются или усиливаются, обратитесь к врачу."
            else -> "Нашла упоминание в показаниях. Пригодность препарата уточните у врача или фармацевта."
        }
    }
    fun sendGeneral(text: String, followUp: Boolean = false) {
        val question = text.trim()
        if (question.isEmpty()) return
        if (followUp && clarification.isNotBlank() && generalAnswers.isNotEmpty()) {
            generalAnswers = ArrayList(generalAnswers.dropLast(1) + clarification)
        }
        if (!followUp) {
            clarificationCount = 0
            lastModelQuestion = ""
        }
        val context = if (followUp && generalContext.isNotBlank()) "$generalContext. $question" else question
        val cannotKeepFluids = reportsDifficultyKeepingFluids(clarification, question, followUp)
        generalContext = context
        indicationQuery = ""
        indicationMatches = emptyMap()
        catalogueMatches = emptyList()
        indicationStatus = ""
        clarification = ""
        clarificationInput = ""
        val answer = when {
            hasUrgentSymptom(context) -> "Вызовите скорую сейчас. В Казахстане можно позвонить по номеру 103 или 112."
            context.contains("если", ignoreCase = true) &&
                hasUrgentSymptom(context.substringAfterLast("если", "").trim()) ->
                "Если это происходит сейчас, вызовите скорую. В Казахстане можно позвонить по номеру 103 или 112."
            reportsSuspectedFracture(context) ->
                "Если подозреваете перелом, обратитесь за медицинской помощью как можно скорее. До осмотра не нагружайте повреждённую конечность."
            reportsSeverePain(context) ->
                "При такой сильной боли обратитесь за медицинской оценкой как можно скорее."
            cannotKeepFluids ->
                "Если не получается пить или удерживать жидкость, обратитесь за срочной медицинской помощью. Это может привести к обезвоживанию."
            else -> {
                clarification = if (followUp) "" else symptomClarification(question)
                if (clarification.isNotEmpty()) clarificationCount++
                clarification.ifEmpty {
                    if (!followUp && isCabinetInventoryQuestion(question)) {
                        val inventory = model.cabinetResults("", true)
                            .filter { it.place in availablePlaces }
                            .groupBy { it.place }
                        when {
                            availablePlaces.isEmpty() -> "Аптечки для этого вопроса не выбраны."
                            inventory.isEmpty() -> "В выбранных аптечках нет сохранённых лекарств."
                            else -> inventory.entries.joinToString("\n", prefix = "В доступных аптечках сохранены:\n") { (place, items) ->
                                "$place: " + items.map { "${it.product.name} ${it.product.strength}" }.distinct().joinToString(", ")
                            }
                        }
                    } else {
                        indicationQuery = context
                        "Учитываю ваше описание."
                    }
                }
            }
        }
        generalAnswers = ArrayList((generalAnswers + answer).takeLast(10))
        generalQuestions = ArrayList((generalQuestions + question).takeLast(10))
        generalQuestion = ""
    }
    var deleteItem by remember { mutableStateOf<SavedMedicine?>(null) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) model.identifyPhoto(uri)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success) model.cameraUri?.let(model::identifyPhoto)
    }
    fun takePhoto() {
        runCatching {
            val file = File.createTempFile("package-", ".jpg", context.cacheDir)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.photos", file)
            model.cameraUri = uri
            camera.launch(uri)
        }.onFailure { model.reportPhotoFailure() }
    }
    LaunchedEffect(model.page, model.server, model.demo, permissionRevision) {
        if (model.page == Page.MANUAL) model.loadProductForms()
    }
    BackHandler(model.page != Page.HOME || model.busy) {
        if (packageDetails != null) detailsId = null else model.back()
    }
    Scaffold(
        topBar = {
            Surface(color = MaterialTheme.colorScheme.surface) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(Modifier.size(36.dp), color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(11.dp)) {
                        Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Medication, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimary) }
                    }
                    Text("Medicine Box", Modifier.weight(1f).padding(start = 10.dp), fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    FilledTonalButton(onClick = model::toggleText, enabled = !model.busy,
                        shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(8.dp),
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.primary)) {
                        Text("Аа", modifier = Modifier.semantics { contentDescription = if (model.large) "Обычный размер текста" else "Увеличить текст" }, fontSize = 18.sp)
                    }
                    IconButton(onClick = { model.navigate(Page.SETTINGS) }, enabled = !model.busy) {
                        Icon(Icons.Outlined.Settings, "Настройки подключения")
                    }
                }
            }
        },
        bottomBar = {
            Column(Modifier.navigationBarsPadding().imePadding()) {
                if (model.page == Page.CHAT) {
                    QuestionComposer(
                        question = if (model.confirmed) model.question else generalQuestion,
                        onChange = { if (model.confirmed) model.question = it.take(2000) else generalQuestion = it.take(500) },
                        onSend = {
                            if (model.confirmed) model.ask()
                            else sendGeneral(generalQuestion, followUp = clarification.isNotBlank())
                        },
                        onSuggestion = if (model.confirmed) { text -> model.ask(text) } else null,
                        busy = model.busy,
                        cabinetContext = if (model.confirmed) null else when (availablePlaces.size) {
                            0 -> "Выбрать доступные аптечки"
                            1 -> "Аптечка: ${availablePlaces.single()}"
                            else -> "Аптечки: выбрано ${availablePlaces.size}"
                        },
                        onSelectCabinets = { pickReachablePlaces = true },
                    )
                }
                if (packageDetails == null) AppNavigation(model)
            }
        }
    ) { padding ->
        if (packageDetails != null) {
            CabinetDetailsScreen(packageDetails, Modifier.padding(padding),
                onBack = { detailsId = null },
                onEdit = { editingPackage = packageDetails; showPackage = true },
                onDelete = { deleteItem = packageDetails })
        } else {
        val listState = rememberLazyListState()
        LaunchedEffect(model.page) { listState.scrollToItem(0) }
        LaunchedEffect(model.page, model.confirmed, model.entries, generalQuestions, indicationMatches, catalogueMatches) {
            if (model.page == Page.CHAT && (model.entries.isNotEmpty() || generalQuestions.isNotEmpty())) {
                androidx.compose.runtime.withFrameNanos { }
                val lastIndex = listState.layoutInfo.totalItemsCount - 1
                if (lastIndex >= 0) listState.scrollToItem(lastIndex)
            }
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), state = listState,
            contentPadding = PaddingValues(22.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            if (model.busy) {
                item { Title("Подождите немного", model.progress) }
                item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                item { SecondaryAction("Отменить запрос", model::back) }
            } else {
                if (model.demo) item { Label("Демо · учебные данные, API не вызывается") }
                when (model.page) {
                    Page.HOME -> {
                        item { Title("Найти лекарство", "Добавьте фото упаковки.") }
                        item { PackageIllustration() }
                        item { ActionGroup {
                            PrimaryAction("Сфотографировать упаковку", ::takePhoto, Icons.Outlined.PhotoCamera)
                            SecondaryAction("Выбрать фото", { gallery.launch("image/*") }, Icons.Outlined.Image)
                            TextButton(onClick = { model.navigate(Page.MANUAL) }, modifier = Modifier.fillMaxWidth()) { Text("Найти по названию") }
                        } }
                    }
                    Page.MANUAL -> {
                        item { BackAction(model) }
                        item { Title("Данные с упаковки", if (model.manualFromChat) "Заполните по фото или введите название вручную." else "Введите название с упаковки.") }
                        if (model.manualFromChat) item { ActionGroup {
                            SecondaryAction("Заполнить по фото", { pickPhotoSource = true }, Icons.Outlined.PhotoCamera)
                        } }
                        item { Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Field("Название лекарства", model.fields.name) { model.editFields(model.fields.copy(name = it)) }
                            StrengthField(model.fields.strength) { model.editFields(model.fields.copy(strength = it)) }
                            ChoiceField(model.fields.form.ifBlank { "Выбрать форму выпуска" },
                                (listOf("Не указано") + model.productForms + listOf(model.fields.form).filter { it.isNotBlank() }).distinct()) {
                                model.editFields(model.fields.copy(form = if (it == "Не указано") "" else it))
                            }
                            Field("Производитель", model.fields.manufacturer) { model.editFields(model.fields.copy(manufacturer = it)) }
                        } }
                        item { PrimaryAction("Найти лекарство", model::searchFields, Icons.Outlined.Search, model.fields.name.isNotBlank()) }
                    }
                    Page.CANDIDATES -> {
                        val candidates = model.identification?.candidates.orEmpty()
                        item { BackAction(model) }
                        item { Title(if (candidates.isEmpty()) "Не нашли подходящий вариант" else "Какой вариант на вашей упаковке?",
                            if (candidates.isEmpty()) "Каталог пока небольшой. Проверьте данные или попробуйте другое фото."
                            else "Сверьте дозировку и производителя. Затем подтвердите упаковку.") }
                        candidates.forEach { candidate -> item(key = candidate.variantId) {
                            OutlinedCard(onClick = { model.choose(candidate) }, modifier = Modifier.fillMaxWidth(), colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(candidate.label, Modifier.weight(1f), fontSize = 18.sp)
                                    Icon(Icons.Outlined.ChevronRight, null)
                                }
                            }
                        } }
                        item { SecondaryAction("Исправить данные", { model.navigate(Page.MANUAL) }) }
                        item { SecondaryAction("Выбрать другое фото", { gallery.launch("image/*") }) }
                    }
                    Page.CONFIRM -> {
                        val product = model.product
                        item { BackAction(model) }
                        item { Title("Проверьте упаковку", "Название, дозировка и производитель должны совпадать.") }
                        item { PhotoPreview(model.photo) }
                        if (product != null) {
                            item { ProductDetails(product) }
                            if (product.sample) item { Label("Учебный образец. Медицинские ответы по нему недоступны.") }
                            item { ActionGroup {
                                if (model.manualFromChat) {
                                    PrimaryAction("Всё совпадает, продолжить", model::confirm, Icons.Outlined.Check)
                                } else {
                                    PrimaryAction("Сохранить в аптечку", { showPackage = true }, Icons.Outlined.BookmarkBorder)
                                }
                                SecondaryAction("Исправить данные", { model.navigate(Page.MANUAL) })
                                TextButton(onClick = { gallery.launch("image/*") }, modifier = Modifier.fillMaxWidth()) { Text("Выбрать другое фото") }
                            } }
                        }
                    }
                    Page.CHAT -> {
                        val product = model.product
                        if (!model.confirmed) {
                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Title("Чат", "")
                                    Text("Вопрос о лекарстве", style = MaterialTheme.typography.titleMedium)
                                    PrimaryAction("Выбрать из аптечки", {
                                        pickFromAvailablePlaces = false
                                        pickSaved = true
                                    }, Icons.Outlined.Inventory2)
                                    SecondaryAction("Найти лекарство", {
                                        attachedContext = ""
                                        model.startChatSearch()
                                    }, Icons.Outlined.Search)
                                }
                            }
                        }
                            generalQuestions.forEachIndexed { index, question ->
                                item {
                                    val answer = generalAnswers.getOrNull(index).orEmpty()
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Exchange(ChatEntry(question, MedicineAnswer("GENERAL",
                                            answer, emptyList())))
                                        if (!model.confirmed && index == generalQuestions.lastIndex && clarification.isNotEmpty()) {
                                            if (clarification != answer) Text(clarification)
                                            Field("Ваше уточнение", clarificationInput) { clarificationInput = it.take(500) }
                                            PrimaryAction("Ответить", { sendGeneral(clarificationInput, followUp = true) },
                                                enabled = clarificationInput.isNotBlank())
                                        }
                                    }
                                }
                            }
                            if (!model.confirmed && indicationQuery.isNotBlank()) item(key = "indication-results") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            indicationCandidates.filter { it.product.id in indicationMatches }
                                                .distinctBy { it.product.id }.forEach { saved ->
                                                    PrimaryAction(
                                                        "Как применяют: ${saved.product.name} ${saved.product.strength}",
                                                        {
                                                            attachedContext = generalContext
                                                            model.attachSavedToChat(saved)
                                                        },
                                                        Icons.Outlined.MenuBook,
                                                    )
                                                }
                                            indicationMatches.values.distinct().forEach { SourceLink(it) }
                                            catalogueMatches.forEach { (product, source) ->
                                                Text(product.label)
                                                SourceLink(source)
                                            }
                                    Label(indicationStatus)
                                }
                            }
                        if (product != null && model.confirmed) {
                            item {
                                Column {
                                    SelectedProduct(product)
                                    TextButton(onClick = {
                                        attachedContext = ""
                                        model.detachPackage()
                                    }) { Text("Сменить лекарство") }

                                }
                            }
                            item { ActionGroup {
                                if (product.sample && !model.demo) Label("Учебная запись. Для проверки ответа выберите лекарство с официальной инструкцией.")
                                else {
                                    if (!model.demo) LeafletOverview(
                                        model.server, product, attachedContext, model::openLeaflet,
                                    )
                                    SecondaryAction("Открыть полную инструкцию", model::openLeaflet, Icons.Outlined.MenuBook)
                                }
                            } }
                            model.entries.forEachIndexed { index, entry ->
                                item(key = "exchange-$index") { Exchange(entry) { model.openLeaflet(it) } }
                            }
                        }
                    }
                    Page.LEAFLET -> {
                        item { BackAction(model, "К вопросам") }
                        item { Title("Инструкция", model.product?.label.orEmpty()) }
                        model.leaflet?.let { leaflet ->
                            item { SourceLink(leaflet.sourceUrl) }
                            leaflet.sections.sortedBy { it.id != model.focusedPassage }.forEach { section ->
                                item(key = section.id) {
                                    EvidencePanel(section.title, section.text, initiallyExpanded = section.id == model.focusedPassage)
                                }
                            }
                        }
                    }
                    Page.CABINET -> {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ScreenHeading("Моя аптечка", Modifier.weight(1f))
                                    PlacePicker(model.places, model.selectedPlace, onSelect = {
                                    model.selectPlace(it)
                                    allPlaces = false
                                }, allPlaces = allPlaces, onAllPlaces = { allPlaces = true },
                                    onAddPlace = { addPlace = true }, compact = true)
                                }

                            }
                        }
                        val results = model.cabinetResults("", allPlaces)
                        if (results.isEmpty()) item {
                            Text("Здесь пока нет упаковок")
                        }
                        item { PrimaryAction("Добавить лекарство", model::startCabinetAdd) }
                        results.forEach { item -> item(key = item.entryId) {
                            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("${item.product.name} ${item.product.strength}", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                        Label(listOfNotNull(
                                            item.place.takeIf { allPlaces },
                                            item.expiry?.let { "До ${formatExpiry(it)}" } ?: "Срок не указан",
                                            "Учебная запись".takeIf { item.demo || item.product.sample }
                                        ).joinToString(", "))
                                    }
                                    TextButton(onClick = { detailsId = item.entryId },
                                        modifier = Modifier.heightIn(min = 48.dp)) { Text("Подробнее") }
                                }
                            }
                        } }
                    }
                    Page.ERROR -> {
                        item { BackAction(model, "Вернуться") }
                        item { Title(model.errorTitle, model.error) }
                        model.product?.let { item { SelectedProduct(it) } }
                        item { ActionGroup {
                            if (model.canRetry) PrimaryAction("Повторить", model::retryRequest, Icons.Outlined.Refresh)
                            if (model.confirmed) {
                                SecondaryAction("Открыть инструкцию", model::openLeaflet)
                            } else {
                                SecondaryAction("Ввести данные вручную", { model.navigate(Page.MANUAL) })
                                SecondaryAction("Выбрать другое фото", { gallery.launch("image/*") })
                            }
                            TextButton(onClick = { model.navigate(Page.SETTINGS) }) { Text("Настройки подключения") }
                        } }
                    }
                    Page.SETTINGS -> item { ConnectionSettings(model, permissionRevision) {
                        localNetworkPermission.launch(LocalServerAccess.PERMISSION)
                    } }
                }
                if (model.page != Page.CHAT) item { Disclaimer() }
            }
        }
        }
    }
    if (pickPhotoSource) {
        AlertDialog(
            onDismissRequest = { pickPhotoSource = false },
            title = { Text("Добавить фото лекарства") },
            text = {
                ActionGroup {
                    PrimaryAction("Сфотографировать", { pickPhotoSource = false; takePhoto() }, Icons.Outlined.PhotoCamera)
                    SecondaryAction("Выбрать из галереи", { pickPhotoSource = false; gallery.launch("image/*") }, Icons.Outlined.Image)
                }
            },
            confirmButton = { TextButton(onClick = { pickPhotoSource = false }) { Text("Отмена") } },
        )
    }
    if (pickReachablePlaces) {
        var selected by rememberSaveable { mutableStateOf(ArrayList(availablePlaces)) }
        AlertDialog(
            onDismissRequest = { pickReachablePlaces = false },
            title = { Text("До каких аптечек вы можете сейчас дойти?") },
            text = {
                Column {
                    Text("Отметьте все доступные места.")
                    Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                        model.places.forEach { place ->
                            val checked = place in selected
                            Row(
                                Modifier.fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .toggleable(checked, role = Role.Checkbox) { enabled ->
                                        selected = ArrayList(if (enabled) selected + place else selected - place)
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Checkbox(checked = checked, onCheckedChange = null)
                                Text(place)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = {
                reachablePlaces = selected
                pickReachablePlaces = false
            }) { Text("Готово") } },
            dismissButton = { TextButton(onClick = { pickReachablePlaces = false }) { Text("Отмена") } },
        )
    }
    if (pickSaved) {
        SavedPackagePicker(
            items = model.cabinetResults("", true).filter {
                !pickFromAvailablePlaces || it in indicationCandidates && it.product.id in indicationMatches
            },
            onDismiss = { pickSaved = false },
            onSelect = { item ->
                pickSaved = false
                attachedContext = if (pickFromAvailablePlaces) generalContext else ""
                model.attachSavedToChat(item)
            },
        )
    }
    if (showPackage) {
        PackageDialog(model.places, editingPackage?.place ?: model.selectedPlace, editingPackage?.expiry,
            editExpiryOnly = editingPackage != null,
            onDismiss = { showPackage = false; editingPackage = null },
            onSave = { place, expiry ->
                model.savePackage(place, expiry, editingPackage)
                showPackage = false
                editingPackage = null
                model.selectPlace(place)
                model.navigate(Page.CABINET)
            })
    }
    if (addPlace) {
        var name by rememberSaveable { mutableStateOf("") }
        var invalid by rememberSaveable { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { addPlace = false }, title = { Text("Добавить место") },
            text = {
                Column {
                    Field("Название места", name) { name = it; invalid = false }
                    if (invalid) Text("Введите новое название длиной до 40 символов.")
                }
            },
            confirmButton = { TextButton(onClick = { if (model.addPlace(name)) { addPlace = false; allPlaces = false } else invalid = true }) { Text("Добавить") } },
            dismissButton = { TextButton(onClick = { addPlace = false }) { Text("Отмена") } })
    }
    deleteItem?.let { item -> AlertDialog(onDismissRequest = { deleteItem = null }, title = { Text("Удалить упаковку?") },
        text = { Text(item.product.label) }, confirmButton = { TextButton(onClick = { model.removeSaved(item); deleteItem = null }) { Text("Удалить") } },
        dismissButton = { TextButton(onClick = { deleteItem = null }) { Text("Отмена") } }) }
}

internal fun reportsSeverePain(question: String): Boolean {
    val severePain = Regex("очень\\s+сильно\\s+болит|болит\\s+очень\\s+сильно|(?:очень сильная|невыносимая)\\s+боль|боль\\s+(?:очень сильная|невыносимая)")
    val text = question.lowercase()
    return severePain.findAll(text).any { match ->
        !Regex("(?:^|\\s)(?:не|нет|если)\\s*$")
            .containsMatchIn(text.substring(0, match.range.first))
    }
}

internal fun reportsSuspectedFracture(question: String): Boolean {
    val text = question.lowercase().replace('ё', 'е')
    val fracture = Regex("перелом\\p{L}*|слома(?:л(?:а|и)?|н\\p{L}*)|сломать")
    val negation = Regex("(?:^|\\s)(?:нет|без|не|исключили)\\s+(?:\\p{L}+\\s+){0,2}$")
    return fracture.findAll(text).any { match ->
        !negation.containsMatchIn(text.substring(0, match.range.first)) &&
            !Regex("^\\s+(?:нет|не подтвердился|исключен)").containsMatchIn(text.substring(match.range.last + 1))
    }
}

internal fun matchesIndications(question: String, indications: String): Boolean {
    val normalizedQuestion = question.lowercase().replace('ё', 'е')
    val normalizedIndications = indications.lowercase().replace('ё', 'е')
    val complaintTerms = listOf(
        "головн\\p{L}*(?:(?:,\\s*|\\s+и\\s+)зубн\\p{L}*)?\\s+бол\\p{L}*|болит голов\\p{L}*|давит в висках",
        "зубн\\p{L}* бол\\p{L}*|болит зуб\\p{L}*",
        "диаре\\p{L}*|понос",
        "бол\\p{L}* в живот\\p{L}*|болит живот",
        "лихорад\\p{L}*|повышенн\\p{L}* температур\\p{L}*",
        "тошнот\\p{L}*|тошнит",
        "каш(?:ель|л\\p{L}*)",
        "бол\\p{L}* в горл\\p{L}*|болит горло",
    ).map { Regex("(?<![\\p{L}\\p{N}])(?:$it)(?![\\p{L}\\p{N}])") }
    // Require every recognized complaint and avoid treating a mention of absence as a match.
    if (Regex("(?<![\\p{L}\\p{N}])(?:нет|без|не|если)(?![\\p{L}\\p{N}])").containsMatchIn(normalizedQuestion)) return false
    val requested = complaintTerms.filter { it.containsMatchIn(normalizedQuestion) }
    return requested.isNotEmpty() && requested.all { it.containsMatchIn(normalizedIndications) }
}

internal fun isCabinetInventoryQuestion(question: String): Boolean =
    Regex("(?iu)^какие\\s+(?:лекарства|препараты)\\s+(?:у меня\\s+)?есть\\s+(?:дома|в\\s+(?:моей\\s+)?аптечке)[?!.\\s]*$")
        .matches(question.trim())

private const val FLUID_QUESTION = "Как давно это началось? Получается ли пить и удерживать жидкость?"

internal fun reportsDifficultyKeepingFluids(prompt: String, answer: String, followUp: Boolean): Boolean {
    val text = answer.lowercase().replace('ё', 'е')
    val explicit = Regex("(?:не могу|не получается|не удается)\\s+(?:даже\\s+)?(?:пить|удерживать жидкость)")
    val shortReply = Regex("(?:^|[,;.]\\s*)(?:нет|не могу|не получается|не удается)[.!?\\s]*$")
    return explicit.containsMatchIn(text) ||
        (followUp && prompt == FLUID_QUESTION && shortReply.containsMatchIn(text))
}

internal fun symptomClarification(question: String): String {
    val text = question.lowercase()
    if (Regex("постепенн.{0,30}(как обычно|как раньше)|(как обычно|как раньше).{0,30}постепенн").containsMatchIn(text)) return ""
    return when {
        Regex("головн.{0,8} бол|болит голов|голов[ауе] болит|мигрен|давит в висках").containsMatchIn(text) ->
            "Подскажите, боль началась внезапно и сразу стала сильной или нарастала постепенно? Она похожа на ту, что у вас уже бывала?"
        Regex("груд[ьиуе]|за грудин").containsMatchIn(text) ->
            "Есть ли вместе с болью одышка или холодный пот? Отдаёт ли боль в руку, шею или челюсть?"
        Regex("живот").containsMatchIn(text) ->
            "Где именно болит живот? Боль началась резко или постепенно?"
        Regex("поясниц|болит спин|боль в спин").containsMatchIn(text) ->
            "Есть ли слабость в ногах, онемение в области промежности или новые проблемы с мочеиспусканием?"
        Regex("зуб").containsMatchIn(text) ->
            "Есть ли отёк лица или челюсти? Трудно ли глотать?"
        Regex("тошн|рвот|вырвало|диаре|понос").containsMatchIn(text) ->
            FLUID_QUESTION
        Regex("сыпь|сыпало|зуд|от[её]к").containsMatchIn(text) ->
            "Есть ли отёк губ, языка или горла? Трудно ли дышать?"
        Regex("кашел|кашля|кашл|горло|температур|лихорад").containsMatchIn(text) ->
            "Какая температура и как давно появились симптомы? Трудно ли дышать в покое?"
        else -> ""
    }
}

internal fun hasUrgentSymptom(question: String): Boolean {
    val text = question.lowercase().replace('ё', 'е')
    if (hasReportedMouthOrThroatBleeding(text)) return true
    return Regex(
        "внезапно (возникла |началась )?(очень |резко )?сильная (головная боль|боль в животе)" +
            "|рвота с кровью|рвет кровью|отек(ли)? (губ|язык|горл)" +
            "|не могу дышать|задыхаюсь|боль в груди.{0,30}(и одышка|с одышкой|и холодный пот)" +
            "|болит грудь.{0,30}(и трудно дышать|и одышка)" +
            "|голов[ауы].{0,30}(резко|внезапно).{0,20}(сильн|очень болит)" +
            "|внезапно.{0,16}(сильно заболела голова|сильно заболел живот)" +
            "|(опухли|распухли) губы|(опух|распух) язык" +
            "|голов[ауы].{0,20}(заболела )?как удар.{0,35}(невыносим|сильн)" +
            "|(болит грудь|боль в груди).{0,35}не хватает воздуха" +
            "|(поясниц|спин).{0,45}онемел.{0,12}промежност.{0,45}(мочеиспуск|мочев)"
    ).findAll(text).any { match ->
        val preceding = text.substring((match.range.first - 24).coerceAtLeast(0), match.range.first)
        !Regex("(?:^|[\\s,])(нет|без|не было|не|если)\\s*$").containsMatchIn(preceding)
    }
}

private fun hasReportedMouthOrThroatBleeding(text: String): Boolean {
    val bleeding = Regex("(?<![\\p{L}\\p{N}])(?:кровь|крови|кровью|кровоточ\\p{L}*|кровотечен\\p{L}*)(?![\\p{L}\\p{N}])")
    val location = Regex("(?<![\\p{L}\\p{N}])(?:горл\\p{L}*|рот|рта|рту|полост\\p{L}* рта)(?![\\p{L}\\p{N}])")
    val negation = Regex("(?<![\\p{L}\\p{N}])(?:нет|без|если|не)(?![\\p{L}\\p{N}])")
    return text.split(Regex("[.!?;\\n]|(?<![\\p{L}\\p{N}])(?:но|однако|зато)(?![\\p{L}\\p{N}])")).any { clause ->
        location.containsMatchIn(clause) && bleeding.findAll(clause).any { sign ->
            val before = clause.substring(0, sign.range.first)
            val after = clause.substring(sign.range.last + 1).trimStart()
            !negation.containsMatchIn(before) &&
                !Regex("^(?:(?:из\\s+горл\\p{L}*|изо?\\s+рта)\\s+)?(?:нет|не идет|не течет)(?![\\p{L}\\p{N}])").containsMatchIn(after)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun PlacePicker(
    places: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    allPlaces: Boolean = false,
    onAllPlaces: (() -> Unit)? = null,
    onAddPlace: (() -> Unit)? = null,
    compact: Boolean = false,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = (if (compact) Modifier.widthIn(max = 150.dp) else Modifier.fillMaxWidth()).heightIn(min = 48.dp),
        ) {
            Text(if (allPlaces) "Все аптечки" else selected, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ExpandMore, contentDescription = null)
        }
        if (expanded) ModalBottomSheet(onDismissRequest = { expanded = false }) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp)
                .heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
            Text("Выбрать аптечку", Modifier.padding(12.dp), style = MaterialTheme.typography.titleLarge)
            places.forEach { place ->
                DropdownMenuItem(
                    text = { Text(place) },
                    onClick = { expanded = false; onSelect(place) },
                    trailingIcon = if (!allPlaces && place == selected) {
                        { Icon(Icons.Outlined.Check, contentDescription = "Выбрано") }
                    } else null,
                )
            }
            if (onAllPlaces != null) {
                DropdownMenuItem(text = { Text("Все аптечки") }, onClick = { expanded = false; onAllPlaces() },
                    trailingIcon = if (allPlaces) {
                        { Icon(Icons.Outlined.Check, contentDescription = "Выбрано") }
                    } else null)
            }
            if (onAddPlace != null) {
                HorizontalDivider()
                DropdownMenuItem(text = { Text("Добавить место") }, onClick = { expanded = false; onAddPlace() })
            }
        }
        }
    }
}

@Composable
private fun CabinetDetailsScreen(
    item: SavedMedicine,
    modifier: Modifier,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .navigationBarsPadding().padding(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.ArrowBack, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("К аптечке", fontSize = 16.sp)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(item.product.name, style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
            Text(listOf(item.product.strength, formLabel(item.product.form)).filter { it.isNotBlank() }.joinToString(", "),
                fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.primaryContainer) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text("Срок годности", fontSize = 16.sp)
                Text(item.expiry?.let(::formatExpiry) ?: "Не указан", fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Text("Изменить срок", fontSize = 16.sp)
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for ((label, value) in listOf("Место хранения" to item.place, "Производитель" to item.product.manufacturer.ifBlank { "Не указан" })) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(label, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value, fontSize = 16.sp)
                }
                HorizontalDivider()
            }
        }
        TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
            Text("Удалить из аптечки", fontSize = 16.sp)
        }
    }
}

private val expiryFormat = java.time.format.DateTimeFormatter.ofPattern("dd-MM-uuuu")
    .withResolverStyle(java.time.format.ResolverStyle.STRICT)

private fun formatExpiry(iso: String): String =
    runCatching { java.time.LocalDate.parse(iso).format(expiryFormat) }.getOrDefault(iso)

private val expiryMask = androidx.compose.ui.text.input.VisualTransformation { input ->
    val raw = input.text
    val shown = raw.take(2) + (if (raw.length > 2) "-" + raw.drop(2).take(2) else "") +
        (if (raw.length > 4) "-" + raw.drop(4) else "")
    androidx.compose.ui.text.input.TransformedText(androidx.compose.ui.text.AnnotatedString(shown),
        object : androidx.compose.ui.text.input.OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                offset + (if (offset >= 2 && raw.length > 2) 1 else 0) + (if (offset >= 4 && raw.length > 4) 1 else 0)
            override fun transformedToOriginal(offset: Int): Int =
                offset - (if (offset > 2) 1 else 0) - (if (offset > 5) 1 else 0)
        })
}

@Composable private fun PackageDialog(
    places: List<String>, defaultPlace: String, defaultExpiry: String?, editExpiryOnly: Boolean, onDismiss: () -> Unit,
    onSave: (String, java.time.LocalDate?) -> Unit,
) {
    var place by rememberSaveable { mutableStateOf(defaultPlace) }
    var expiry by rememberSaveable { mutableStateOf(defaultExpiry?.let(::formatExpiry).orEmpty().filter { it in '0'..'9' }) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(if (editExpiryOnly) "Срок годности" else "Данные упаковки") },
        text = {
            Column {
                if (!editExpiryOnly) PlacePicker(places, place, onSelect = { place = it })
                OutlinedTextField(expiry, { expiry = it.filter { digit -> digit in '0'..'9' }.take(8); invalid = false },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    label = { Text("Годен до") }, placeholder = { Text("ДД-ММ-ГГГГ") },
                    visualTransformation = expiryMask, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                if (invalid) Text("Введите дату полностью, например 31-05-2027.")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val value = expiry.trim()
                val date = runCatching { java.time.LocalDate.parse(value.chunked(2).let { it.take(2).joinToString("-") + "-" + it.drop(2).joinToString("") }, expiryFormat) }.getOrNull()
                if (value.isNotEmpty() && date == null) invalid = true else onSave(place, date)
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } })
}

@Composable private fun Title(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScreenHeading(title)
        if (subtitle.isNotBlank()) Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 17.sp)
    }
}
@Composable private fun ScreenHeading(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, fontSize = 29.sp, lineHeight = 35.sp, fontWeight = FontWeight.SemiBold)
}
@Composable private fun Label(text: String) { Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp) }
@Composable private fun BackAction(model: MedicineViewModel, label: String = "На главную") {
    TextButton(onClick = model::back) { Icon(Icons.Outlined.ArrowBack, null); Spacer(Modifier.width(8.dp)); Text(label) }
}
@Composable private fun ActionGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}
@Composable private fun PrimaryAction(text: String, onClick: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null, enabled: Boolean = true) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled, shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(16.dp),
        colors = ButtonDefaults.buttonColors(disabledContainerColor = MaterialTheme.colorScheme.primaryContainer,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant)) {
        icon?.let { Icon(it, null); Spacer(Modifier.width(10.dp)) }; Text(text, fontSize = 17.sp)
    }
}
@Composable private fun SecondaryAction(text: String, onClick: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null, enabled: Boolean = true) {
    OutlinedButton(onClick, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled,
        shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContainerColor = MaterialTheme.colorScheme.surface,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant)) {
        Text(text, Modifier.weight(1f), fontSize = 17.sp); icon?.let { Spacer(Modifier.width(10.dp)); Icon(it, null) }
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun SavedPackagePicker(
    items: List<SavedMedicine>,
    onDismiss: () -> Unit,
    onSelect: (SavedMedicine) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 16.dp)) {
            Text("Выбрать лекарство", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(12.dp))
            if (items.isEmpty()) Text("В аптечках пока нет лекарств.")
            Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState())) {
                items.forEach { item ->
                    TextButton(onClick = { onSelect(item) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                        Column(Modifier.fillMaxWidth()) {
                            Text("${item.product.name} ${item.product.strength}", fontSize = 17.sp)
                            Label(listOfNotNull(item.place, item.expiry?.let { "до ${formatExpiry(it)}" }).joinToString(", "))
                        }
                    }
                    HorizontalDivider()
                }
            }
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        }
    }
}

private fun formLabel(value: String): String = when (value) {
    "таблетки, покрытые пленочной оболочкой" -> "Таблетки (в оболочке)"
    "таблетки" -> "Таблетки"
    "суспензия для приема внутрь" -> "Суспензия (для приёма внутрь)"
    else -> value
}

@Composable private fun ChoiceField(label: String, options: List<String>, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = RoundedCornerShape(12.dp)) {
            Text(formLabel(label), Modifier.weight(1f), fontSize = 16.sp)
            Icon(Icons.Outlined.ExpandMore, null)
        }
        DropdownMenu(expanded, { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(formLabel(option)) }, onClick = { expanded = false; onSelect(option) })
            }
        }
    }
}

@Composable private fun StrengthField(value: String, onChange: (String) -> Unit) {
    val units = listOf("мг", "мкг", "г", "мл", "%", "МЕ", "мг/мл", "мг/5 мл")
    val suffix = units.firstOrNull { value.endsWith(" " + it, ignoreCase = true) }
    var preferred by rememberSaveable { mutableStateOf("мг") }
    val unit = suffix ?: preferred
    val amount = if (suffix == null) value else value.dropLast(suffix.length + 1)
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text("Дозировка", fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(amount, { input ->
                onChange(if (input.isBlank() || input.any { it.isLetter() }) input else "$input $unit")
            }, modifier = Modifier.weight(1f).heightIn(min = 56.dp).semantics { contentDescription = "Дозировка" },
                singleLine = true, colors = inputColors(), shape = RoundedCornerShape(12.dp))
            Box(Modifier.widthIn(min = 88.dp, max = 125.dp)) {
                ChoiceField(unit, units) { selected ->
                    preferred = selected
                    if (amount.isNotBlank() && amount.none { it.isLetter() }) onChange("$amount $selected")
                }
            }
        }
    }
}

@Composable private fun Field(label: String, text: String, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        OutlinedTextField(text, onChange, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics { contentDescription = label },
            colors = inputColors(), shape = RoundedCornerShape(12.dp), maxLines = 3)
    }
}
@Composable private fun Step(number: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primaryContainer) { Text(number.toString(), Modifier.padding(horizontal = 11.dp, vertical = 5.dp)) }
        Text(text, Modifier.padding(start = 12.dp), fontSize = 16.sp)
    }
}
@Composable private fun PackageIllustration() {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.padding(22.dp).heightIn(min = 84.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Surface(Modifier.width(108.dp).heightIn(min = 78.dp), color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(8.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Row {
                    Box(Modifier.width(8.dp).height(78.dp).background(MaterialTheme.colorScheme.primary))
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("УПАКОВКА", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Box(Modifier.width(48.dp).height(4.dp).background(MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(2.dp)))
                        Box(Modifier.width(38.dp).height(4.dp).background(MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(2.dp)))
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.QrCodeScanner, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
                Text("Название и дозировка", color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 13.sp)
            }
        }
    }
}
@Composable private fun PhotoPreview(uri: Uri?) {
    if (uri == null) return
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                val options = BitmapFactory.Options()
                while (maxOf(bounds.outWidth, bounds.outHeight) / options.inSampleSize > 1200) options.inSampleSize *= 2
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }?.asImageBitmap()
            }.getOrNull()
        }
    }
    bitmap?.let { Surface(shape = RoundedCornerShape(16.dp)) { Image(it, "Ваше фото упаковки", Modifier.fillMaxWidth().heightIn(max = 180.dp), contentScale = ContentScale.Fit) } }
}
@Composable private fun ProductDetails(product: MedicineProduct) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(product.name, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            listOf("Дозировка" to product.strength, "Форма выпуска" to product.form, "Производитель" to product.manufacturer).forEach { (title, text) ->
                Column { Label(title); Text(text.ifBlank { "Не указан — сверьте с упаковкой" }, fontSize = 18.sp, fontWeight = FontWeight.Medium) }
            }
        }
    }
}
@Composable private fun SelectedProduct(product: MedicineProduct) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.CheckCircleOutline, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(start = 12.dp)) { Text(product.name, fontWeight = FontWeight.SemiBold); Label("${product.strength} · ${product.form}") }
        }
    }
}
@Composable private fun QuestionComposer(
    question: String,
    onChange: (String) -> Unit,
    onSend: () -> Unit,
    onSuggestion: ((String) -> Unit)?,
    busy: Boolean,
    cabinetContext: String?,
    onSelectCabinets: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (onSuggestion != null) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf("Для чего применяется?", "Противопоказания", "Побочные действия", "Как хранить?").forEach { suggestion ->
                        SuggestionChip(
                            onClick = { onSuggestion(suggestion) },
                            label = { Text(suggestion, fontSize = 16.sp) },
                            enabled = !busy,
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
            }
            if (cabinetContext != null) {
                TextButton(onClick = onSelectCabinets, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.Inventory2, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(cabinetContext, fontSize = 16.sp)
                    Icon(Icons.Outlined.ExpandMore, null)
                }
            }
            OutlinedTextField(
                value = question,
                onValueChange = onChange,
                label = { Text(if (cabinetContext == null) "Вопрос по инструкции" else "Общий вопрос о симптомах", fontSize = 16.sp) },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp),
                modifier = Modifier.fillMaxWidth(),
                colors = inputColors(),
                shape = RoundedCornerShape(12.dp),
                maxLines = 3,
                enabled = !busy,
            )
            PrimaryAction("Отправить вопрос", onSend, Icons.Outlined.ArrowUpward, question.isNotBlank() && !busy)
        }
    }
}
@Composable private fun Exchange(entry: ChatEntry, onPassage: ((String) -> Unit)? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Surface(Modifier.align(Alignment.End).fillMaxWidth(.9f), color = MaterialTheme.colorScheme.primaryContainer,
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 4.dp)) {
            Text(entry.question, Modifier.padding(16.dp), fontSize = 18.sp)
        }
        val title = when (entry.response.status) {
            "ANSWERED" -> "По инструкции к этой упаковке"
            "CLARIFY" -> "Уточните вопрос"
            "REFER_TO_PHARMACIST" -> "Нужна консультация специалиста"
            else -> "Недостаточно сведений в инструкции"
        }
        if (entry.response.status != "GENERAL") {
            Text(title, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(entry.response.answer, fontSize = 18.sp, lineHeight = 27.sp)
        entry.response.quotes.distinctBy { it.passageId to it.section }.forEach { evidence ->
            if (evidence.passageId.isNotEmpty() && onPassage != null) {
                TextButton(onClick = { onPassage(evidence.passageId) }) {
                    Text("Раздел: ${evidence.section}")
                }
            } else {
                SourceLink(evidence.sourceUrl)
            }
        }
        HorizontalDivider()
    }
}
@Composable private fun LeafletOverview(
    server: String, product: MedicineProduct, question: String, onSection: (String) -> Unit,
) {
    val productId = product.id
    var leaflet by remember(server, productId) { mutableStateOf<MedicineLeaflet?>(null) }
    var failed by remember(server, productId) { mutableStateOf(false) }
    var attempt by remember(server, productId) { mutableIntStateOf(0) }
    var ageGroup by remember(server, productId) { mutableStateOf("") }
    var pregnancy by remember(server, productId) { mutableStateOf("") }
    var showSummary by remember(server, productId) { mutableStateOf(false) }
    LaunchedEffect(server, productId, attempt) {
        failed = false
        try {
            leaflet = MedboxApi(server).leaflet(productId)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    val document = leaflet
    when {
        failed -> {
            Label("Не удалось загрузить сведения из инструкции.")
            TextButton(onClick = { attempt++ }) { Text("Повторить загрузку") }
        }
        document == null -> Label("Загружаем сведения из инструкции…")
        else -> {
            fun section(title: String) = document.sections.firstOrNull {
                it.title.trim().equals(title, ignoreCase = true) && it.text.isNotBlank()
            }
            val restrictions = section("Противопоказания")?.text.orEmpty()
            val knownProduct = productId == "analgin-500-tab-bzmp"
            val topic = question.lowercase()
            val titles = when {
                Regex("хран|срок годност").containsMatchIn(topic) -> listOf("Условия хранения", "Срок хранения")
                Regex("совмест|взаимодейств").containsMatchIn(topic) -> listOf("Лекарственные взаимодействия")
                Regex("побоч").containsMatchIn(topic) -> listOf("Побочные действия")
                else -> listOf("Показания к применению", "Противопоказания", "Способ применения и дозы")
            }
            val aboutUse = "Способ применения и дозы" in titles
            val ageLimit = Regex("(?iu)(?:детский возраст|дети в возрасте|детям в возрасте)\\s+до\\s+(\\d{1,2})\\s+лет")
                .findAll(restrictions).map { it.groupValues[1].toInt() }.distinct().toList().singleOrNull()
            val askAge = aboutUse && ageLimit != null
            val askPregnancy = aboutUse && Regex("(?iu)беременн|лактаци|грудн.{0,8} вскармлив")
                .containsMatchIn(restrictions)
            val needsAnswers = askAge || askPregnancy
            if (needsAnswers && !showSummary) {
                if (askAge) {
                    Text("Сколько лет человеку, для которого вы спрашиваете?")
                    ChoiceField(ageGroup.ifEmpty { "Выбрать возраст" },
                        listOf("Младше $ageLimit лет", "$ageLimit лет", "${ageLimit!! + 1} лет и старше", "Не указывать")) { ageGroup = it }
                }
                if (askPregnancy) {
                    Text("Актуальны ли беременность или грудное вскармливание?")
                    ChoiceField(pregnancy.ifEmpty { "Выбрать ответ" },
                        listOf("Беременность", "Грудное вскармливание", "Не актуально", "Не указывать")) { pregnancy = it }
                }
                PrimaryAction("Показать сведения", { showSummary = true },
                    enabled = (!askAge || ageGroup.isNotBlank()) && (!askPregnancy || pregnancy.isNotBlank()))
            } else {
                val indications = section("Показания к применению")?.text.orEmpty()
                val summary = buildList {
                    if (knownProduct && aboutUse) {
                        if (askPregnancy && pregnancy in listOf("Беременность", "Грудное вскармливание")) {
                            add("Анальгин противопоказан при беременности и грудном вскармливании. Обсудите с врачом, что можно использовать в вашем случае.")
                        } else if (askAge && ageGroup == "Младше 15 лет") {
                            add("Анальгин противопоказан детям младше 15 лет. Подходящий вариант обсудите с врачом.")
                        } else if (askAge && ageGroup == "15 лет") {
                            add("Схема приёма в доступной инструкции указана для тех, кто старше 15 лет. Для возраста ровно 15 лет уточните применение у врача или фармацевта.")
                        } else {
                            if (indications.contains("головная, зубная боль", ignoreCase = true)) {
                                add("Головная и зубная боль входят в показания к применению Анальгина.")
                            }
                            if (ageGroup == "16 лет и старше" && pregnancy == "Не актуально") {
                                val directions = section("Способ применения и дозы")?.text.orEmpty()
                                val scheme = directions.lineSequence()
                                    .firstOrNull { it.startsWith("Взрослым и детям старше 15 лет назначают") }
                                    ?.substringBefore(". Максимальные дозы")
                                    ?.takeIf { it.endsWith("в день") }
                                val administration = "Таблетки принимают после еды и запивают водой."
                                    .takeIf { directions.contains(
                                        "Препарат принимают внутрь, после приема пищи. Таблетки следует запивать достаточным количеством воды.",
                                    ) }
                                val paragraph = listOfNotNull(scheme?.let { "$it." }, administration)
                                if (paragraph.isNotEmpty()) add(paragraph.joinToString(" "))
                                if (section("Особые указания")?.text?.contains(
                                        "Необходима немедленная отмена препарата и консультация врача.",
                                    ) == true) {
                                    add("Если на фоне приёма поднялась температура или появилось воспаление во рту или горле, прекратите приём и срочно обратитесь к врачу.")
                                }
                            }
                        }
                    }
                    if (!knownProduct || !aboutUse) {
                        if ("Условия хранения" in titles) {
                            titles.mapNotNull(::section).filter { it.text.length <= 240 }.forEach {
                                add("${it.title}: ${it.text.trim()}")
                            }
                        }
                        if (askAge && ageGroup == "Младше $ageLimit лет") {
                            add("В противопоказаниях указан возраст младше $ageLimit лет. Подходящий вариант обсудите с врачом.")
                        }
                        if (askPregnancy && pregnancy in listOf("Беременность", "Грудное вскармливание")) {
                            add("В противопоказаниях есть сведения о беременности или грудном вскармливании. Проверьте этот раздел с врачом или фармацевтом.")
                        }
                    }
                }
                Text(
                    summary.joinToString("\n\n").ifEmpty {
                        "Вот разделы инструкции, которые относятся к вашему вопросу."
                    },
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (!knownProduct || !aboutUse) {
                    titles.mapNotNull(::section).forEach { relevant ->
                        TextButton(onClick = { onSection(relevant.id) }) { Text(relevant.title) }
                    }
                    if (titles.none { section(it) != null }) Label("В доступной инструкции подходящий раздел не найден.")
                }
                Label("Это справка по инструкции. Подходит ли вам препарат, уточните у врача или фармацевта.")
                if (needsAnswers) TextButton(onClick = { showSummary = false }) { Text("Изменить ответы") }
            }
        }
    }
}

@Composable private fun EvidencePanel(title: String, text: String, sourceUrl: String = "", initiallyExpanded: Boolean = false) {
    var expanded by remember(text, initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(10.dp)) {
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
                Text(title, Modifier.weight(1f), fontSize = 17.sp)
                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (expanded) "Свернуть" else "Развернуть")
            }
            if (expanded) { Text(text, Modifier.padding(8.dp), fontSize = 18.sp, lineHeight = 27.sp); SourceLink(sourceUrl) }
        }
    }
}

@Composable private fun inputColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
    disabledContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
    focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant
)

@Composable private fun Disclaimer() {
    Text("Помогает читать инструкцию.\nНе заменяет консультацию врача.", fontSize = 13.sp,
        lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable private fun AppNavigation(model: MedicineViewModel) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(Triple("Поиск", Page.HOME, Icons.Outlined.Search),
                    Triple("Аптечка", Page.CABINET, Icons.Outlined.Inventory2),
                    Triple("Чат", Page.CHAT, Icons.Outlined.ChatBubbleOutline)).forEach { (text, page, icon) ->
                    val active = page == when (model.page) {
                        Page.CABINET -> Page.CABINET
                        Page.CHAT, Page.LEAFLET -> Page.CHAT
                        else -> when {
                            model.addingToCabinet -> Page.CABINET
                            model.manualFromChat && model.page != Page.HOME -> Page.CHAT
                            else -> Page.HOME
                        }
                    }
                    TextButton(onClick = { model.navigate(page) }, enabled = !model.busy,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 56.dp).semantics { selected = active }, shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.textButtonColors(
                            containerColor = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            contentColor = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(icon, null, Modifier.size(22.dp)); Text(text, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}
@Composable private fun SourceLink(url: String) {
    val context = LocalContext.current
    val source = runCatching { URI(url) }.getOrNull()
    var failed by remember { mutableStateOf(false) }
    if (source?.scheme == "https" && !source.host.isNullOrBlank() && source.userInfo == null) {
        TextButton(onClick = { failed = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.isFailure }) {
            Text("Открыть источник инструкции"); Spacer(Modifier.width(8.dp)); Icon(Icons.Outlined.OpenInNew, null)
        }
    }
    if (failed) Text("Не удалось открыть браузер.", color = MaterialTheme.colorScheme.error)
}
@Composable private fun ConnectionSettings(model: MedicineViewModel, permissionRevision: Int, requestLocalAccess: () -> Unit) {
    val context = LocalContext.current
    var url by remember(model.server) { mutableStateOf(model.server) }
    var demo by remember(model.demo) { mutableStateOf(model.demo) }
    var invalid by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        BackAction(model)
        Title("Подключение", "Настройки для разработки. Ключ модели хранится только на сервере.")
        Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(demo, { demo = it }); Text("Учебный деморежим") }
        Field("Адрес сервера", url) { url = it; invalid = false }
        Label("Эмулятор: http://10.0.2.2:8080. На телефоне нужен адрес компьютера в общей сети.")
        val missingLocalAccess = remember(url, permissionRevision) { LocalServerAccess.missing(context, url) }
        if (missingLocalAccess) {
            Text("Android требует разрешение для подключения к серверу на вашем компьютере.")
            SecondaryAction("Разрешить доступ к локальной сети", requestLocalAccess)
        }
        if (invalid) Text("Проверьте адрес: http:// или https:// и имя сервера.", color = MaterialTheme.colorScheme.error)
        PrimaryAction("Сохранить подключение", { runCatching { model.configure(url, demo) }.onFailure { invalid = true } })
        SecondaryAction("Проверить сохранённый сервер", model::checkConnection)
        if (model.connectionStatus.isNotBlank()) Text(model.connectionStatus)
    }
}
