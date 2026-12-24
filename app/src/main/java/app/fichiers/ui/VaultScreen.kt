package app.fichiers.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import app.fichiers.FichiersApp
import app.fichiers.Opener
import app.fichiers.data.Fs
import app.fichiers.data.Kind
import app.fichiers.data.Volumes
import app.fichiers.service.Message
import app.fichiers.service.Operations
import app.fichiers.vault.Vault
import app.fichiers.vault.VaultItem
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import javax.crypto.Cipher

private fun canUseBiometric(context: android.content.Context) =
    BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

/** Demande l'empreinte pour valider [cipher] ; [onOk] reçoit le chiffreur authentifié. */
private fun askBiometric(activity: FragmentActivity, title: String, cipher: Cipher, onOk: (Cipher) -> Unit) {
    val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
            result.cryptoObject?.cipher?.let(onOk)
        }
    })
    prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setNegativeButtonText("Utiliser le code")
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG).build(), BiometricPrompt.CryptoObject(cipher))
}

@Composable
fun VaultScreen(vm: MainViewModel) {
    val app = LocalContext.current.applicationContext as FichiersApp
    val state by app.vault.state.collectAsState()
    // Contenu privé : ni capture d'écran, ni aperçu dans les applis récentes
    val window = (LocalContext.current as? android.app.Activity)?.window
    val open = state is Vault.State.Unlocked
    androidx.compose.runtime.DisposableEffect(open) {
        if (open) window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) }
    }
    when (val s = state) {
        Vault.State.NotSetUp -> VaultIntro(app.vault)
        Vault.State.Locked -> VaultLocked(app.vault)
        is Vault.State.Unlocked -> VaultContent(vm, app.vault, s.items)
    }
}

