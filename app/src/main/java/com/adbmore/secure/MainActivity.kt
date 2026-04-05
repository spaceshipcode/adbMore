package com.adbmore.secure

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RadioButton
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.adbmore.secure.databinding.ActivityMainBinding
import kotlinx.coroutines.launch

/**
 * MainActivity - adbMore uygulamasının ana aktivitesi
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefsManager: PreferencesManager
    private lateinit var rootExecutor: RootCommandExecutor
    private lateinit var ipAdapter: IpAddressAdapter
    private lateinit var notificationHelper: NotificationHelper
    private lateinit var connectionMonitor: AdbConnectionMonitor
    private var isAdbActive = false
    private var availableInterfaces = listOf<NetworkInterface>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Yöneticileri başlat
        prefsManager = PreferencesManager(this)
        rootExecutor = RootCommandExecutor()
        notificationHelper = NotificationHelper(this)
        
        // Bağlantı izleyiciyi başlat
        connectionMonitor = AdbConnectionMonitor(this) { ip, isConnected ->
            handleConnectionChange(ip, isConnected)
        }
        
        // Debug modunu ayarla
        AdbLogger.setDebugMode(prefsManager.isDebugMode())

        // Root erişimini kontrol et
        checkRootAccess()

        // Ağ arayüzlerini algıla
        detectNetworkInterfaces()

        // UI'yi başlat
        setupUI()
        loadSavedState()
        
        // Bildirim izni iste (Android 13+)
        requestNotificationPermission()
    }

    /**
     * Root erişimini kontrol eder
     */
    private fun checkRootAccess() {
        lifecycleScope.launch {
            val hasRoot = rootExecutor.checkRootAccess()
            if (!hasRoot) {
                showRootWarningNotification()
            } else {
                AdbLogger.i("Root access granted")
            }
        }
    }

    /**
     * Ağ arayüzlerini algılar
     */
    private fun detectNetworkInterfaces() {
        lifecycleScope.launch {
            availableInterfaces = rootExecutor.detectNetworkInterfaces()
            setupNetworkInterfaceRadioButtons()
        }
    }

    /**
     * Ağ arayüzü RadioButton'larını dinamik oluşturur
     */
    private fun setupNetworkInterfaceRadioButtons() {
        binding.networkInterfaceGroup.removeAllViews()
        
        if (availableInterfaces.isEmpty()) {
            val radioButton = RadioButton(this).apply {
                text = getString(R.string.no_interfaces_found)
                isEnabled = false
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_tertiary))
            }
            binding.networkInterfaceGroup.addView(radioButton)
            return
        }
        
        val savedInterface = prefsManager.getNetworkInterface()
        var selectedId = -1
        
        availableInterfaces.forEachIndexed { index, networkInterface ->
            val radioButton = RadioButton(this).apply {
                id = View.generateViewId()
                text = networkInterface.displayName
                tag = networkInterface.name
                textSize = 16f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                setPadding(16, 16, 16, 16)
                
                if (networkInterface.name == savedInterface) {
                    selectedId = id
                }
            }
            binding.networkInterfaceGroup.addView(radioButton)
        }
        
        if (selectedId != -1) {
            binding.networkInterfaceGroup.check(selectedId)
        } else if (availableInterfaces.isNotEmpty()) {
            binding.networkInterfaceGroup.check(binding.networkInterfaceGroup.getChildAt(0).id)
        }
    }

    /**
     * UI bileşenlerini ayarlar
     */
    private fun setupUI() {
        // RecyclerView setup
        ipAdapter = IpAddressAdapter { ip ->
            showDeleteConfirmDialog(ip)
        }
        binding.ipListRecyclerView.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = ipAdapter
        }

        // IP ekleme butonu
        binding.addIpButton.setOnClickListener {
            addIpAddress()
        }

        // Ağ arayüzü seçimi (dinamik)
        binding.networkInterfaceGroup.setOnCheckedChangeListener { _, checkedId ->
            val selectedRadioButton = findViewById<RadioButton>(checkedId)
            val selectedInterface = selectedRadioButton?.tag as? String
            
            if (selectedInterface != null) {
                prefsManager.saveNetworkInterface(selectedInterface)
                
                // Eğer ADB aktifse, yeni arayüzle yeniden başlat
                if (isAdbActive) {
                    lifecycleScope.launch {
                        startSecureAdb()
                    }
                }
            }
        }

        // Ana aksiyon butonu
        binding.mainActionButton.setOnClickListener {
            if (isAdbActive) {
                stopSecureAdb()
            } else {
                startSecureAdb()
            }
        }
        
        // Ayarlar butonu
        binding.settingsButton.setOnClickListener {
            toggleDebugSection()
        }
        
        // Debug butonları
        binding.testNotificationButton.setOnClickListener {
            testNotifications()
        }
        
        binding.viewLogsButton.setOnClickListener {
            showConnectionLogs()
        }
        
        binding.verifyRulesButton.setOnClickListener {
            verifyFirewallRules()
        }
        
        binding.clearLogsButton.setOnClickListener {
            clearConnectionLogs()
        }
        
        binding.debugModeSwitch.isChecked = prefsManager.isDebugMode()
        binding.debugModeSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefsManager.setDebugMode(isChecked)
            Toast.makeText(
                this,
                if (isChecked) "Debug mode açıldı" else "Debug mode kapatıldı",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    /**
     * Kaydedilmiş durumu yükler
     */
    private fun loadSavedState() {
        // Kaydedilmiş IP listesini yükle
        val savedIps = prefsManager.getAuthorizedIps()
        ipAdapter.updateList(savedIps)
        
        // IP listesi görünürlüğünü ayarla
        binding.ipListRecyclerView.visibility = if (savedIps.isEmpty()) View.GONE else View.VISIBLE

        // Ağ arayüzü seçimi setupNetworkInterfaceRadioButtons() içinde yapılıyor

        // Kaydedilmiş aktif durumu yükle
        isAdbActive = prefsManager.isAdbActive()
        updateUIState()
    }

    /**
     * IP adresini ekler
     */
    private fun addIpAddress() {
        val ip = binding.ipAddressInput.text.toString().trim()

        if (!prefsManager.isValidIp(ip)) {
            val ipInfo = prefsManager.getIpInfo(ip)
            Toast.makeText(
                this,
                getString(R.string.error_invalid_ip) + "\n${ipInfo.getDescription()}",
                Toast.LENGTH_LONG
            ).show()
            AdbLogger.w("Invalid IP attempted: $ip")
            return
        }
        
        // IP bilgisini göster
        val ipInfo = prefsManager.getIpInfo(ip)
        AdbLogger.i("Adding IP: $ip (${ipInfo.getDescription()})")

        val added = prefsManager.addAuthorizedIp(ip)
        if (added) {
            ipAdapter.addIp(ip)
            binding.ipAddressInput.text?.clear()
            binding.ipListRecyclerView.visibility = View.VISIBLE
            
            Toast.makeText(
                this,
                getString(R.string.ip_added, ip),
                Toast.LENGTH_SHORT
            ).show()

            // Eğer ADB aktifse, yeni IP ile yeniden başlat
            if (isAdbActive) {
                lifecycleScope.launch {
                    stopSecureAdb()
                    startSecureAdb()
                }
            }
        } else {
            Toast.makeText(
                this,
                getString(R.string.ip_already_exists),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    /**
     * IP silme onay dialogu
     */
    private fun showDeleteConfirmDialog(ip: String) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.confirm_delete_ip))
            .setMessage(getString(R.string.confirm_delete_message, ip))
            .setPositiveButton(getString(R.string.delete)) { dialog, _ ->
                removeIpAddress(ip)
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel)) { dialog, _ ->
                dialog.dismiss()
            }
            .show()
    }

    /**
     * IP adresini siler
     */
    private fun removeIpAddress(ip: String) {
        prefsManager.removeAuthorizedIp(ip)
        ipAdapter.removeIp(ip)
        
        val remainingIps = prefsManager.getAuthorizedIps()
        binding.ipListRecyclerView.visibility = if (remainingIps.isEmpty()) View.GONE else View.VISIBLE
        
        Toast.makeText(
            this,
            getString(R.string.ip_removed),
            Toast.LENGTH_SHORT
        ).show()

        // Eğer ADB aktifse ve IP kalmadıysa durdur
        if (isAdbActive) {
            if (remainingIps.isEmpty()) {
                stopSecureAdb()
            } else {
                lifecycleScope.launch {
                    stopSecureAdb()
                    startSecureAdb()
                }
            }
        }
    }

    /**
     * Güvenli ADB'yi başlatır
     */
    private fun startSecureAdb() {
        val ips = prefsManager.getAuthorizedIps()

        if (ips.isEmpty()) {
            Toast.makeText(
                this,
                getString(R.string.no_ips_added),
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        lifecycleScope.launch {
            // UI'yi güncelle
            setButtonsEnabled(false)
            
            try {
                // Önce root kontrolü yap
                val hasRoot = rootExecutor.checkRootAccess()
                if (!hasRoot) {
                    showRootWarningNotification()
                    Toast.makeText(
                        this@MainActivity,
                        "Root erişimi gerekli!",
                        Toast.LENGTH_SHORT
                    ).show()
                    setButtonsEnabled(true)
                    return@launch
                }
                
                // Seçili ağ arayüzünü al
                val networkInterface = prefsManager.getNetworkInterface()
                
                AdbLogger.i("Starting ADB with ${ips.size} IPs on $networkInterface")
                
                val result = rootExecutor.startSecureAdb(ips, networkInterface)

                if (result.success) {
                    isAdbActive = true
                    prefsManager.setAdbActive(true)
                    updateUIState()
                    updateTerminalOutput(result.commands)
                    
                    // Connection log ekle
                    ips.forEach { ip ->
                        val log = ConnectionLog(
                            timestamp = System.currentTimeMillis(),
                            ipAddress = ip,
                            action = ConnectionLog.ConnectionAction.ADB_STARTED,
                            success = true,
                            message = "Interface: $networkInterface"
                        )
                        prefsManager.addConnectionLog(log)
                    }
                    
                    // Bildirim göster
                    notificationHelper.showAdbStartedNotification(ips.size, networkInterface)
                    
                    // Bağlantı izlemeyi başlat
                    connectionMonitor.startMonitoring()
                    
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.success_started),
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    AdbLogger.e("Failed to start ADB: ${result.error}")
                    
                    // Hata logu ekle
                    val log = ConnectionLog(
                        timestamp = System.currentTimeMillis(),
                        ipAddress = ips.joinToString(", "),
                        action = ConnectionLog.ConnectionAction.ADB_STARTED,
                        success = false,
                        message = result.error
                    )
                    prefsManager.addConnectionLog(log)
                    
                    showErrorDialog(result.error)
                }
            } catch (e: Exception) {
                AdbLogger.e("Exception in startSecureAdb", e)
                showErrorDialog(e.message ?: "Unknown error")
            } finally {
                setButtonsEnabled(true)
            }
        }
    }

    /**
     * Güvenli ADB'yi durdurur
     */
    private fun stopSecureAdb() {
        lifecycleScope.launch {
            // UI'yi güncelle
            setButtonsEnabled(false)
            
            try {
                AdbLogger.i("Stopping ADB")
                
                val result = rootExecutor.stopSecureAdb()

                if (result.success) {
                    isAdbActive = false
                    prefsManager.setAdbActive(false)
                    updateUIState()
                    updateTerminalOutput(result.commands)
                    
                    // Bağlantı izlemeyi durdur
                    connectionMonitor.stopMonitoring()
                    
                    // Connection log ekle
                    val log = ConnectionLog(
                        timestamp = System.currentTimeMillis(),
                        ipAddress = "All",
                        action = ConnectionLog.ConnectionAction.ADB_STOPPED,
                        success = true,
                        message = "ADB stopped by user"
                    )
                    prefsManager.addConnectionLog(log)
                    
                    // Bildirim göster
                    notificationHelper.showAdbStoppedNotification()
                    
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.success_stopped),
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    AdbLogger.e("Failed to stop ADB: ${result.error}")
                    showErrorDialog(result.error)
                }
            } catch (e: Exception) {
                AdbLogger.e("Exception in stopSecureAdb", e)
                showErrorDialog(e.message ?: "Unknown error")
            } finally {
                setButtonsEnabled(true)
            }
        }
    }

    /**
     * UI durumunu günceller
     */
    private fun updateUIState() {
        if (isAdbActive) {
            // Aktif durum - Kırmızı buton
            binding.mainActionButton.apply {
                text = getString(R.string.stop_secure_adb)
                background = ContextCompat.getDrawable(
                    this@MainActivity,
                    R.drawable.bg_button_red
                )
            }

            // Durum metni
            val ips = prefsManager.getAuthorizedIps()
            val networkInterface = prefsManager.getNetworkInterface()
            binding.statusText.apply {
                text = if (ips.size == 1) {
                    getString(R.string.status_active_single, ips[0], networkInterface)
                } else {
                    getString(R.string.status_active, ips.size, networkInterface)
                }
                setTextColor(ContextCompat.getColor(
                    this@MainActivity,
                    R.color.status_active
                ))
            }
        } else {
            // Pasif durum - Yeşil buton
            binding.mainActionButton.apply {
                text = getString(R.string.start_secure_adb)
                background = ContextCompat.getDrawable(
                    this@MainActivity,
                    R.drawable.bg_button_green
                )
            }

            // Durum metni
            binding.statusText.apply {
                text = getString(R.string.status_inactive)
                setTextColor(ContextCompat.getColor(
                    this@MainActivity,
                    R.color.status_inactive
                ))
            }
        }
    }

    /**
     * Terminal çıktısını günceller
     */
    private fun updateTerminalOutput(commands: List<String>) {
        val formattedOutput = rootExecutor.getFormattedCommands(commands)
        binding.terminalOutput.text = formattedOutput
    }

    /**
     * Butonları etkinleştirir/devre dışı bırakır
     */
    private fun setButtonsEnabled(enabled: Boolean) {
        binding.mainActionButton.isEnabled = enabled
        binding.addIpButton.isEnabled = enabled
        binding.ipAddressInput.isEnabled = enabled
    }

    /**
     * Root uyarı bildirimi gösterir (artık uygulamayı kapatmıyor)
     */
    private fun showRootWarningNotification() {
        AlertDialog.Builder(this)
            .setTitle("⚠️ Root Erişimi Gerekli")
            .setMessage(getString(R.string.error_root_required) + "\n\nUygulamayı kullanabilmek için cihazınızın root erişimine sahip olması gerekir. Lütfen root izni verin.")
            .setPositiveButton("Anladım") { dialog, _ ->
                dialog.dismiss()
            }
            .setNegativeButton("Çıkış") { dialog, _ ->
                dialog.dismiss()
                finish()
            }
            .setCancelable(true)
            .show()
        
        AdbLogger.w("Root access not available")
    }

    /**
     * Hata diyaloğunu gösterir
     */
    private fun showErrorDialog(error: String) {
        AlertDialog.Builder(this)
            .setTitle("Error")
            .setMessage(error)
            .setPositiveButton("OK") { dialog, _ ->
                dialog.dismiss()
            }
            .show()
    }

    /**
     * Bildirim iznini iste (Android 13+)
     */
    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    100
                )
            }
        }
    }
    
    /**
     * Debug bölümünü aç/kapat
     */
    private fun toggleDebugSection() {
        if (binding.debugSection.visibility == View.GONE) {
            binding.debugSection.visibility = View.VISIBLE
            Toast.makeText(this, "🛠️ Debug menüsü açıldı", Toast.LENGTH_SHORT).show()
        } else {
            binding.debugSection.visibility = View.GONE
        }
    }
    
    /**
     * Bildirimleri test et
     */
    private fun testNotifications() {
        // Test 1: ADB başlatıldı bildirimi
        notificationHelper.showAdbStartedNotification(2, "tun0")
        
        // 2 saniye sonra bağlantı bildirimi
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            notificationHelper.showConnectionAttemptNotification("100.64.1.1", true)
        }, 2000)
        
        Toast.makeText(this, "🔔 Test bildirimleri gönderildi", Toast.LENGTH_SHORT).show()
    }
    
    /**
     * Bağlantı loglarını göster
     */
    private fun showConnectionLogs() {
        val logs = prefsManager.getConnectionLogs()
        
        if (logs.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("📝 Bağlantı Logları")
                .setMessage("Henüz hiç log kaydı yok.")
                .setPositiveButton("Tamam", null)
                .show()
            return
        }
        
        val logText = logs.take(20).joinToString("\n\n") { log ->
            log.toReadableString()
        }
        
        AlertDialog.Builder(this)
            .setTitle("📝 Bağlantı Logları (Son 20)")
            .setMessage(logText)
            .setPositiveButton("Tamam", null)
            .setNegativeButton("Kopyala") { _, _ ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                val clip = android.content.ClipData.newPlainText("Connection Logs", logText)
                clipboard.setPrimaryClip(clip)
                Toast.makeText(this, "Loglar kopyalandı", Toast.LENGTH_SHORT).show()
            }
            .show()
    }
    
    /**
     * Güvenlik duvarı kurallarını doğrula
     */
    private fun verifyFirewallRules() {
        if (!isAdbActive) {
            Toast.makeText(this, "ADB aktif değil, kurallar kontrol edilemiyor", Toast.LENGTH_SHORT).show()
            return
        }
        
        lifecycleScope.launch {
            try {
                val ips = prefsManager.getAuthorizedIps()
                val networkInterface = prefsManager.getNetworkInterface()
                
                // Mevcut kuralları al
                val result = rootExecutor.executeCommands(
                    listOf("iptables -S INPUT | grep \"dport 5555\"")
                )
                
                val rulesText = if (result.success && result.output.isNotEmpty()) {
                    result.output
                } else {
                    "Kural bulunamadı!"
                }
                
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("🔒 iptables Kuralları")
                    .setMessage("Beklenen:\n- ${ips.size} IP için ACCEPT\n- Interface: $networkInterface\n\nMevcut Kurallar:\n$rulesText")
                    .setPositiveButton("Tamam", null)
                    .show()
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Hata: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }
    
    /**
     * Bağlantı loglarını temizle
     */
    private fun clearConnectionLogs() {
        AlertDialog.Builder(this)
            .setTitle("⚠️ Logları Temizle")
            .setMessage("Tüm bağlantı logları silinecek. Emin misiniz?")
            .setPositiveButton("Evet") { _, _ ->
                prefsManager.clearConnectionLogs()
                Toast.makeText(this, "🗑️ Loglar temizlendi", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("İptal", null)
            .show()
    }
    
    /**
     * Bağlantı değişikliklerini işle
     */
    private fun handleConnectionChange(ip: String, isConnected: Boolean) {
        if (isConnected) {
            // Yeni bağlantı
            AdbLogger.i("New ADB connection from: $ip")
            
            // Yetkili IP mi kontrol et
            val authorizedIps = prefsManager.getAuthorizedIps()
            val isAuthorized = authorizedIps.any { authorizedIp ->
                ip.startsWith(authorizedIp.substringBefore("/"))
            }
            
            // Bildirim göster
            notificationHelper.showConnectionAttemptNotification(ip, isAuthorized)
            
            // Log ekle
            val log = ConnectionLog(
                timestamp = System.currentTimeMillis(),
                ipAddress = ip,
                action = if (isAuthorized) 
                    ConnectionLog.ConnectionAction.CONNECTION_ATTEMPT 
                else 
                    ConnectionLog.ConnectionAction.UNAUTHORIZED_ATTEMPT,
                success = isAuthorized,
                message = if (isAuthorized) "Bağlantı kabul edildi" else "Yetkisiz bağlantı girişimi"
            )
            prefsManager.addConnectionLog(log)
            
            // Toast göster (sadece yetkisiz bağlantılarda)
            if (!isAuthorized) {
                runOnUiThread {
                    Toast.makeText(
                        this,
                        "⚠️ Yetkisiz bağlantı: $ip",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        } else {
            // Bağlantı koptu
            AdbLogger.i("ADB connection closed: $ip")
        }
    }
    
    override fun onDestroy() {
        super.onDestroy()
        // Bağlantı izlemeyi durdur
        connectionMonitor.stopMonitoring()
        // Uygulama kapatılırken hiçbir şey yapmıyoruz
        // "Ayarla ve unut" prensibi
        // Not: Bildirimler aktif kalacak (ADB çalışıyorsa)
    }
}
