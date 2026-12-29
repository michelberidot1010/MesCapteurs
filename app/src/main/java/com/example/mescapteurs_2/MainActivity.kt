package com.example.mescapteurs_2

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket

const val NOM_FICHIER_CONFIG = "config_capteurs.txt"
const val IP_DEFAUT = "192.168.1.50"
const val PORT_DEFAUT = 8080

data class ConfigServeur(
    val ip: String,
    val port: Int,
    val messageInfo: String
)

data class Capteur(
    val nom: String,
    val tempActuelle: String,
    val minMinuit: String,
    val minAbsolu: String,
    val maxMinuit: String,
    val maxAbsolu: String
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    EcranCapteurs()
                }
            }
        }
    }
}

@Composable
fun EcranCapteurs() {
    val context = LocalContext.current
    var capteurs by remember { mutableStateOf<List<Capteur>>(emptyList()) }
    var messageErreur by remember { mutableStateOf<String?>(null) }
    var infoConfig by remember { mutableStateOf("Chargement config...") }
    var enChargement by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun rafraichirDonnees() {
        scope.launch {
            enChargement = true
            messageErreur = null
            try {
                val config = lireOuCreerConfig(context)
                infoConfig = "Serveur : ${config.ip}:${config.port} (${config.messageInfo})"

                val texteBrut = envoyerRequeteTcp(config.ip, config.port, "GET 20")
                capteurs = extraireCapteurs(texteBrut)
                if (capteurs.isEmpty()) {
                    messageErreur = "Réponse reçue, mais aucun capteur détecté."
                }
            } catch (e: Exception) {
                messageErreur = "Erreur : ${e.localizedMessage}"
            } finally {
                enChargement = false
            }
        }
    }

    LaunchedEffect(Unit) {
        rafraichirDonnees()
    }

    Column(modifier = Modifier.fillMaxSize().statusBarsPadding().padding(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Températures", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Button(onClick = { rafraichirDonnees() }, enabled = !enChargement) {
                Text(if (enChargement) "Lecture..." else "Actualiser")
            }
        }

        Text(
            text = infoConfig,
            fontSize = 12.sp,
            color = Color.Gray,
            modifier = Modifier.padding(bottom = 10.dp)
        )

        messageErreur?.let {
            Text(it, color = Color.Red, modifier = Modifier.padding(bottom = 8.dp))
        }

        // En-tête du tableau
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.primaryContainer)
                .padding(vertical = 8.dp, horizontal = 4.dp)
        ) {
            Text("Capteur", Modifier.weight(1.6f), fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Text("Actu", Modifier.weight(0.8f), fontWeight = FontWeight.Bold, fontSize = 12.sp, textAlign = TextAlign.End)
            Text("Min0h", Modifier.weight(0.8f), fontWeight = FontWeight.Bold, fontSize = 12.sp, textAlign = TextAlign.End)
            Text("MinAbs", Modifier.weight(0.8f), fontWeight = FontWeight.Bold, fontSize = 12.sp, textAlign = TextAlign.End)
            Text("Max0h", Modifier.weight(0.8f), fontWeight = FontWeight.Bold, fontSize = 12.sp, textAlign = TextAlign.End)
            Text("MaxAbs", Modifier.weight(0.8f), fontWeight = FontWeight.Bold, fontSize = 12.sp, textAlign = TextAlign.End)
        }

        // Liste des capteurs
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(capteurs) { capteur ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(capteur.nom, Modifier.weight(1.6f), fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    Text(capteur.tempActuelle, Modifier.weight(0.8f), fontWeight = FontWeight.Bold, fontSize = 13.sp, textAlign = TextAlign.End)
                    Text(capteur.minMinuit, Modifier.weight(0.8f), fontSize = 13.sp, textAlign = TextAlign.End, color = Color(0xFF1565C0))
                    Text(capteur.minAbsolu, Modifier.weight(0.8f), fontSize = 13.sp, textAlign = TextAlign.End, color = Color(0xFF0D47A1))
                    Text(capteur.maxMinuit, Modifier.weight(0.8f), fontSize = 13.sp, textAlign = TextAlign.End, color = Color(0xFFC62828))
                    Text(capteur.maxAbsolu, Modifier.weight(0.8f), fontSize = 13.sp, textAlign = TextAlign.End, color = Color(0xFFB71C1C))
                }
                HorizontalDivider()
            }
        }
    }
}