@Composable
private fun VaultIntro(vault: Vault) {
    val c = MaterialTheme.colorScheme
    var creating by remember { mutableStateOf(false) }
    if (creating) { PinSetup(vault) { creating = false }; return }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(88.dp).clip(CircleShape).background(c.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Shield, null, tint = c.onPrimaryContainer, modifier = Modifier.size(44.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text("Coffre-fort", fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = c.onSurface)
        Spacer(Modifier.height(12.dp))
        listOf(
            "Tes fichiers sensibles, chiffrés (AES-256), protégés par un code et ton empreinte.",
            "Invisibles des autres applis, des galeries et des sauvegardes.",
            "Attention : sans le code, impossible de les récupérer. Et désinstaller Fichiers efface le coffre.",
        ).forEach { Text("• $it", fontSize = 15.sp, color = c.onSurfaceVariant, modifier = Modifier.padding(vertical = 4.dp)) }
        Spacer(Modifier.height(24.dp))
        Button(onClick = { creating = true }) { Text("Créer le coffre") }
    }
}

/** Choix du code (deux fois), puis proposition d'empreinte. */
@Composable
private fun PinSetup(vault: Vault, onCancel: () -> Unit) {
    val scope = rememberCoroutineScope()
    var first by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    BackHandler { onCancel() }
    PinPad(
        title = if (first == null) "Choisis un code (4 à 12 chiffres)" else "Confirme le code",
        error = error, busy = busy, minLength = 4,
        onSubmit = { pin ->
            if (first == null) { first = pin; error = null }
            else if (pin != first) { first = null; error = "Les deux codes sont différents. Recommence." }
            else { busy = true; scope.launch { vault.create(pin); busy = false } }
        },
        onCancel = onCancel,
    )
}

@Composable
private fun VaultLocked(vault: Vault) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var wait by remember { mutableStateOf(vault.waitMs()) }
    var forgot by remember { mutableStateOf(false) }
    fun bio() {
        val cipher = vault.bioDecryptCipher()
        if (cipher == null) {
            // L'empreinte a changé depuis l'activation : Android a invalidé la clé, on repasse au code
            if (!vault.biometricEnabled) error = "Empreinte modifiée : utilise ton code."
            return
        }
        if (activity != null) askBiometric(activity, "Ouvrir le coffre", cipher) { ok -> scope.launch { vault.unlockWithBiometric(ok) } }
    }
    LaunchedEffect(Unit) { if (vault.biometricEnabled && canUseBiometric(context)) bio() }
    LaunchedEffect(wait) { if (wait > 0) { delay(1000); wait = vault.waitMs() } }
    PinPad(
        title = "Code du coffre",
        error = if (wait > 0) "Trop d'essais. Réessaie dans ${(wait + 999) / 1000} s." else error,
        busy = busy || wait > 0, minLength = 4,
        onSubmit = { pin ->
            busy = true
            scope.launch {
                val ok = vault.unlock(pin)
                busy = false
                if (!ok) { wait = vault.waitMs(); error = "Code incorrect" + (vault.failures().let { if (it in 3..4) " ($it essais)" else "" }) }
            }
        },
        extra = {
            if (vault.biometricEnabled && canUseBiometric(context)) IconButton(onClick = { bio() }) { Icon(Icons.Rounded.Fingerprint, "Empreinte", Modifier.size(32.dp)) }
        },
        footer = { TextButton(onClick = { forgot = true }) { Text("Code oublié ?") } },
    )
    if (forgot) {
        var confirm by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { forgot = false },
            title = { Text("Code oublié") },
            text = {
                Column {
                    Text("Sans le code, personne ne peut déchiffrer le coffre : c'est ce qui le protège. Tu peux seulement le supprimer avec tout son contenu, puis en créer un nouveau.\n\nTape SUPPRIMER pour confirmer.")
                    OutlinedTextField(confirm, { confirm = it }, singleLine = true, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = { TextButton(onClick = { forgot = false; vault.destroy() }, enabled = confirm.trim().equals("SUPPRIMER", ignoreCase = true)) { Text("Supprimer le coffre", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { forgot = false }) { Text("Annuler") } },
        )
    }
}

/** Pavé numérique : points pour les chiffres tapés, validation par ✓. */
@Composable
private fun PinPad(
    title: String,
    error: String?,
    busy: Boolean,
    minLength: Int,
    onSubmit: (String) -> Unit,
    onCancel: (() -> Unit)? = null,
    extra: @Composable () -> Unit = {},
    footer: @Composable () -> Unit = {},
) {
    val c = MaterialTheme.colorScheme
    var pin by remember(title) { mutableStateOf("") }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Rounded.Lock, null, tint = c.primary, modifier = Modifier.size(36.dp))
        Spacer(Modifier.height(12.dp))
        Text(title, fontSize = 18.sp, color = c.onSurface, textAlign = TextAlign.Center)
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.height(16.dp)) {
            repeat(pin.length.coerceAtLeast(4)) { i -> Box(Modifier.size(14.dp).clip(CircleShape).background(if (i < pin.length) c.primary else c.surfaceContainerHighest)) }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.height(22.dp)) { if (busy && error == null) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else if (error != null) Text(error, color = c.error, fontSize = 14.sp) }
        Spacer(Modifier.height(14.dp))
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "✓")
        keys.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                row.forEach { k ->
                    val enabled = !busy && when (k) { "⌫" -> pin.isNotEmpty(); "✓" -> pin.length >= minLength; else -> pin.length < 12 }
                    Box(Modifier.size(72.dp).clip(CircleShape).background(if (k == "✓" && enabled) c.primary else c.surfaceContainerHigh)
                        .clickable(enabled = enabled) {
                            when (k) { "⌫" -> pin = pin.dropLast(1); "✓" -> { onSubmit(pin); pin = "" }; else -> pin += k }
                        }, contentAlignment = Alignment.Center) {
                        when (k) {
                            "⌫" -> Icon(Icons.AutoMirrored.Rounded.Backspace, "Effacer", tint = if (enabled) c.onSurface else c.outline)
                            "✓" -> Icon(Icons.Rounded.CheckCircle, "Valider", tint = if (enabled) c.onPrimary else c.outline)
                            else -> Text(k, fontSize = 26.sp, color = if (enabled) c.onSurface else c.outline)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        extra()
        footer()
        if (onCancel != null) TextButton(onClick = onCancel) { Text("Annuler") }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun VaultContent(vm: MainViewModel, vault: Vault, items: List<VaultItem>) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(setOf<String>()) }
    var menu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var viewer by remember { mutableStateOf<Int?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<VaultItem?>(null) }
    var changingPin by remember { mutableStateOf(false) }
    var bioOn by remember { mutableStateOf(vault.biometricEnabled) }
    val chosen = items.filter { it.id in selected }
    val images = items.filter { it.kind == Kind.IMAGE }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vault.holdOpen = false
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        // Va au bout même si on quitte l'appli
        (context.applicationContext as FichiersApp).scope.launch {
            vault.lastKeptOriginal = false
            busy = "Chiffrement…"
            val ok = runCatching { vault.addUris(uris) }.getOrDefault(0)
            vm.content.recheck()
            busy = null
            Operations.post(Message("$ok fichier${if (ok > 1) "s" else ""} mis au coffre" + if (vault.lastKeptOriginal) " (certains originaux n'ont pas pu être supprimés : fais-le toi-même)" else ""))
            Operations.notifyChanged()
        }
    }
    BackHandler(selected.isNotEmpty()) { selected = emptySet() }
    viewer?.let { start -> VaultImageViewer(vault, images, start) { viewer = null }; return }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (selected.isNotEmpty()) TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = c.secondaryContainer),
                navigationIcon = { IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Rounded.Close, "Annuler la sélection") } },
                title = { Text("${selected.size}") },
                actions = {
                    IconButton(onClick = {
                        scope.launch {
                            busy = "Déchiffrement…"
                            runCatching {
                                val files = chosen.map { vault.decryptForOpening(it) }
                                Opener.share(context, files)
                            }.onFailure { Operations.post(Message(it.message ?: "Partage impossible")) }
                            busy = null
                        }
                    }) { Icon(Icons.Rounded.Share, "Partager") }
                    IconButton(onClick = {
                        (context.applicationContext as FichiersApp).scope.launch {
                            busy = "Sortie du coffre…"
                            val out = runCatching { vault.export(chosen, File(Volumes.internalRoot, "Download/Coffre-fort")) }
                            busy = null
                            out.onSuccess { Operations.scan(context, it); Operations.post(Message("${it.size} fichier(s) sorti(s) du coffre")) }
                                .onFailure { Operations.post(Message(it.message ?: "Erreur")) }
                            selected = emptySet()
                        }
                    }) { Icon(Icons.Rounded.Unarchive, "Sortir du coffre") }
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Rounded.Delete, "Supprimer") }
                    if (chosen.size == 1) TextButton(onClick = { renaming = chosen.first() }) { Text("Renommer") }
                },
            ) else Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Coffre-fort", fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = c.onSurface, modifier = Modifier.weight(1f))
                    IconButton(onClick = { vault.lockNow() }) { Icon(Icons.Rounded.LockOpen, "Verrouiller") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Plus") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Changer le code") }, { menu = false; changingPin = true })
                            if (canUseBiometric(context)) DropdownMenuItem({ Text(if (bioOn) "Désactiver l'empreinte" else "Ouvrir avec l'empreinte") }, {
                                menu = false
                                if (bioOn) { vault.disableBiometric(); bioOn = false }
                                else {
                                    val cipher = vault.bioEncryptCipher()
                                    if (cipher != null && activity != null) askBiometric(activity, "Activer l'empreinte", cipher) { ok ->
                                        bioOn = vault.enableBiometric(ok)
                                        Operations.post(Message(if (bioOn) "Empreinte activée" else "Activation impossible"))
                                    }
                                }
                            })
                        }
                    }
            }
            if (items.isEmpty()) EmptyState(Icons.Rounded.Shield, "Le coffre est vide",
                "Ajoute des fichiers avec le bouton ci-dessous, ou depuis Parcourir : sélectionne-les, puis ⋮ › Mettre au coffre-fort.")
            else LazyVerticalGrid(GridCells.Adaptive(110.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 160.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(items, key = { it.id }) { item ->
                    val isSel = item.id in selected
                    Column(Modifier.clip(RoundedCornerShape(14.dp)).background(if (isSel) c.secondaryContainer else c.surfaceContainerLow)
                        .combinedClickable(onLongClick = { selected = selected + item.id }) {
                            when {
                                selected.isNotEmpty() -> selected = if (isSel) selected - item.id else selected + item.id
                                item.kind == Kind.IMAGE -> viewer = images.indexOf(item)
                                else -> scope.launch {
                                    busy = "Déchiffrement…"
                                    runCatching { vault.decryptForOpening(item) }.onSuccess { f ->
                                        if (!Opener.view(context, f)) Operations.post(Message("Aucune appli pour ouvrir ce fichier"))
                                    }.onFailure { Operations.post(Message(it.message ?: "Fichier illisible")) }
                                    busy = null
                                }
                            }
                        }.padding(6.dp)) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                            val thumb by produceState<ImageBitmap?>(null, item.id) {
                                value = vault.thumb(item)?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }
                            }
                            val t = thumb
                            if (t != null) Image(t, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)))
                            else KindBadge(item.kind, 56.dp)
                            if (isSel) Icon(Icons.Rounded.CheckCircle, null, tint = c.primary, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).background(c.surface, CircleShape))
                        }
                        Text(item.name, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.MiddleEllipsis, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp), color = c.onSurface)
                        Text(Fs.formatSize(item.size), fontSize = 11.sp, color = c.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        if (selected.isEmpty()) ExtendedFloatingActionButton(
            onClick = { vault.holdOpen = true; picker.launch(arrayOf("*/*")) }, icon = { Icon(Icons.Rounded.Add, null) }, text = { Text("Ajouter") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 96.dp))
        busy?.let { label ->
            Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable(enabled = true) {}, contentAlignment = Alignment.Center) {
                Column(Modifier.clip(RoundedCornerShape(20.dp)).background(c.surface).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text(label, color = c.onSurface)
                }
            }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Supprimer du coffre ?") },
        text = { Text("${chosen.size} fichier(s) seront supprimés pour de bon (pas de corbeille dans le coffre).") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; scope.launch { vault.delete(chosen); selected = emptySet() } }) { Text("Supprimer", color = c.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
    )
    renaming?.let { item ->
        NameDialog("Renommer", item.name, "Renommer", false, validate = { Fs.nameError(it) }, onDismiss = { renaming = null }) { n ->
            renaming = null; scope.launch { vault.rename(item, n); selected = emptySet() }
        }
    }
    if (changingPin) {
        var old by remember { mutableStateOf("") }
        var new by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { changingPin = false },
            title = { Text("Changer le code") },
            text = {
                Column {
                    OutlinedTextField(old, { old = it.filter(Char::isDigit).take(12) }, label = { Text("Code actuel") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                    OutlinedTextField(new, { new = it.filter(Char::isDigit).take(12) }, label = { Text("Nouveau code (4 à 12 chiffres)") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                    err?.let { Text(it, color = c.error) }
                }
            },
            confirmButton = { TextButton(enabled = old.length >= 4 && new.length >= 4, onClick = {
                scope.launch {
                    if (vault.changePin(old, new)) { changingPin = false; Operations.post(Message("Code changé")) } else err = "Code actuel incorrect"
                }
            }) { Text("Changer") } },
            dismissButton = { TextButton(onClick = { changingPin = false }) { Text("Annuler") } },
        )
    }
}

/** Photos du coffre, affichées sans jamais être écrites en clair. */
@Composable
private fun VaultImageViewer(vault: Vault, images: List<VaultItem>, start: Int, onClose: () -> Unit) {
    BackHandler { onClose() }
    // Plein écran : la barre des onglets disparaît
    androidx.compose.runtime.DisposableEffect(Unit) { Immersive.on = true; onDispose { Immersive.on = false } }
    val pager = rememberPagerState(start.coerceIn(0, (images.size - 1).coerceAtLeast(0))) { images.size }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { images[it].id }) { i ->
            val bytes by produceState<ByteArray?>(null, images[i].id) { value = runCatching { vault.read(images[i]) }.getOrNull() }
            val b = bytes
            if (b == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color.White) }
            else AsyncImage(b, images[i].name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        Row(Modifier.fillMaxWidth().background(Color(0x99000000)).statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour", tint = Color.White) }
            Text(images.getOrNull(pager.currentPage)?.name ?: "", color = Color.White, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        }
    }
}
