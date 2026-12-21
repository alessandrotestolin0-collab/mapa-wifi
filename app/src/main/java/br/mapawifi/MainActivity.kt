package br.mapawifi

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.Handler
import android.os.HandlerThread
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Session
import com.google.ar.core.Config
import com.google.ar.core.TrackingState
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.PermissionRequest
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject

/** Protótipo de trajeto automático por GPS; não utiliza sensores inerciais. */
class MainActivity : Activity() {
    private var retorno: ValueCallback<Array<Uri>>? = null
    private var daCamera: Uri? = null
    private var webView: WebView? = null
    private var locationManager: LocationManager? = null
    private var tracking = false
    private var sensorManager: SensorManager? = null
    private var motionListener: SensorEventListener? = null
    private var arSession: Session? = null
    private var arThread: HandlerThread? = null
    private var arHandler: Handler? = null
    private var arInstallRequested = false
    private var arLoop: Runnable? = null
    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            val bearing = if (location.hasBearing()) location.bearing else -1f
            val speed = if (location.hasSpeed()) location.speed else 0f
            val speedAccuracy = if (Build.VERSION.SDK_INT >= 26 && location.hasSpeedAccuracy()) location.speedAccuracyMetersPerSecond else -1f
            val bearingAccuracy = if (Build.VERSION.SDK_INT >= 26 && location.hasBearingAccuracy()) location.bearingAccuracyDegrees else -1f
            val elapsed = location.elapsedRealtimeNanos
            val mock = if (Build.VERSION.SDK_INT >= 31) location.isMock else location.isFromMockProvider
            val js = "window.onGpsFix && window.onGpsFix(${location.latitude},${location.longitude},${location.accuracy},$speed,$bearing,${location.hasBearing()},$speedAccuracy,$bearingAccuracy,$elapsed,$mock);"
            runOnUiThread { webView?.evaluateJavascript(js, null) }
        }
        @Deprecated("Deprecated in Android") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) { runOnUiThread { webView?.evaluateJavascript("window.onGpsStatus && window.onGpsStatus('GPS indisponível')", null) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val web = WebView(this)
        webView = web
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = true
        web.addJavascriptInterface(Ponte(), "AndroidWifi")
        web.fitsSystemWindows = true
        web.setBackgroundColor(0xFF0C0B0D.toInt())
        web.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    val cameraGranted = checkSelfPermission(Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    if (cameraGranted && request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) else request.deny()
                }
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
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        // O Android exige a permissão de localização para informar o nome da rede e listar redes próximas.
        // O app não usa o GPS para posicionar nada.
        requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.CAMERA, Manifest.permission.ACTIVITY_RECOGNITION), 1)
    }

    override fun onResume() { super.onResume(); webView?.onResume() }
    override fun onPause() { stopGps(); stopMotionSensors(); stopArCore(); webView?.onPause(); super.onPause() }
    override fun onDestroy() { stopGps(); stopArCore(); super.onDestroy() }

    /** Inicia rastreamento espacial opcional. O app continua funcional sem ARCore. */
    private fun startArCore() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            notifyJs("window.onArStatus && window.onArStatus(false,'Permita o uso da câmera para rastreamento visual.')")
            return
        }
        try {
            val install = ArCoreApk.getInstance().requestInstall(this, !arInstallRequested)
            if (install == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                arInstallRequested = true
                notifyJs("window.onArStatus && window.onArStatus(false,'Conclua a instalação do Google Play Services para RA e toque em iniciar novamente.')")
                return
            }
            stopArCore()
            val session = Session(this)
            val config = Config(session)
            config.updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
            session.configure(config)
            session.resume()
            arSession = session
            val thread = HandlerThread("MapaWifi-ARCore").apply { start() }
            arThread = thread
            val handler = Handler(thread.looper)
            arHandler = handler
            val loop = object : Runnable {
                override fun run() {
                    val active = arSession ?: return
                    try {
                        val frame = active.update()
                        val camera = frame.camera
                        val pose = camera.pose
                        val state = camera.trackingState
                        if (state == TrackingState.TRACKING) {
                            val t = pose.translation
                            val js = "window.onArPose && window.onArPose(${t[0]},${t[1]},${t[2]},true)"
                            runOnUiThread { webView?.evaluateJavascript(js, null) }
                        } else {
                            runOnUiThread { webView?.evaluateJavascript("window.onArPose && window.onArPose(0,0,0,false)", null) }
                        }
                    } catch (_: Exception) { }
                    if (arSession != null) handler.postDelayed(this, 50L)
                }
            }
            arLoop = loop
            handler.post(loop)
            notifyJs("window.onArStatus && window.onArStatus(true,'Rastreamento visual ARCore ativo. Caminhe devagar e mantenha a câmera apontada para o ambiente.')")
        } catch (e: Exception) {
            stopArCore()
            val reason = (e.message ?: "ARCore indisponível").replace("\\", "\\\\").replace("'", "\\'")
            notifyJs("window.onArStatus && window.onArStatus(false,'ARCore indisponível: $reason')")
        }
    }


    private fun startMotionSensors(): String {
        val manager = sensorManager ?: (getSystemService(Context.SENSOR_SERVICE) as SensorManager)
        sensorManager = manager
        val rotation = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val step = manager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
        val counter = manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        val recognitionGranted = Build.VERSION.SDK_INT < 29 || checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        stopMotionSensors()
        var lastCount = -1f
        val listener = object : SensorEventListener {
            private val matrix = FloatArray(9)
            private val orientation = FloatArray(3)
            override fun onSensorChanged(event: SensorEvent) {
                if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
                    SensorManager.getRotationMatrixFromVector(matrix, event.values)
                    SensorManager.getOrientation(matrix, orientation)
                    val yaw = orientation[0].toDouble()
                    notifyJs("window.onMotionSensor && window.onMotionSensor($yaw,0,true)")
                } else if (event.sensor.type == Sensor.TYPE_STEP_DETECTOR) {
                    notifyJs("window.onMotionSensor && window.onMotionSensor(null,1,false)")
                } else if (event.sensor.type == Sensor.TYPE_STEP_COUNTER) {
                    val count = event.values[0]
                    if (lastCount >= 0f && count > lastCount) {
                        val delta = (count - lastCount).toInt().coerceAtMost(5)
                        repeat(delta) { notifyJs("window.onMotionSensor && window.onMotionSensor(null,1,false)") }
                    }
                    lastCount = count
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        val headingReady = rotation != null && manager.registerListener(listener, rotation, SensorManager.SENSOR_DELAY_GAME)
        val stepsReady = if (!recognitionGranted) false else if (step != null) manager.registerListener(listener, step, SensorManager.SENSOR_DELAY_NORMAL) else if (counter != null) manager.registerListener(listener, counter, SensorManager.SENSOR_DELAY_NORMAL) else false
        if (headingReady || stepsReady) motionListener = listener
        val stepInfo = if (!recognitionGranted) "permissão de atividade física não concedida" else if (step != null) "detector de passos" else if (counter != null) "contador de passos" else "sem sensor de passos"
        return "MOTION:heading=${headingReady.compareTo(false)};steps=${stepsReady.compareTo(false)}. $stepInfo. Câmera visual será usada como alternativa quando necessário."
    }

    private fun stopMotionSensors() {
        try { motionListener?.let { sensorManager?.unregisterListener(it) } } catch (_: Exception) { }
        motionListener = null
    }

    private fun notifyJs(script: String) { runOnUiThread { webView?.evaluateJavascript(script, null) } }

    private fun stopArCore() {
        try { arLoop?.let { arHandler?.removeCallbacks(it) } } catch (_: Exception) { }
        arLoop = null
        try { arSession?.pause() } catch (_: Exception) { }
        try { arSession?.close() } catch (_: Exception) { }
        arSession = null
        try { arThread?.quitSafely() } catch (_: Exception) { }
        arThread = null
        arHandler = null
    }

    private fun startGps(): String {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) return "Permita o acesso à localização precisa."
        return try {
            locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            if (!locationManager!!.isProviderEnabled(LocationManager.GPS_PROVIDER)) return "Ative a localização/GPS do celular."
            locationManager!!.requestLocationUpdates(LocationManager.GPS_PROVIDER, 700L, 0.7f, gpsListener, Looper.getMainLooper())
            tracking = true
            "Rastreamento GPS iniciado. Caminhe normalmente; a precisão aparece no mapa."
        } catch (e: Exception) { "Não foi possível iniciar o GPS: ${e.message ?: "erro desconhecido"}" }
    }
    private fun stopGps() { try { if (tracking) locationManager?.removeUpdates(gpsListener) } catch (_: Exception) {}; tracking = false }

    /** Oferece a câmera do próprio Android (para fotografar a planta) e a galeria. */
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
        val uri = if (resultCode != RESULT_OK) null else data?.data ?: daCamera
        if (uri != daCamera) daCamera?.let { contentResolver.delete(it, null, null) }
        retorno?.onReceiveValue(uri?.let { arrayOf(it) })
        retorno = null
    }

    inner class Ponte {
        @JavascriptInterface fun openSpeedTest() { runOnUiThread { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.minhaconexao.com.br/"))) } catch (_: Exception) { } } }
        @JavascriptInterface fun startTracking(): String = startGps()
        @JavascriptInterface fun startMotionTracking(): String = startMotionSensors()
        @JavascriptInterface fun stopMotionTracking(): String { stopMotionSensors(); return "Sensores encerrados." }
        @JavascriptInterface fun startArTracking() { runOnUiThread { startArCore() } }
        @JavascriptInterface fun stopArTracking() { runOnUiThread { stopArCore(); notifyJs("window.onArStatus && window.onArStatus(false,'Rastreamento visual encerrado.')") } }
        @JavascriptInterface fun stopTracking(): String { stopGps(); return "Rastreamento GPS encerrado." }
        /** Pede uma nova varredura de redes; o Android limita a frequência. */
        @Suppress("DEPRECATION")
        @JavascriptInterface
        fun scan(): String {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                return JSONObject().put("started", false).put("reason", "Permissão de localização precisa necessária para listar redes próximas.").toString()
            return try {
                val iniciou = wifi.startScan()
                JSONObject().put("started", iniciou)
                    .put("reason", if (iniciou) "Busca solicitada." else "Android limitou a nova busca; exibindo a última leitura disponível.")
                    .toString()
            } catch (e: Exception) {
                JSONObject().put("started", false).put("reason", e.message ?: "Falha ao iniciar a busca.").toString()
            }
        }

        /** Redes retornadas pelo Android. */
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
                        .put("channelWidthMhz", when (r.channelWidth) {
                            android.net.wifi.ScanResult.CHANNEL_WIDTH_20MHZ -> 20
                            android.net.wifi.ScanResult.CHANNEL_WIDTH_40MHZ -> 40
                            android.net.wifi.ScanResult.CHANNEL_WIDTH_80MHZ -> 80
                            android.net.wifi.ScanResult.CHANNEL_WIDTH_160MHZ -> 160
                            android.net.wifi.ScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 8080
                            else -> 0
                        })
                        .put("centerFreq0", r.centerFreq0)
                        .put("centerFreq1", r.centerFreq1)
                        .put("ageSeconds", idade)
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
