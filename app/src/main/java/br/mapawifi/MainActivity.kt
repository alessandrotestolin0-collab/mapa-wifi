package br.mapawifi

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.SystemClock
import org.json.JSONArray
import android.location.Location
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.PermissionRequest
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import org.json.JSONObject

class MainActivity : Activity() {
    private var retorno: ValueCallback<Array<Uri>>? = null
    private var daCamera: Uri? = null
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(this) }
    @Volatile private var ultimaLocalizacao: Location? = null
    private var atualizacoesAtivas = false
    private var pedidoCameraWeb: PermissionRequest? = null
    private var webView: WebView? = null

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            // Usa a localização mais recente entregue pelo provedor combinado do Android.
            // O Fused Location Provider escolhe/combina GNSS, Wi-Fi e rede celular
            // conforme disponibilidade, permissões e serviços do aparelho.
            val nova = result.lastLocation ?: return
            val atual = ultimaLocalizacao
            if (atual == null || nova.time >= atual.time) {
                ultimaLocalizacao = Location(nova)
            }
        }
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val web = WebView(this)
        webView = web
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.settings.allowFileAccess = true
        web.addJavascriptInterface(Ponte(), "AndroidWifi")
        web.fitsSystemWindows = true
        web.setBackgroundColor(0xFF0C0B0D.toInt())
        web.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    val camera = request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
                    if (!camera) { request.deny(); return@runOnUiThread }
                    if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                        request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                    } else {
                        pedidoCameraWeb?.deny()
                        pedidoCameraWeb = request
                        requestPermissions(arrayOf(Manifest.permission.CAMERA), 2)
                    }
                }
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                if (pedidoCameraWeb == request) pedidoCameraWeb = null
            }

            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>,
                                           params: FileChooserParams): Boolean {
                retorno?.onReceiveValue(null)
                retorno = callback
                escolherFoto()
                return true
            }
        }
        setContentView(web)
        web.loadUrl("file:///android_asset/index.html")
        solicitarPermissaoLocalizacao()
    }

    private fun temPermissaoLocalizacao(): Boolean {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    private fun solicitarPermissaoLocalizacao() {
        if (temPermissaoLocalizacao()) iniciarLocalizacaoCombinada()
        else requestPermissions(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1
        )
    }

    @Suppress("MissingPermission")
    private fun iniciarLocalizacaoCombinada() {
        if (!temPermissaoLocalizacao() || atualizacoesAtivas) return
        try {
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
                .setMinUpdateIntervalMillis(500L)
                .setMaxUpdateDelayMillis(1500L)
                .build()
            fused.lastLocation.addOnSuccessListener { anterior ->
                if (anterior != null) {
                    val atual = ultimaLocalizacao
                    if (atual == null || anterior.time > atual.time) ultimaLocalizacao = Location(anterior)
                }
            }
            fused.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
                .addOnSuccessListener { atualizacoesAtivas = true }
                .addOnFailureListener { atualizacoesAtivas = false }
        } catch (_: SecurityException) {
            atualizacoesAtivas = false
        }
    }

    private fun pararLocalizacaoCombinada() {
        if (!atualizacoesAtivas) return
        try { fused.removeLocationUpdates(locationCallback) } catch (_: Exception) { }
        atualizacoesAtivas = false
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1 && temPermissaoLocalizacao()) iniciarLocalizacaoCombinada()
        if (requestCode == 2) {
            val pedido = pedidoCameraWeb
            pedidoCameraWeb = null
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                pedido?.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
            } else pedido?.deny()
        }
    }

    override fun onResume() {
        super.onResume()
        webView?.onResume()
        if (temPermissaoLocalizacao()) iniciarLocalizacaoCombinada()
    }

    override fun onPause() {
        webView?.evaluateJavascript("if(typeof pararCamera==='function')pararCamera()", null)
        webView?.onPause()
        pararLocalizacaoCombinada()
        super.onPause()
    }

    /** Oferece a câmera e a galeria para escolher uma imagem de referência. */
    private fun escolherFoto() {
        val galeria = Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
        val escolha = Intent.createChooser(galeria, "Foto do local")
        daCamera = null
        if (Build.VERSION.SDK_INT >= 29) {
            val dados = ContentValues().apply {
                put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "mapa-wifi-${System.currentTimeMillis()}.jpg")
                put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            }
            daCamera = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, dados)
            daCamera?.let {
                val camera = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
                    .putExtra(android.provider.MediaStore.EXTRA_OUTPUT, it)
                    .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                escolha.putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(camera))
            }
        }
        startActivityForResult(escolha, 2)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != 2) return
        val daGaleria = data?.data
        val uri = if (resultCode != RESULT_OK) null else daGaleria ?: daCamera
        if (uri != daCamera) daCamera?.let { contentResolver.delete(it, null, null) }
        retorno?.onReceiveValue(uri?.let { arrayOf(it) })
        retorno = null
    }

    inner class Ponte {
        @JavascriptInterface
        fun location(): String {
            val l = ultimaLocalizacao
            val dados = JSONObject().put("provider", "fused")
            if (l != null) dados.put("lat", l.latitude).put("lon", l.longitude)
                .put("accuracy", l.accuracy.toDouble()).put("time", l.time)
            return dados.toString()
        }

        /** Solicita uma nova varredura; o Android pode limitar a frequência e devolver cache. */
        @Suppress("DEPRECATION")
        @JavascriptInterface
        fun scan(): String {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val permitido = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (!permitido) return JSONObject().put("started", false).put("reason", "Permissão de localização precisa necessária para listar redes próximas.").toString()
            return try {
                val iniciou = wifi.startScan()
                JSONObject().put("started", iniciou)
                    .put("reason", if (iniciou) "Busca solicitada." else "Android limitou a nova busca; exibindo a última leitura disponível.")
                    .toString()
            } catch (e: Exception) {
                JSONObject().put("started", false).put("reason", e.message ?: "Falha ao iniciar a busca.").toString()
            }
        }

        /** Redes realmente retornadas pelo Wi-Fi ScanResult do Android. */
        @Suppress("DEPRECATION")
        @JavascriptInterface
        fun scanResults(): String {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val lista = JSONArray()
            try {
                val agora = SystemClock.elapsedRealtimeNanos()
                for (r in wifi.scanResults ?: emptyList()) {
                    val idade = ((agora - r.timestamp * 1000L).coerceAtLeast(0L) / 1_000_000_000L)
                    lista.put(JSONObject()
                        .put("ssid", r.SSID?.takeIf { it.isNotBlank() } ?: "(rede oculta)")
                        .put("frequency", r.frequency)
                        .put("rssi", r.level)
                        .put("ageSeconds", idade)
                        .put("channelWidthMhz", when (r.channelWidth) {
                            android.net.wifi.ScanResult.CHANNEL_WIDTH_20MHZ -> 20
                            android.net.wifi.ScanResult.CHANNEL_WIDTH_40MHZ -> 40
                            android.net.wifi.ScanResult.CHANNEL_WIDTH_80MHZ -> 80
                            android.net.wifi.ScanResult.CHANNEL_WIDTH_160MHZ -> 160
                            android.net.wifi.ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 160
                            else -> 0
                        })
                        .put("centerFreq0", r.centerFreq0)
                        .put("centerFreq1", r.centerFreq1)
                        .put("capabilities", r.capabilities ?: ""))
                }
            } catch (_: SecurityException) { }
            return lista.toString()
        }

        /** Sinal real da rede Wi-Fi conectada, informado pelo Android. */
        @Suppress("DEPRECATION")
        @JavascriptInterface
        fun read(): String {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val info = wifi.connectionInfo ?: return "null"
            if (info.rssi <= -127 || info.rssi >= 0) return "null"
            val nome = info.ssid.trim('"').takeUnless { it == "<unknown ssid>" } ?: "Rede Wi-Fi"
            return JSONObject().put("rssi", info.rssi).put("ssid", nome)
                .put("freq", info.frequency).put("speed", info.linkSpeed).toString()
        }
    }
}