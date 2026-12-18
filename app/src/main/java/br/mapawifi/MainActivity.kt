package br.mapawifi

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.location.Location
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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

class MainActivity : Activity(), SensorEventListener {
    private var retorno: ValueCallback<Array<Uri>>? = null
    private var daCamera: Uri? = null
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(this) }
    @Volatile private var ultimaLocalizacao: Location? = null
    private var atualizacoesAtivas = false
    private var pedidoCameraWeb: PermissionRequest? = null
    private val sensorManager by lazy { getSystemService(Context.SENSOR_SERVICE) as SensorManager }
    @Volatile private var passos: Long = 0
    @Volatile private var direcaoGraus: Float? = null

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


    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_STEP_DETECTOR -> passos += event.values.size.toLong().coerceAtLeast(1L)
            Sensor.TYPE_ROTATION_VECTOR -> {
                val matriz = FloatArray(9)
                val orientacao = FloatArray(3)
                SensorManager.getRotationMatrixFromVector(matriz, event.values)
                SensorManager.getOrientation(matriz, orientacao)
                direcaoGraus = ((Math.toDegrees(orientacao[0].toDouble()) + 360.0) % 360.0).toFloat()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun iniciarSensoresPassos() {
        sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    private fun pararSensoresPassos() {
        sensorManager.unregisterListener(this)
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
        iniciarSensoresPassos()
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
        if (temPermissaoLocalizacao()) iniciarLocalizacaoCombinada()
        iniciarSensoresPassos()
    }

    override fun onPause() {
        pararSensoresPassos()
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
            val l = ultimaLocalizacao ?: return "null"
            return JSONObject().put("lat", l.latitude).put("lon", l.longitude)
                .put("accuracy", l.accuracy.toDouble()).put("time", l.time)
                .put("provider", "fused").put("steps", passos)
                .put("heading", direcaoGraus ?: JSONObject.NULL).toString()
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