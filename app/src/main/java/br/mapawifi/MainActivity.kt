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
    private var motionHandler: Handler? = null
    private var motionCheck: Runnable? = null
    private var pendingCamera: PermissionRequest? = null
    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (!location.hasAccuracy() || SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos > 2_000_000_000L) return
            val bearing = if (location.hasBearing()) location.bearing else -1f
            val speed = if (location.hasSpeed()) location.speed else 0f
            val speedAccuracy = if (Build.VERSION.SDK_INT >= 26 && location.hasSpeedAccuracy()) location.speedAccuracyMetersPerSecond else -1f
            val bearingAccuracy = if (Build.VERSION.SDK_INT >= 26 && location.hasBearingAccuracy()) location.bearingAccuracyDegrees else -1f
            val elapsed = location.elapsedRealtimeNanos
            val mock = if (Build.VERSION.SDK_INT >= 31) location.isMock else location.isFromMockProvider
            val js = "window.onGpsFix && window.onGpsFix(${location.latitude},${location.longitude},${location.accuracy},$speed,$bearing,${location.hasBearing()},$speedAccuracy,$bearingAccuracy,$elapsed,$mock,'${location.provider ?: ""}');"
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
                    if (!request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) { request.deny(); return@runOnUiThread }
                    if (checkSelfPermission(Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                    } else {
                        pendingCamera?.deny()
                        pendingCamera = request
                        requestPermissions(arrayOf(Manifest.permission.CAMERA), 3)
                    }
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
            Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACTIVITY_RECOGNITION), 1)
    }

    override fun onResume() { super.onResume(); webView?.onResume(); notifyJs("window.onAppResume && window.onAppResume()") }
    override fun onPause() { notifyJs("window.onAppPause && window.onAppPause()"); stopGps(); stopMotionSensors(); stopArCore(); webView?.onPause(); super.onPause() }
    override fun onDestroy() { stopGps(); stopArCore(); super.onDestroy() }

    /** A câmera é pedida só quando o mapa é aberto; a resposta libera ou nega o vídeo no WebView. */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 3) {
            val ok = grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
            val req = pendingCamera
            pendingCamera = null
            if (ok) req?.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) else req?.deny()
        }
    }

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


    /** Direção: bússola + giroscópio (ou bússola + acelerômetro). Passos: detector, contador ou acelerômetro. */
    private fun startMotionSensors(): String {
        val manager = sensorManager ?: (getSystemService(Context.SENSOR_SERVICE) as SensorManager)
        sensorManager = manager
        val rotation = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val game = manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        val step = manager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
        val counter = manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        val accel = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val magnetic = manager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        val recognitionGranted = Build.VERSION.SDK_INT < 29 || checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        stopMotionSensors()
        val magAccel = accel != null && magnetic != null
        val absolute = rotation != null || (game == null && magAccel)
        var lastCount = -1f
        val listener = object : SensorEventListener {
            var useAccel = false
            private val matrix = FloatArray(9)
            private val gravity = FloatArray(3)
            private val geo = FloatArray(3)
            private var haveGravity = false
            private var haveGeo = false
            private var rotDeg: Float? = null
            private var gameDeg: Float? = null
            private var offset: Float? = null
            private var lastSent = 0L
            private var lastVector = 0L
            private var lastPulse = 0L
            private var lastGame = 0L
            private var grav = 9.81f
            private var smooth = 0f
            private var prev = 0f
            private var prev2 = 0f
            private var lastStepMs = 0L

            private fun wrap(a: Float): Float { var d = a % 360f; if (d > 180f) d -= 360f; if (d <= -180f) d += 360f; return d }
            private fun norm(a: Float): Float { var d = a % 360f; if (d < 0f) d += 360f; return d }

            /** Direção para onde o celular aponta, deitado (topo) ou em pé (câmera traseira). */
            private fun azimuthMatrix(m: FloatArray): Float {
                // O eixo direito permanece horizontal ao inclinar a tela para frente.
                val east = m[0].toDouble()
                val north = m[3].toDouble()
                if (east * east + north * north < 0.16) return gameDeg ?: rotDeg ?: 0f
                return Math.toDegrees(Math.atan2(-north, east)).toFloat()
            }
            private fun azimuth(values: FloatArray): Float {
                SensorManager.getRotationMatrixFromVector(matrix, values)
                return azimuthMatrix(matrix)
            }

            // Alinhe as fontes só na troca. Não siga variações magnéticas a cada evento.
            private var previousSource: Boolean? = null
            private var previousHeading: Float? = null
            private fun emitHeading(stamp: Long) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastSent < 35) return
                val g = gameDeg?.takeIf { now - lastGame < 350L }
                val fromGame = g != null
                val raw = g ?: rotDeg ?: return
                if (previousSource != fromGame) {
                    offset = wrap((previousHeading ?: raw) - raw)
                    previousSource = fromGame
                }
                val h = norm(raw + (offset ?: 0f))
                previousHeading = h
                lastSent = now
                notifyJs("window.onMotionSensor && window.onMotionSensor(${Math.toRadians(h.toDouble())},0,true,$absolute,false,false,$stamp)")
            }

            private fun lowPass(target: FloatArray, values: FloatArray, first: Boolean) {
                for (i in 0 until 3) target[i] = if (first) values[i] else 0.8f * target[i] + 0.2f * values[i]
            }

            private var armed = true
            private var peak = 0f
            private var peakAvg = 0.9f
            private var valleyAt = -1000L
            private var firstAccel = true
            private fun accelStep(event: SensorEvent) {
                val x = event.values[0]; val y = event.values[1]; val z = event.values[2]
                val m = Math.sqrt((x * x + y * y + z * z).toDouble()).toFloat()
                if (firstAccel) { grav = m; firstAccel = false }
                grav = 0.94f * grav + 0.06f * m
                smooth = 0.5f * smooth + 0.5f * (m - grav)
                val t = event.timestamp / 1_000_000L
                if (t - lastPulse >= 750L) {
                    lastPulse = t
                    notifyJs("window.onAccelPulse && window.onAccelPulse()")
                }
                // Um vale seguido por um pico confirma o impulso dentro do próprio passo.
                if (smooth < -0.24f) valleyAt = t
                val cycle = t - valleyAt in 20L..430L
                val limit = if (cycle) 0.30f else (0.45f * peakAvg).coerceIn(0.36f, 0.80f)
                if (armed) {
                    if (smooth > limit && t - lastStepMs > 310) {
                        armed = false; peak = smooth; lastStepMs = t; valleyAt = -1000L
                        notifyJs("window.onMotionSensor && window.onMotionSensor(null,1,false,false,true,$cycle,$t)")
                    }
                } else {
                    if (smooth > peak) peak = smooth
                    if (smooth < 0.15f) { armed = true; peakAvg = 0.7f * peakAvg + 0.3f * peak.coerceIn(0.8f, 4f) }
                }
            }

            override fun onSensorChanged(event: SensorEvent) {
                if (SystemClock.elapsedRealtimeNanos() - event.timestamp > 900_000_000L) return
                when (event.sensor.type) {
                    Sensor.TYPE_ROTATION_VECTOR -> { lastVector = SystemClock.elapsedRealtime(); rotDeg = azimuth(event.values); emitHeading(event.timestamp / 1_000_000L) }
                    Sensor.TYPE_GAME_ROTATION_VECTOR -> { lastVector = SystemClock.elapsedRealtime(); lastGame = lastVector; gameDeg = azimuth(event.values); emitHeading(event.timestamp / 1_000_000L) }
                    Sensor.TYPE_STEP_DETECTOR -> notifyJs("window.onMotionSensor && window.onMotionSensor(null,1,false,false,false,false,${event.timestamp / 1_000_000L})")
                    Sensor.TYPE_STEP_COUNTER -> { }
                    Sensor.TYPE_ACCELEROMETER -> {
                        if (magAccel) { lowPass(gravity, event.values, !haveGravity); haveGravity = true }
                        if (useAccel) accelStep(event)
                    }
                    Sensor.TYPE_MAGNETIC_FIELD -> if (magAccel) {
                        lowPass(geo, event.values, !haveGeo); haveGeo = true
                        if (haveGravity && SystemClock.elapsedRealtime() - lastVector > 1200L) {
                            val r = FloatArray(9)
                            if (SensorManager.getRotationMatrix(r, null, gravity, geo)) { rotDeg = azimuthMatrix(r); emitHeading(event.timestamp / 1_000_000L) }
                        }
                    }
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        var headingReady = false
        if (rotation != null && manager.registerListener(listener, rotation, SensorManager.SENSOR_DELAY_GAME)) headingReady = true
        if (game != null && manager.registerListener(listener, game, SensorManager.SENSOR_DELAY_GAME)) headingReady = true
        val accelReady = accel != null && manager.registerListener(listener, accel, SensorManager.SENSOR_DELAY_GAME)
        if (magAccel) {
            val a = accelReady
            val m = manager.registerListener(listener, magnetic, SensorManager.SENSOR_DELAY_GAME)
            if (a && m) headingReady = true
        }
        var stepSource = "nenhum"
        // Mantenha o acelerômetro ativo mesmo se o detector registrar e ficar silencioso.
        val detector = recognitionGranted && step != null && runCatching {
            manager.registerListener(listener, step, SensorManager.SENSOR_DELAY_FASTEST, 0)
        }.getOrDefault(false)
        listener.useAccel = accelReady
        if (accelReady) stepSource = if (detector) "acelerômetro + detector" else "acelerômetro"
        else if (detector) stepSource = "detector de passos"
        val stepsReady = stepSource != "nenhum"
        if (headingReady || stepsReady) motionListener = listener else manager.unregisterListener(listener)
        val headingInfo = if (!headingReady) "sem sensor de direção" else if (magAccel) "bússola" else if (absolute) "bússola + giroscópio" else "giroscópio"
        return "MOTION:heading=${headingReady.compareTo(false)};steps=${stepsReady.compareTo(false)};accel=${accelReady.compareTo(false)}. Direção: $headingInfo. Passos: $stepSource."
    }

    private fun stopMotionSensors() {
        try { motionCheck?.let { motionHandler?.removeCallbacks(it) } } catch (_: Exception) { }
        motionCheck = null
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

    /** GPS e localização por rede (Wi-Fi e antenas) juntos: o que estiver disponível alimenta o mapa. */
    private fun startGps(): String {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return "Permita o acesso à localização."
        return try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            locationManager = lm
            stopGps()
            val fontes = ArrayList<String>()
            if (fine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, gpsListener, Looper.getMainLooper())
                fontes.add("GPS")
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 2000L, 0f, gpsListener, Looper.getMainLooper())
                fontes.add("localização por rede")
            }
            if (fontes.isEmpty()) return "Ative a localização/GPS do celular."
            tracking = true
            "Rastreamento iniciado (" + fontes.joinToString(" + ") + ")."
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
        @JavascriptInterface fun openAppSettings() { runOnUiThread { try { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } catch (_: Exception) { } } }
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
                    if (r.level !in -126..-1) continue
                    val idade = ((agora - r.timestamp * 1000L).coerceAtLeast(0L) / 1_000_000_000L)
                    lista.put(JSONObject()
                        .put("ssid", r.SSID?.takeIf { it.isNotBlank() } ?: "(rede oculta)")
                        .put("bssid", r.BSSID ?: "")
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
            } catch (_: Exception) { return "null" }
            return lista.toString()
        }

        /** Sinal real da rede Wi-Fi conectada, informado pelo Android. */
        @Suppress("DEPRECATION")
        @JavascriptInterface
        fun read(): String {
            try {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val info = wifi.connectionInfo ?: return "null"
            if (!wifi.isWifiEnabled || info.supplicantState != android.net.wifi.SupplicantState.COMPLETED || info.rssi <= -127 || info.rssi >= 0) return "null"
            val nome = info.ssid.trim('"').takeUnless { it == "<unknown ssid>" } ?: "Rede Wi-Fi"
            return JSONObject().put("rssi", info.rssi).put("ssid", nome)
                .put("bssid", info.bssid ?: "").put("freq", info.frequency).put("speed", info.linkSpeed).toString()
            } catch (_: Exception) { return "null" }
        }
    }
}
