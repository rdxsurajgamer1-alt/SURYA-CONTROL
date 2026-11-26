package com.suryaconnect.manager

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { App() } } }
    }
    override fun onStop() {
        super.onStop()
        FirebaseAuth.getInstance().currentUser?.let { setOnline(this, it, false) }
    }
}

fun deviceId(ctx: Context): String {
    val p = ctx.getSharedPreferences("surya", Context.MODE_PRIVATE)
    return p.getString("id", null) ?: UUID.randomUUID().toString().also { p.edit().putString("id", it).apply() }
}

fun batteryPct(ctx: Context): Int {
    val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val l = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val s = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
    return if (l < 0) -1 else l * 100 / s
}

fun deviceDoc(ctx: Context, u: FirebaseUser) =
    FirebaseFirestore.getInstance().collection("users").document(u.uid).collection("devices").document(deviceId(ctx))

suspend fun register(ctx: Context, u: FirebaseUser) {
    val data = mapOf(
        "name" to "${Build.MANUFACTURER} ${Build.MODEL}",
        "model" to Build.MODEL,
        "androidVersion" to Build.VERSION.RELEASE,
        "appVersion" to "1.0",
        "battery" to batteryPct(ctx),
        "online" to true,
        "account" to (u.email ?: ""),
        "lastActive" to FieldValue.serverTimestamp()
    )
    deviceDoc(ctx, u).set(data, com.google.firebase.firestore.SetOptions.merge()).await()
}

fun setOnline(ctx: Context, u: FirebaseUser, on: Boolean) {
    deviceDoc(ctx, u).update("online", on, "lastActive", FieldValue.serverTimestamp())
}

suspend fun signIn(ctx: Context): FirebaseUser? {
    val opt = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(false)
        .setServerClientId(ctx.getString(R.string.default_web_client_id))
        .build()
    val req = GetCredentialRequest.Builder().addCredentialOption(opt).build()
    val res = CredentialManager.create(ctx).getCredential(ctx, req)
    val g = GoogleIdTokenCredential.createFrom(res.credential.data)
    return FirebaseAuth.getInstance().signInWithCredential(GoogleAuthProvider.getCredential(g.idToken, null)).await().user
}

@Composable
fun App() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf(FirebaseAuth.getInstance().currentUser) }
    var msg by remember { mutableStateOf("") }
    LaunchedEffect(user) {
        val u = user ?: return@LaunchedEffect
        while (true) {
            try { register(ctx, u); msg = "Device registered ✓" } catch (e: Exception) { msg = "Error: ${e.message}" }
            delay(30_000)
        }
    }
    var server by remember { mutableStateOf(ctx.getSharedPreferences("surya", Context.MODE_PRIVATE).getString("server", "") ?: "") }
    val projLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK && r.data != null) {
            ContextCompat.startForegroundService(
                ctx,
                Intent(ctx, ScreenService::class.java)
                    .putExtra("code", r.resultCode).putExtra("data", r.data)
                    .putExtra("url", server).putExtra("id", deviceId(ctx))
            )
            msg = "Screen mirroring शुरू हुई"
        } else msg = "Screen capture की अनुमति नहीं दी गई"
    }
    val startProj = {
        projLauncher.launch((ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager).createScreenCaptureIntent())
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startProj() else msg = "Notification permission ज़रूरी है (mirroring का indicator दिखाने के लिए)"
    }
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("SURYA CONNECT", style = MaterialTheme.typography.headlineLarge)
        val u = user
        if (u == null) {
            Text("अपने Google account से Sign in करें")
            Button(onClick = {
                scope.launch { try { user = signIn(ctx) } catch (e: Exception) { msg = "Sign-in error: ${e.message}" } }
            }) { Text("Sign in with Google") }
        } else {
            Text("Account: ${u.displayName ?: ""}")
            Text("Email: ${u.email}")
            Text("UID: ${u.uid}")
            Text("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            Text("Android: ${Build.VERSION.RELEASE}")
            Text("Battery: ${batteryPct(ctx)}%")
            OutlinedTextField(value = server, onValueChange = { server = it }, label = { Text("Server URL (https://...)") }, singleLine = true)
            Button(onClick = {
                if (server.isBlank()) { msg = "पहले Server URL डालें" } else {
                    ctx.getSharedPreferences("surya", Context.MODE_PRIVATE).edit().putString("server", server.trim()).apply()
                    server = server.trim()
                    if (Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else startProj()
                }
            }) { Text("Start screen mirroring") }
            Button(onClick = {
                ctx.startService(Intent(ctx, ScreenService::class.java).setAction("STOP")); msg = "Mirroring बंद"
            }) { Text("Stop mirroring") }
            Button(onClick = {
                setOnline(ctx, u, false)
                FirebaseAuth.getInstance().signOut(); user = null; msg = ""
            }) { Text("Sign out") }
        }
        if (msg.isNotEmpty()) Text(msg)
    }
}
