package com.vitallog.health.data.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.vitallog.health.data.model.BleConnectionStatus
import com.vitallog.health.data.model.BleDiscoveredDevice
import com.vitallog.health.data.model.BleProfileType
import com.vitallog.health.data.model.LiveBleState
import com.vitallog.health.domain.BleGattMedicalParsers
import com.vitallog.health.domain.ClinicalSignalSimulator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.ArrayDeque
import java.util.UUID

/**
 * Multi-Profile Open BLE GATT Medical Sensor Manager.
 *
 * Supports Polar H10, Garmin HRM, Coospo straps (0x180D), Pulse Oximeters (0x1822),
 * Blood Pressure Monitors (0x1810), Weight Scales (0x181D), Thermometers (0x1809),
 * and Battery Level (0x180F) using a serialized GATT descriptor/read queue so
 * multi-characteristic subscriptions never drop on Android Bluetooth stacks.
 *
 * Also includes a deterministic Clinical Signal Simulator mode for exploring HRV,
 * Poincaré geometry, spectral FFT, and BLE profiles without physical sensors.
 */
class BleMedicalManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(LiveBleState(bluetoothEnabled = isBluetoothAdapterEnabled()))
    val state: StateFlow<LiveBleState> = _state.asStateFlow()

    private val bluetoothAdapter: BluetoothAdapter?
        get() = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    @Volatile
    private var activeGatt: BluetoothGatt? = null
    private var scanJob: Job? = null
    private var simulatorJob: Job? = null
    private var gattOpTimeoutJob: Job? = null
    private var activeScanCallback: ScanCallback? = null

    private sealed interface GattOp {
        data class EnableNotify(val characteristic: BluetoothGattCharacteristic, val preferIndication: Boolean) : GattOp
        data class ReadChar(val characteristic: BluetoothGattCharacteristic) : GattOp
    }

    private val gattOpQueue = ArrayDeque<GattOp>()
    private var gattOpInFlight = false
    private val queueLock = Any()

    fun hasBlePermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun isBluetoothAdapterEnabled(): Boolean =
        runCatching { bluetoothAdapter?.isEnabled == true }.getOrDefault(false)

    fun refreshBluetoothStatus() {
        _state.update { it.copy(bluetoothEnabled = isBluetoothAdapterEnabled()) }
    }

    fun clearRrBuffer() {
        _state.update { it.copy(liveRrBufferMs = emptyList()) }
    }

    @SuppressLint("MissingPermission")
    fun startScan(timeoutMs: Long = 15_000L, unfiltered: Boolean = false) {
        stopSimulator()
        if (!hasBlePermissions()) {
            _state.update { it.copy(statusMessage = "Bluetooth permission required") }
            return
        }
        val adapter = bluetoothAdapter
        val scanner = adapter?.bluetoothLeScanner
        if (adapter == null || !adapter.isEnabled || scanner == null) {
            _state.update {
                it.copy(
                    bluetoothEnabled = false,
                    status = BleConnectionStatus.DISCONNECTED,
                    statusMessage = "Bluetooth is turned off"
                )
            }
            return
        }

        stopScan()

        val filters = if (unfiltered) {
            emptyList()
        } else {
            BleGattMedicalParsers.ALL_MEDICAL_SERVICES.map { uuid ->
                ScanFilter.Builder().setServiceUuid(ParcelUuid(uuid)).build()
            }
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                handleScanResult(result)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { handleScanResult(it) }
            }

            override fun onScanFailed(errorCode: Int) {
                _state.update {
                    it.copy(
                        status = BleConnectionStatus.DISCONNECTED,
                        statusMessage = "BLE scan failed (code $errorCode)"
                    )
                }
            }
        }
        activeScanCallback = callback

        _state.update {
            it.copy(
                bluetoothEnabled = true,
                unfilteredScan = unfiltered,
                status = BleConnectionStatus.SCANNING,
                discoveredDevices = emptyList(),
                statusMessage = if (unfiltered) {
                    "Scanning all nearby BLE devices..."
                } else {
                    "Scanning open BLE medical profiles..."
                }
            )
        }

        runCatching {
            if (filters.isEmpty()) {
                scanner.startScan(null, settings, callback)
            } else {
                scanner.startScan(filters, settings, callback)
            }
        }.onFailure { err ->
            _state.update {
                it.copy(
                    status = BleConnectionStatus.DISCONNECTED,
                    statusMessage = err.message ?: "Scan error"
                )
            }
            return
        }

        scanJob = scope.launch {
            delay(timeoutMs)
            stopScan()
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        val cb = activeScanCallback
        activeScanCallback = null
        if (cb != null && hasBlePermissions()) {
            runCatching { bluetoothAdapter?.bluetoothLeScanner?.stopScan(cb) }
        }
        _state.update { current ->
            if (current.status == BleConnectionStatus.SCANNING) {
                current.copy(status = BleConnectionStatus.DISCONNECTED)
            } else current
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToDevice(address: String) {
        stopScan()
        stopSimulator()
        if (!hasBlePermissions()) {
            _state.update { it.copy(statusMessage = "Bluetooth connect permission required") }
            return
        }
        val device = runCatching { bluetoothAdapter?.getRemoteDevice(address) }.getOrNull()
        if (device == null) {
            _state.update { it.copy(statusMessage = "Device not found") }
            return
        }
        disconnect()
        val devName = runCatching { device.name }.getOrNull().orEmpty().ifBlank { address }
        _state.update {
            it.copy(
                status = BleConnectionStatus.CONNECTING,
                connectedDeviceName = devName,
                connectedDeviceAddress = address,
                statusMessage = "Connecting to $devName..."
            )
        }
        activeGatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        stopSimulator()
        gattOpTimeoutJob?.cancel()
        gattOpTimeoutJob = null
        synchronized(queueLock) {
            gattOpQueue.clear()
            gattOpInFlight = false
        }
        val gatt = activeGatt
        activeGatt = null
        if (gatt != null) {
            runCatching {
                if (hasBlePermissions()) {
                    gatt.disconnect()
                    gatt.close()
                }
            }
        }
        _state.update {
            it.copy(
                status = BleConnectionStatus.DISCONNECTED,
                connectedDeviceName = null,
                connectedDeviceAddress = null,
                activeProfiles = emptySet(),
                batteryLevelPct = null,
                bodySensorLocation = null,
                statusMessage = ""
            )
        }
    }

    /**
     * Starts deterministic physiological demo stream (Polar H10 + SpO2 + BP + Weight + Temp profiles)
     * so users can experience real-time HRV tachogram, Poincaré plot, FFT spectrum, and breathing coherence
     * without requiring physical hardware immediately.
     */
    fun startDemoSimulator(targetRespirationHz: Double = 0.20, baseHrBpm: Double = 58.0) {
        disconnect()
        stopScan()
        val now = System.currentTimeMillis()
        _state.update {
            it.copy(
                status = BleConnectionStatus.SIMULATING,
                connectedDeviceName = "VitalSim Polar-H10 / Multi-GATT",
                connectedDeviceAddress = "SIM:00:18:0D:22:10",
                activeProfiles = BleProfileType.entries.toSet(),
                batteryLevelPct = 94,
                bodySensorLocation = "Chest",
                latestPulseOximeter = ClinicalSignalSimulator.simulatedPulseOximeter(now),
                latestBloodPressure = ClinicalSignalSimulator.simulatedBloodPressure(now),
                latestWeight = ClinicalSignalSimulator.simulatedWeight(now),
                latestTemperature = ClinicalSignalSimulator.simulatedThermometer(now),
                liveRrBufferMs = emptyList(),
                statusMessage = "Clinical Signal Simulator active"
            )
        }

        simulatorJob = scope.launch {
            var elapsedSec = 0.0
            while (isActive) {
                val reading = ClinicalSignalSimulator.nextSimulatedHeartRateTick(
                    elapsedSec = elapsedSec,
                    targetRespirationHz = targetRespirationHz,
                    baseHrBpm = baseHrBpm
                )
                val rr = reading.rrIntervalsMs.firstOrNull() ?: 1000.0
                elapsedSec += rr / 1000.0
                _state.update { cur ->
                    val updatedRr = (cur.liveRrBufferMs + reading.rrIntervalsMs).takeLast(600)
                    cur.copy(
                        latestHeartRate = reading,
                        liveRrBufferMs = updatedRr
                    )
                }
                delay(rr.toLong().coerceIn(450L, 1400L))
            }
        }
    }

    fun stopSimulator() {
        simulatorJob?.cancel()
        simulatorJob = null
        _state.update { current ->
            if (current.status == BleConnectionStatus.SIMULATING) {
                current.copy(
                    status = BleConnectionStatus.DISCONNECTED,
                    connectedDeviceName = null,
                    connectedDeviceAddress = null,
                    activeProfiles = emptySet(),
                    statusMessage = ""
                )
            } else current
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleScanResult(result: ScanResult) {
        val device = result.device ?: return
        val address = device.address ?: return
        val name = runCatching { result.scanRecord?.deviceName ?: device.name }
            .getOrNull().orEmpty().ifBlank { "BLE Medical Sensor" }
        val uuids = result.scanRecord?.serviceUuids.orEmpty()
        val profiles = uuids.mapNotNull { BleGattMedicalParsers.profileForServiceUuid(it.uuid) }.toSet()
        val discovered = BleDiscoveredDevice(
            address = address,
            name = name,
            rssi = result.rssi,
            advertisedProfiles = profiles,
            lastSeenMs = System.currentTimeMillis()
        )
        _state.update { cur ->
            val map = cur.discoveredDevices.associateBy { it.address }.toMutableMap()
            val mergedProfiles = (map[address]?.advertisedProfiles.orEmpty()) + profiles
            map[address] = discovered.copy(advertisedProfiles = mergedProfiles)
            cur.copy(discoveredDevices = map.values.sortedByDescending { it.rssi })
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (gatt != activeGatt) {
                runCatching { gatt.close() }
                return
            }
            if (status != BluetoothGatt.GATT_SUCCESS && newState != BluetoothProfile.STATE_CONNECTED) {
                disconnect()
                _state.update { it.copy(statusMessage = "Disconnected (status $status)") }
                return
            }
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    _state.update {
                        it.copy(
                            status = BleConnectionStatus.CONNECTED,
                            statusMessage = "Discovering GATT services..."
                        )
                    }
                    runCatching { gatt.discoverServices() }
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    disconnect()
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (gatt != activeGatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                _state.update { it.copy(statusMessage = "Service discovery failed ($status)") }
                return
            }
            val foundProfiles = mutableSetOf<BleProfileType>()
            val ops = mutableListOf<GattOp>()

            for (service in gatt.services) {
                BleGattMedicalParsers.profileForServiceUuid(service.uuid)?.let { foundProfiles.add(it) }
                when (service.uuid) {
                    BleGattMedicalParsers.SERVICE_HEART_RATE -> {
                        service.getCharacteristic(BleGattMedicalParsers.CHAR_HEART_RATE_MEASUREMENT)
                            ?.let { ops.add(GattOp.EnableNotify(it, preferIndication = false)) }
                        service.getCharacteristic(BleGattMedicalParsers.CHAR_BODY_SENSOR_LOCATION)
                            ?.let { ops.add(GattOp.ReadChar(it)) }
                    }
                    BleGattMedicalParsers.SERVICE_PULSE_OXIMETER -> {
                        service.getCharacteristic(BleGattMedicalParsers.CHAR_PLX_CONTINUOUS)
                            ?.let { ops.add(GattOp.EnableNotify(it, preferIndication = false)) }
                        service.getCharacteristic(BleGattMedicalParsers.CHAR_PLX_SPOT_CHECK)
                            ?.let { ops.add(GattOp.EnableNotify(it, preferIndication = true)) }
                    }
                    BleGattMedicalParsers.SERVICE_BLOOD_PRESSURE -> {
                        service.getCharacteristic(BleGattMedicalParsers.CHAR_BLOOD_PRESSURE_MEASUREMENT)
                            ?.let { ops.add(GattOp.EnableNotify(it, preferIndication = true)) }
                    }
                    BleGattMedicalParsers.SERVICE_WEIGHT_SCALE -> {
                        service.getCharacteristic(BleGattMedicalParsers.CHAR_WEIGHT_MEASUREMENT)
                            ?.let { ops.add(GattOp.EnableNotify(it, preferIndication = true)) }
                    }
                    BleGattMedicalParsers.SERVICE_HEALTH_THERMOMETER -> {
                        service.getCharacteristic(BleGattMedicalParsers.CHAR_TEMPERATURE_MEASUREMENT)
                            ?.let { ops.add(GattOp.EnableNotify(it, preferIndication = true)) }
                    }
                    BleGattMedicalParsers.SERVICE_BATTERY -> {
                        service.getCharacteristic(BleGattMedicalParsers.CHAR_BATTERY_LEVEL)
                            ?.let { ops.add(GattOp.ReadChar(it)) }
                    }
                }
            }

            _state.update {
                it.copy(
                    activeProfiles = foundProfiles,
                    statusMessage = "Connected (${foundProfiles.size} medical profile(s))"
                )
            }
            synchronized(queueLock) {
                gattOpQueue.clear()
                gattOpQueue.addAll(ops)
                gattOpInFlight = false
            }
            drainGattQueue(gatt)
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (gatt != activeGatt) return
            if (status == BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION || status == BluetoothGatt.GATT_INSUFFICIENT_ENCRYPTION) {
                _state.update { it.copy(statusMessage = "Sensor requires Bluetooth pairing / bonding") }
            }
            markOpDoneAndContinue(gatt)
        }

        @Deprecated("Legacy API <33 callback")
        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (gatt != activeGatt) return
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && status == BluetoothGatt.GATT_SUCCESS) {
                @Suppress("DEPRECATION")
                val bytes = characteristic.value ?: ByteArray(0)
                handleCharacteristicPayload(characteristic.uuid, bytes)
            }
            markOpDoneAndContinue(gatt)
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            if (gatt != activeGatt) return
            if (status == BluetoothGatt.GATT_SUCCESS) {
                handleCharacteristicPayload(characteristic.uuid, value)
            }
            markOpDoneAndContinue(gatt)
        }

        @Deprecated("Legacy API <33 callback")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (gatt != activeGatt) return
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                val bytes = characteristic.value ?: return
                handleCharacteristicPayload(characteristic.uuid, bytes)
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (gatt != activeGatt) return
            handleCharacteristicPayload(characteristic.uuid, value)
        }
    }

    private fun markOpDoneAndContinue(gatt: BluetoothGatt) {
        gattOpTimeoutJob?.cancel()
        gattOpTimeoutJob = null
        synchronized(queueLock) {
            gattOpInFlight = false
        }
        if (gatt == activeGatt) {
            drainGattQueue(gatt)
        }
    }

    @SuppressLint("MissingPermission")
    private fun drainGattQueue(gatt: BluetoothGatt) {
        val next = synchronized(queueLock) {
            if (gattOpInFlight || gattOpQueue.isEmpty()) return
            gattOpInFlight = true
            gattOpQueue.removeFirst()
        }
        val initiated = when (next) {
            is GattOp.ReadChar -> runCatching { gatt.readCharacteristic(next.characteristic) }.getOrDefault(false)
            is GattOp.EnableNotify -> {
                runCatching {
                    val props = next.characteristic.properties
                    val canIndicate = (props and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                    val canNotify = (props and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
                    val useIndication = when {
                        next.preferIndication && canIndicate -> true
                        !next.preferIndication && canNotify -> false
                        canIndicate -> true
                        canNotify -> false
                        else -> next.preferIndication
                    }
                    gatt.setCharacteristicNotification(next.characteristic, true)
                    val cccd = next.characteristic.getDescriptor(BleGattMedicalParsers.DESCRIPTOR_CCCD)
                        ?: return@runCatching false
                    val value = if (useIndication) {
                        BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    } else {
                        BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        gatt.writeDescriptor(cccd, value) == BluetoothStatusCodes.SUCCESS
                    } else {
                        @Suppress("DEPRECATION")
                        cccd.value = value
                        @Suppress("DEPRECATION")
                        gatt.writeDescriptor(cccd)
                    }
                }.getOrDefault(false)
            }
        }
        if (!initiated) {
            markOpDoneAndContinue(gatt)
        } else {
            gattOpTimeoutJob?.cancel()
            gattOpTimeoutJob = scope.launch {
                delay(3_000L)
                markOpDoneAndContinue(gatt)
            }
        }
    }

    private fun handleCharacteristicPayload(uuid: UUID, bytes: ByteArray) {
        when (uuid) {
            BleGattMedicalParsers.CHAR_HEART_RATE_MEASUREMENT -> {
                val parsed = BleGattMedicalParsers.parseHeartRateMeasurement(bytes) ?: return
                _state.update { cur ->
                    val appended = if (parsed.rrIntervalsMs.isNotEmpty()) {
                        (cur.liveRrBufferMs + parsed.rrIntervalsMs).takeLast(1200)
                    } else {
                        cur.liveRrBufferMs
                    }
                    cur.copy(latestHeartRate = parsed, liveRrBufferMs = appended)
                }
            }
            BleGattMedicalParsers.CHAR_BODY_SENSOR_LOCATION -> {
                val loc = BleGattMedicalParsers.parseBodySensorLocation(bytes) ?: return
                _state.update { it.copy(bodySensorLocation = loc) }
            }
            BleGattMedicalParsers.CHAR_PLX_SPOT_CHECK -> {
                val parsed = BleGattMedicalParsers.parsePlxSpotCheck(bytes) ?: return
                _state.update { it.copy(latestPulseOximeter = parsed) }
            }
            BleGattMedicalParsers.CHAR_PLX_CONTINUOUS -> {
                val parsed = BleGattMedicalParsers.parsePlxContinuous(bytes) ?: return
                _state.update { it.copy(latestPulseOximeter = parsed) }
            }
            BleGattMedicalParsers.CHAR_BLOOD_PRESSURE_MEASUREMENT -> {
                val parsed = BleGattMedicalParsers.parseBloodPressureMeasurement(bytes) ?: return
                _state.update { it.copy(latestBloodPressure = parsed) }
            }
            BleGattMedicalParsers.CHAR_WEIGHT_MEASUREMENT -> {
                val parsed = BleGattMedicalParsers.parseWeightMeasurement(bytes) ?: return
                _state.update { it.copy(latestWeight = parsed) }
            }
            BleGattMedicalParsers.CHAR_TEMPERATURE_MEASUREMENT -> {
                val parsed = BleGattMedicalParsers.parseTemperatureMeasurement(bytes) ?: return
                _state.update { it.copy(latestTemperature = parsed) }
            }
            BleGattMedicalParsers.CHAR_BATTERY_LEVEL -> {
                val pct = BleGattMedicalParsers.parseBatteryLevel(bytes) ?: return
                _state.update { it.copy(batteryLevelPct = pct) }
            }
        }
    }
}
