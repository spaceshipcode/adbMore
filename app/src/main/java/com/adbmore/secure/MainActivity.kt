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
 * MainActivity - Main activity of the adbMore application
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

        // Initialize managers
        prefsManager = PreferencesManager(this)
        rootExecutor = RootCommandExecutor()
        notificationHelper = NotificationHelper(this)
        
        // Initialize connection monitor
        connectionMonitor = AdbConnectionMonitor(this) { ip, isConnected ->
            handleConnectionChange(ip, isConnected)
        }
        
        // Set debug mode
        AdbLogger.setDebugMode(prefsManager.isDebugMode())

        // Check root access
        checkRootAccess()

        // Detect network interfaces
        detectNetworkInterfaces()

        // Initialize UI
        setupUI()
        loadSavedState()
        
        // Request notification permission (Android 13+)
        requestNotificationPermission()
    }

    /**
     * Checks root access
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
     * Detect network interfacesr
     */
    private fun detectNetworkInterfaces() {
        lifecycleScope.launch {
            availableInterfaces = rootExecutor.detectNetworkInterfaces()
            setupNetworkInterfaceRadioButtons()
        }
    }

    /**
     * Dynamically creates network interface RadioButtons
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
        
        availableInterfaces.forEachIndexed { _, networkInterface ->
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
     * Sets up UI components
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

        // IP add button
        binding.addIpButton.setOnClickListener {
            addIpAddress()
        }

        // Network interface selection (dynamic)
        binding.networkInterfaceGroup.setOnCheckedChangeListener { _, checkedId ->
            val selectedRadioButton = findViewById<RadioButton>(checkedId)
            val selectedInterface = selectedRadioButton?.tag as? String
            
            if (selectedInterface != null) {
                prefsManager.saveNetworkInterface(selectedInterface)
                
                // If ADB is active, restart with new interface
                if (isAdbActive) {
                    lifecycleScope.launch {
                        startSecureAdb()
                    }
                }
            }
        }

        // Main action button
        binding.mainActionButton.setOnClickListener {
            if (isAdbActive) {
                stopSecureAdb()
            } else {
                startSecureAdb()
            }
        }
        
        // Settings button
        binding.settingsButton.setOnClickListener {
            toggleDebugSection()
        }
        
        // Debug buttons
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
                if (isChecked) "Debug mode enabled" else "Debug mode disabled",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    /**
     * Loads saved state
     */
    private fun loadSavedState() {
        // Load saved IP list
        val savedIps = prefsManager.getAuthorizedIps()
        ipAdapter.updateList(savedIps)
        
        // Set IP list visibility
        binding.ipListRecyclerView.visibility = if (savedIps.isEmpty()) View.GONE else View.VISIBLE

        // Network interface selection is handled in setupNetworkInterfaceRadioButtons()

        // Load saved active state
        isAdbActive = prefsManager.isAdbActive()
        updateUIState()
    }

    /**
     * Adds an IP address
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
        
        // Show IP info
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

            // If ADB is active, restart with new IP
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
     * IP delete confirmation dialog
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
     * Deletes an IP address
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

        // If ADB is active and no IPs left, stop it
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
     * Starts secure ADB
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
            // Update UI
            setButtonsEnabled(false)
            
            try {
                // Check root access first
                val hasRoot = rootExecutor.checkRootAccess()
                if (!hasRoot) {
                    showRootWarningNotification()
                    Toast.makeText(
                        this@MainActivity,
                        "Root access required!",
                        Toast.LENGTH_SHORT
                    ).show()
                    setButtonsEnabled(true)
                    return@launch
                }
                
                // Get selected network interface
                val networkInterface = prefsManager.getNetworkInterface()
                
                AdbLogger.i("Starting ADB with ${ips.size} IPs on $networkInterface")
                
                val result = rootExecutor.startSecureAdb(ips, networkInterface)

                if (result.success) {
                    isAdbActive = true
                    prefsManager.setAdbActive(true)
                    updateUIState()
                    updateTerminalOutput(result.commands)
                    
                    // Add connection log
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
                    
                    // Show notification
                    notificationHelper.showAdbStartedNotification(ips.size, networkInterface)
                    
                    // Start connection monitoring
                    connectionMonitor.startMonitoring()
                    
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.success_started),
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    AdbLogger.e("Failed to start ADB: ${result.error}")
                    
                    // Add error log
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
     * Stops secure ADB
     */
    private fun stopSecureAdb() {
        lifecycleScope.launch {
            // Update UI
            setButtonsEnabled(false)
            
            try {
                AdbLogger.i("Stopping ADB")
                
                val result = rootExecutor.stopSecureAdb()

                if (result.success) {
                    isAdbActive = false
                    prefsManager.setAdbActive(false)
                    updateUIState()
                    updateTerminalOutput(result.commands)
                    
                    // Stop connection monitoring
                    connectionMonitor.stopMonitoring()
                    
                    // Add connection log
                    val log = ConnectionLog(
                        timestamp = System.currentTimeMillis(),
                        ipAddress = "All",
                        action = ConnectionLog.ConnectionAction.ADB_STOPPED,
                        success = true,
                        message = "ADB stopped by user"
                    )
                    prefsManager.addConnectionLog(log)
                    
                    // Show notification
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
     * Updates UI state
     */
    private fun updateUIState() {
        if (isAdbActive) {
            // Active state - Red button
            binding.mainActionButton.apply {
                text = getString(R.string.stop_secure_adb)
                background = ContextCompat.getDrawable(
                    this@MainActivity,
                    R.drawable.bg_button_red
                )
            }

            // Status text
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
            // Passive state - Green button
            binding.mainActionButton.apply {
                text = getString(R.string.start_secure_adb)
                background = ContextCompat.getDrawable(
                    this@MainActivity,
                    R.drawable.bg_button_green
                )
            }

            // Status text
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
     * Updates terminal output
     */
    private fun updateTerminalOutput(commands: List<String>) {
        val formattedOutput = rootExecutor.getFormattedCommands(commands)
        binding.terminalOutput.text = formattedOutput
    }

    /**
     * Enables/disables buttons
     */
    private fun setButtonsEnabled(enabled: Boolean) {
        binding.mainActionButton.isEnabled = enabled
        binding.addIpButton.isEnabled = enabled
        binding.ipAddressInput.isEnabled = enabled
    }

    /**
     * Shows root warning notification (no longer closes app)
     */
    private fun showRootWarningNotification() {
        AlertDialog.Builder(this)
            .setTitle("⚠️ Root Access Required")
            .setMessage(getString(R.string.error_root_required) + "\n\nThis app requires root access to function. Please grant root permission.")
            .setPositiveButton("OK") { dialog, _ ->
                dialog.dismiss()
            }
            .setNegativeButton("Exit") { dialog, _ ->
                dialog.dismiss()
                finish()
            }
            .setCancelable(true)
            .show()
        
        AdbLogger.w("Root access not available")
    }

    /**
     * Shows error dialog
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
     * Request notification permission (Android 13+)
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
     * Toggle debug section
     */
    private fun toggleDebugSection() {
        if (binding.debugSection.visibility == View.GONE) {
            binding.debugSection.visibility = View.VISIBLE
            Toast.makeText(this, "🛠️ Debug menu opened", Toast.LENGTH_SHORT).show()
        } else {
            binding.debugSection.visibility = View.GONE
        }
    }
    
    /**
     * Test notifications
     */
    private fun testNotifications() {
        // Test 1: ADB started notification
        notificationHelper.showAdbStartedNotification(2, "tun0")
        
        // Connection notification after 2 seconds
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            notificationHelper.showConnectionAttemptNotification("100.64.1.1", true)
        }, 2000)
        
        Toast.makeText(this, "🔔 Test notifications sent", Toast.LENGTH_SHORT).show()
    }
    
    /**
     * Show connection logs
     */
    private fun showConnectionLogs() {
        val logs = prefsManager.getConnectionLogs()
        
        if (logs.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("📝 Connection Logs")
                .setMessage("No log records yet.")
                .setPositiveButton("OK", null)
                .show()
            return
        }
        
        val logText = logs.take(20).joinToString("\n\n") { log ->
            log.toReadableString()
        }
        
        AlertDialog.Builder(this)
            .setTitle("📝 Connection Logs (Last 20)")
            .setMessage(logText)
            .setPositiveButton("OK", null)
            .setNegativeButton("Copy") { _, _ ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                val clip = android.content.ClipData.newPlainText("Connection Logs", logText)
                clipboard.setPrimaryClip(clip)
                Toast.makeText(this, "Logs copied", Toast.LENGTH_SHORT).show()
            }
            .show()
    }
    
    /**
     * Verify firewall rules
     */
    private fun verifyFirewallRules() {
        if (!isAdbActive) {
            Toast.makeText(this, "ADB is not active, cannot check rules", Toast.LENGTH_SHORT).show()
            return
        }
        
        lifecycleScope.launch {
            try {
                val ips = prefsManager.getAuthorizedIps()
                val networkInterface = prefsManager.getNetworkInterface()
                
                // Get current rules
                val result = rootExecutor.executeCommands(
                    listOf("iptables -S INPUT | grep \"dport 5555\"")
                )
                
                val rulesText = if (result.success && result.output.isNotEmpty()) {
                    result.output
                } else {
                    "Rule not found!"
                }
                
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("🔒 iptables Rules")
                    .setMessage("Expected:\n- ${ips.size} IP for ACCEPT\n- Interface: $networkInterface\n\nCurrent Rules:\n$rulesText")
                    .setPositiveButton("OK", null)
                    .show()
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }
    
    /**
     * Clear connection logs
     */
    private fun clearConnectionLogs() {
        AlertDialog.Builder(this)
            .setTitle("⚠️ Clear Logs")
            .setMessage("All connection logs will be deleted. Are you sure?")
            .setPositiveButton("Yes") { _, _ ->
                prefsManager.clearConnectionLogs()
                Toast.makeText(this, "🗑️ Logs cleared", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
    
    /**
     * Process connection changes
     */
    private fun handleConnectionChange(ip: String, isConnected: Boolean) {
        if (isConnected) {
            // New connection
            AdbLogger.i("New ADB connection from: $ip")
            
            // Check if authorized IP
            val authorizedIps = prefsManager.getAuthorizedIps()
            val isAuthorized = authorizedIps.any { authorizedIp ->
                ip.startsWith(authorizedIp.substringBefore("/"))
            }
            
            // Show notification
            notificationHelper.showConnectionAttemptNotification(ip, isAuthorized)
            
            // Add log
            val log = ConnectionLog(
                timestamp = System.currentTimeMillis(),
                ipAddress = ip,
                action = if (isAuthorized) 
                    ConnectionLog.ConnectionAction.CONNECTION_ATTEMPT 
                else 
                    ConnectionLog.ConnectionAction.UNAUTHORIZED_ATTEMPT,
                success = isAuthorized,
                message = if (isAuthorized) "Connection accepted" else "Unauthorized connection attempt"
            )
            prefsManager.addConnectionLog(log)
            
            // Show Toast (only for unauthorized connections)
            if (!isAuthorized) {
                runOnUiThread {
                    Toast.makeText(
                        this,
                        "⚠️ Unauthorized connection: $ip",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        } else {
            // Connection lost
            AdbLogger.i("ADB connection closed: $ip")
        }
    }
    
    override fun onDestroy() {
        super.onDestroy()
        // Stop connection monitoring
        connectionMonitor.stopMonitoring()
        // Do nothing when app is closing
        // "Set and forget" principle
        // Note: Notifications will remain active (if ADB is running)
    }
}