suspend fun lireOuCreerConfig(context: Context): ConfigServeur = withContext(Dispatchers.IO) {
    val contenuParDefaut = "IP=$IP_DEFAUT\nPORT=$PORT_DEFAUT\n"

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val resolver = context.contentResolver
        val collection = MediaStore.Files.getContentUri("external")

        val projection = arrayOf(MediaStore.Files.FileColumns._ID)
        val selection = "${MediaStore.Files.FileColumns.DISPLAY_NAME} = ? AND ${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE ?"
        val selectionArgs = arrayOf(NOM_FICHIER_CONFIG, "%Documents%")

        var fileUri: Uri? = null
        resolver.query(collection, projection, selection, selectionArgs, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID))
                fileUri = Uri.withAppendedPath(collection, id.toString())
            }
        }

        if (fileUri == null) {
            val values = ContentValues().apply {
                put(MediaStore.Files.FileColumns.DISPLAY_NAME, NOM_FICHIER_CONFIG)
                put(MediaStore.Files.FileColumns.MIME_TYPE, "text/plain")
                put(MediaStore.Files.FileColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS)
            }
            fileUri = resolver.insert(collection, values)
            fileUri?.let { uri ->
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(contenuParDefaut.toByteArray(Charsets.UTF_8))
                }
            }
            return@withContext ConfigServeur(IP_DEFAUT, PORT_DEFAUT, "Fichier créé dans Documents")
        }

        val texte = resolver.openInputStream(fileUri!!)?.bufferedReader()?.use { it.readText() } ?: ""
        return@withContext parserTexteConfig(texte)
    } else {
        val dossierDocs = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        if (!dossierDocs.exists()) dossierDocs.mkdirs()
        val fichier = File(dossierDocs, NOM_FICHIER_CONFIG)
        if (!fichier.exists()) {
            fichier.writeText(contenuParDefaut)
            return@withContext ConfigServeur(IP_DEFAUT, PORT_DEFAUT, "Fichier créé dans Documents")
        }
        return@withContext parserTexteConfig(fichier.readText())
    }
}

fun parserTexteConfig(texte: String): ConfigServeur {
    var ip = IP_DEFAUT
    var port = PORT_DEFAUT

    texte.lines().forEach { ligne ->
        val propre = ligne.trim()
        if (propre.startsWith("IP=", ignoreCase = true)) {
            ip = propre.substringAfter("=").trim()
        } else if (propre.startsWith("PORT=", ignoreCase = true)) {
            port = propre.substringAfter("=").trim().toIntOrNull() ?: PORT_DEFAUT
        }
    }
    return ConfigServeur(ip, port, "Lu depuis Documents/$NOM_FICHIER_CONFIG")
}

suspend fun envoyerRequeteTcp(ip: String, port: Int, commande: String): String = withContext(Dispatchers.IO) {
    Socket().use { socket ->
        socket.connect(InetSocketAddress(ip, port), 3000)
        socket.soTimeout = 1000

        val writer = OutputStreamWriter(socket.getOutputStream(), Charsets.US_ASCII)
        writer.write(commande)
        writer.flush()

        val reader = InputStreamReader(socket.getInputStream(), Charsets.US_ASCII)
        val buffer = CharArray(4096)
        val reponse = StringBuilder()

        while (true) {
            try {
                val lus = reader.read(buffer)
                if (lus == -1) break
                reponse.append(buffer, 0, lus)

                val contenuActuel = reponse.toString()
                if (contenuActuel.contains("Capteur") && !reader.ready()) {
                    Thread.sleep(200)
                    if (!reader.ready()) break
                }
            } catch (e: Exception) {
                break
            }
        }
        reponse.toString()
    }
}
fun extraireCapteurs(texte: String): List<Capteur> {
    val liste = mutableListOf<Capteur>()
    val blocs = texte.split(Regex("(?=Capteur\\s+\\d+)"))

    for (bloc in blocs) {
        if (!bloc.trim().startsWith("Capteur")) continue

        val nomMatch = Regex("Capteur\\s+\\d+\\s*-\\s*([^\\-]+?)\\s*-\\s*Temp\\s*:\\s*([\\d,.-]+)").find(bloc)
        val minMinuitMatch = Regex("Min depuis minuit\\s*:\\s*([\\d,.-]+)").find(bloc)
        val minAbsMatch = Regex("Min absolu\\s*:\\s*([\\d,.-]+)").find(bloc)
        val maxMinuitMatch = Regex("Max depuis minuit\\s*:\\s*([\\d,.-]+)").find(bloc)
        val maxAbsMatch = Regex("Max absolu[c]?\\s*:\\s*([\\d,.-]+)").find(bloc)

        if (nomMatch != null) {
            liste.add(
                Capteur(
                    nom = nomMatch.groupValues[1].trim(),
                    tempActuelle = nomMatch.groupValues[2].trim(),
                    minMinuit = minMinuitMatch?.groupValues?.get(1)?.trim() ?: "-",
                    minAbsolu = minAbsMatch?.groupValues?.get(1)?.trim() ?: "-",
                    maxMinuit = maxMinuitMatch?.groupValues?.get(1)?.trim() ?: "-",
                    maxAbsolu = maxAbsMatch?.groupValues?.get(1)?.trim() ?: "-"
                )
            )
        }
    }
    return liste
}
