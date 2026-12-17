package br.mapawifi

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import org.json.JSONObject

class MainActivity : Activity() {
    private var retorno: ValueCallback<Array<Uri>>? = null
    private var daCamera: Uri? = null
    private lateinit var locationManager: LocationManager
    @Volatile private var ultimaLocalizacao: Location? = null
    private val gpsListener = LocationListener { nova ->
        val atual = ultimaLocalizacao
        // Prefere a posição mais precisa; evita que uma posição antiga ou grosseira
        // substitua uma leitura GPS melhor.
        // Prioriza a localização mais recente. Uma posição nova, mesmo um pouco menos
        // precisa, ajuda a acompanhar o movimento em vez de manter uma coordenada parada.
        if (atual == null || nova.time > atual.time ||
            (nova.time == atual.time && nova.accuracy < atual.accuracy)) {
            ultimaLocalizacao = Location(nova)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.addJavascriptInterface(Ponte(), "AndroidWifi")
        web.fitsSystemWindows = true
        web.setBackgroundColor(0xFF0C0B0D.toInt())
        web.webChromeClient = object : WebChromeClient() {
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
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        solicitarPermissaoGps()
    }

    private fun solicitarPermissaoGps() {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (fine || coarse) iniciarGps() else requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 1)
    }

    private fun iniciarGps() {
        try {
            val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
            val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!fine && !coarse) return
            // Usa os provedores disponíveis no aparelho. Em ambientes internos,
            // a localização por rede pode ser melhor que o GPS; ao ar livre, o GPS
            // normalmente oferece mais precisão.
            val provedores = mutableListOf<String>()
            if (fine && locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                provedores.add(LocationManager.GPS_PROVIDER)
            }
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                provedores.add(LocationManager.NETWORK_PROVIDER)
            }
            for (provider in provedores) {
                try {
                    locationManager.getLastKnownLocation(provider)?.let { nova ->
                        val atual = ultimaLocalizacao
                        if (atual == null || nova.accuracy < atual.accuracy ||
                            nova.time > atual.time + 5_000L) {
                            ultimaLocalizacao = Location(nova)
                        }
                    }
                    locationManager.requestLocationUpdates(
                        provider, 1000L, 0f, gpsListener, Looper.getMainLooper()
                    )
                } catch (_: Exception) { }
            }
        } catch (_: Exception) { }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1 && grantResults.any { it == android.content.pm.PackageManager.PERMISSION_GRANTED }) iniciarGps()
    }

    override fun onResume() { super.onResume(); if (::locationManager.isInitialized) iniciarGps() }
    override fun onPause() { if (::locationManager.isInitialized) try { locationManager.removeUpdates(gpsListener) } catch (_: Exception) {}; super.onPause() }

    /** Oferece a câmera (Android 10 ou mais novo) e a galeria. */
    private fun escolherFoto() {
        val galeria = Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
        val escolha = Intent.createChooser(galeria, "Foto do local")
        daCamera = null
        if (Build.VERSION.SDK_INT >= 29) {
            val dados = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "mapa-wifi-${System.currentTimeMillis()}.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            }
            daCamera = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, dados)
            daCamera?.let {
                val camera = Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, it)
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
        // apaga o registro vazio quando a câmera não foi usada
        if (uri != daCamera) daCamera?.let { contentResolver.delete(it, null, null) }
        retorno?.onReceiveValue(uri?.let { arrayOf(it) })
        retorno = null
    }

    inner class Ponte {
        @JavascriptInterface
        fun location(): String {
            val l = ultimaLocalizacao ?: return "null"
            return JSONObject().put("lat", l.latitude).put("lon", l.longitude)
                .put("accuracy", l.accuracy.toDouble()).put("time", l.time)
                .put("provider", l.provider ?: "desconhecido").toString()
        }

        /** Sinal real da rede conectada; "null" se não houver Wi-Fi. */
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
