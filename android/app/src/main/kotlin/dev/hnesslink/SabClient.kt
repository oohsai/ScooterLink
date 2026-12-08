package dev.hnesslink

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
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

class GattError(message: String) : Exception(message)

/**
 * Connects to the bike's Bluetooth unit, runs the RoadSync security handshake and button
 * assignments, then reports every handlebar button byte. Port of the iOS SABClient.
 *
 * Android allows one GATT operation at a time, so every read/write/subscribe goes through
 * [opLock] and waits for its callback.
 */
@SuppressLint("MissingPermission")
class SabClient(
    private val context: Context,
    private val scope: CoroutineScope,
    private val store: Store,
    private val onButtonByte: (Int) -> Unit,
) {
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter
    private var gatt: BluetoothGatt? = null
    private var device: BluetoothDevice? = null
    private var flow: Job? = null
    private var scanTimeout: Job? = null
    private var scanning = false
    private var userDisconnected = false
    private var characteristics: Map<UUID, BluetoothGattCharacteristic> = emptyMap()
    private var requestId = 0
    private val opLock = Mutex()

    @Volatile private var discoveryWaiter: CompletableDeferred<Unit>? = null
    @Volatile private var mtuWaiter: CompletableDeferred<Int>? = null
    @Volatile private var readWaiter: CompletableDeferred<ByteArray>? = null
    @Volatile private var writeWaiter: CompletableDeferred<Unit>? = null
    @Volatile private var descriptorWaiter: CompletableDeferred<Unit>? = null
    @Volatile private var bondWaiter: CompletableDeferred<Boolean>? = null
    private val assignmentResults = Channel<ByteArray>(Channel.UNLIMITED)

    private var phase: Phase
        get() = AppState.phase.value
        set(v) { AppState.phase.value = v }

    private val bondReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val d = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
            if (d.address != device?.address) return
            when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)) {
                BluetoothDevice.BOND_BONDED -> bondWaiter?.complete(true)
                BluetoothDevice.BOND_NONE -> bondWaiter?.complete(false)
            }
        }
    }

    init {
        context.registerReceiver(bondReceiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED), Context.RECEIVER_EXPORTED)
    }

    fun close() {
        runCatching { context.unregisterReceiver(bondReceiver) }
        userDisconnected = true
        flow?.cancel()
        gatt?.close()
        gatt = null
    }

    // MARK: Scanning

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName ?: result.device.name
            val uuids = result.scanRecord?.serviceUuids.orEmpty().map { it.uuid }
            val honda = (name ?: "").contains("honda", ignoreCase = true) ||
                uuids.any { it in Sab.customServices || it == Sab.DFU_SERVICE }
            if (name == null && !honda) return
            val found = ScannedDevice(result.device.address, name ?: "Unnamed", result.rssi, honda,
                result.device.bondState == BluetoothDevice.BOND_BONDED)
            AppState.devices.value = AppState.devices.value.filter { it.address != found.address } + found
        }

        override fun onScanFailed(errorCode: Int) = note("Scan failed (code $errorCode)", true)
    }

    private fun bondedHondaDevices(): List<ScannedDevice> =
        adapter?.bondedDevices.orEmpty()
            .filter { (it.name ?: "").contains("honda", ignoreCase = true) }
            .map { ScannedDevice(it.address, it.name ?: "Honda", 0, true, true) }

    fun startScan() {
        val scanner = adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
        if (scanner == null) { note("Bluetooth is off", true); return }
        AppState.devices.value = bondedHondaDevices()
        scanning = true
        phase = Phase.SCANNING
        scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCallback)
        note("Scanning. Turn the ignition on and keep the phone close to the bike.")
        scanTimeout?.cancel()
        scanTimeout = scope.launch { delay(30_000); stopScan() }
    }

    fun stopScan() {
        if (!scanning) return
        scanning = false
        adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        if (phase == Phase.SCANNING) phase = Phase.IDLE
    }

    // MARK: Public actions

    /** [direct] = the bike is nearby now; otherwise leave a pending background connect. */
    fun connect(address: String, direct: Boolean) {
        val dev = adapter?.getRemoteDevice(address) ?: run { note("Bluetooth is not available", true); return }
        stopScan()
        userDisconnected = false
        flow?.cancel()
        gatt?.close()
        device = dev
        store.lastAddress = address
        AppState.deviceName.value = dev.name
        phase = if (direct) Phase.CONNECTING else Phase.WAITING
        note(if (direct) "Connecting to ${dev.name ?: "bike"}…" else "Waiting for ${dev.name ?: "the bike"} (ignition on)")
        gatt = dev.connectGatt(context, !direct, callback, BluetoothDevice.TRANSPORT_LE)
    }

    fun autoConnect() {
        if (phase == Phase.READY || phase == Phase.CONNECTING || phase == Phase.WAITING) return
        val address = store.lastAddress
        if (address == null) {
            note("No bike saved yet. Open Diagnostics → Devices and pick it.")
            return
        }
        connect(address, direct = false)
    }

    fun reconnect() {
        val address = store.lastAddress ?: run { note("No bike saved yet. Scan first.", true); return }
        disconnect()
        scope.launch { delay(800); connect(address, direct = true) }
    }

    fun disconnect() {
        userDisconnected = true
        flow?.cancel()
        gatt?.disconnect()
    }

    fun forgetKey() {
        val address = device?.address ?: store.lastAddress ?: run { note("Connect once first.", true); return }
        store.deleteKey(address)
        note("Forgot the saved key for this bike.")
    }

    /** Asks the dash to switch to phone mode (0x0A). Harmless on the PCX; unverified on the H'ness. */
    fun requestPhoneScreen() {
        scope.launch {
            try {
                val c = characteristics[Sab.Data.controlPoint] ?: throw GattError("not connected")
                requestId = (requestId + 1) and 0xFF
                val cmd = byteArrayOf(Sab.Data.REQUEST_SAB_MODE.toByte(), requestId.toByte())
                write(c, cmd)
                note("Sent REQUEST_SAB_MODE ${cmd.hex()}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                note("REQUEST_SAB_MODE failed: ${e.message}", true)
            }
        }
    }

    /** Sends one confirmed display probe to Data.ControlPoint; the bike's receipt is logged as it arrives. */
    fun sendProbe(probe: Probe) {
        scope.launch {
            try {
                val c = characteristics[Sab.Data.controlPoint] ?: throw GattError("not connected")
                requestId = (requestId + 1) and 0xFF
                val bytes = probe.build(requestId)
                note("PROBE '${probe.title}': sending ${bytes.hex()}")
                write(c, bytes)
                AppState.fact("probe.${probe.id}", "sent ${bytes.hex()}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                note("Probe failed: ${e.message}", true)
            }
        }
    }

    // MARK: Connection flow

    private suspend fun runFlow(g: BluetoothGatt) {
        try {
            AppState.facts.value = emptyMap()
            ensureBond(g.device)
            requestMtu(g)
            discover(g)
            dumpAll(g)
            phase = Phase.SECURING
            secure(g.device.address)
            phase = Phase.ASSIGNING
            assign()
            subscribe()
            phase = Phase.READY
            note("✅ Ready. Press the handlebar buttons and watch Diagnostics → Buttons.")
            if (AppState.settings.value.requestPhoneScreen) requestPhoneScreen()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            phase = Phase.FAILED
            note("Stopped: ${e.message}", true)
        }
    }

    private suspend fun ensureBond(d: BluetoothDevice) {
        if (d.bondState == BluetoothDevice.BOND_BONDED) return
        phase = Phase.BONDING
        note("Not paired at Android level yet: accept the pairing prompt.")
        val waiter = CompletableDeferred<Boolean>()
        bondWaiter = waiter
        if (d.bondState != BluetoothDevice.BOND_BONDING && !d.createBond()) throw GattError("could not start pairing")
        val ok = withTimeoutOrNull(60_000) { waiter.await() } ?: false
        bondWaiter = null
        if (!ok) throw GattError("Android pairing was not accepted (try again, or Forget the bike in Bluetooth settings first)")
        note("Paired with Android")
    }

    private suspend fun requestMtu(g: BluetoothGatt) {
        phase = Phase.CONNECTING
        val waiter = CompletableDeferred<Int>()
        mtuWaiter = waiter
        if (!g.requestMtu(512)) { note("MTU request not started; using the default"); return }
        val mtu = withTimeoutOrNull(5_000) { waiter.await() }
        note(if (mtu != null) "MTU $mtu" else "No MTU answer; using the default")
    }

    private suspend fun discover(g: BluetoothGatt) {
        characteristics = emptyMap()
        val waiter = CompletableDeferred<Unit>()
        discoveryWaiter = waiter
        if (!g.discoverServices()) throw GattError("could not start service discovery")
        await("service discovery", 20_000, waiter)
        val map = mutableMapOf<UUID, BluetoothGattCharacteristic>()
        for (service in g.services) {
            note("Service ${Sab.name(service.uuid)}")
            for (c in service.characteristics) {
                note("   • ${Sab.name(c.uuid)} [${props(c.properties)}]")
                // The HID service is owned by Android and has duplicate UUIDs: never touch it.
                if (service.uuid != Sab.HID_SERVICE) map.putIfAbsent(c.uuid, c)
            }
        }
        characteristics = map
        val missing = listOf(Sab.Security.controlPoint, Sab.Assignment.control, Sab.Data.buttons).filter { it !in map }
        if (missing.isNotEmpty()) {
            throw GattError("this device is missing RoadSync characteristics: ${missing.joinToString { Sab.name(it) }}")
        }
    }

    /** Reads every readable characteristic once, for the survey report. Never writes. */
    private suspend fun dumpAll(g: BluetoothGatt) {
        val entries = mutableListOf<DumpEntry>()
        val info = linkedMapOf<String, String>()
        for (service in g.services) {
            for (c in service.characteristics) {
                val readable = c.properties and BluetoothGattCharacteristic.PROPERTY_READ != 0
                var value: String? = null
                var why: String? = null
                when {
                    service.uuid == Sab.HID_SERVICE -> why = "skipped: Android-owned HID service"
                    c.uuid == Sab.Security.dataSource -> why = "skipped: protocol-sensitive (only read after the key exchange)"
                    !readable -> Unit
                    else -> try {
                        value = read(c).hex()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        why = "read failed: ${e.message}"
                    }
                }
                entries += DumpEntry(Sab.name(service.uuid), Sab.name(c.uuid), c.uuid.toString(), props(c.properties), value, why)
                val vehicle = Sab.VehicleInfo.characteristics.firstOrNull { it.first == c.uuid }
                if (vehicle != null && value != null) {
                    info[vehicle.second] = value
                    note("Vehicle ${vehicle.second}: $value")
                }
            }
        }
        AppState.gattDump.value = entries
        AppState.vehicleInfo.value = info
        note("Survey: read ${entries.count { it.value != null }} of ${entries.size} characteristics")
    }

    private suspend fun secure(address: String) {
        val status = characteristics[Sab.Security.status]
        val control = characteristics[Sab.Security.controlPoint] ?: throw GattError("security service incomplete")
        val source = characteristics[Sab.Security.dataSource] ?: throw GattError("security service incomplete")
        val statusValue = status?.let { read(it) } ?: byteArrayOf(0)
        val alreadyKeyed = statusValue.contentEquals(byteArrayOf(1))
        note("Security status: ${statusValue.hex()}${if (alreadyKeyed) " (bike already holds a key)" else " (no key yet)"}")
        AppState.fact("security.status", "${statusValue.hex()} (${if (alreadyKeyed) "bike holds a key" else "no key"})")

        var key = store.key(address)
        if (alreadyKeyed && key != null) AppState.fact("security.keyExchange", "skipped: reused the saved key")
        if (alreadyKeyed && key == null) {
            AppState.fact("security.keyExchange", "blocked: bike holds a key from another phone/app")
            throw GattError(
                "The bike already holds a key from another phone/app (RoadSync). Delete the phone pairing " +
                    "in the bike's Bluetooth menu, switch the ignition off and on, then reconnect.",
            )
        }
        if (!alreadyKeyed) {
            if (key != null) { store.deleteKey(address); note("Bike has no key: discarded the old saved one") }
            note("Key exchange: generating RSA-1024 key…")
            val pair = SabCrypto.makeRsaKey()
            write(control, SabCrypto.secureExchangeCommand(pair.public))
            val response = read(source)
            note("Exchange answer: ${response.size} bytes")
            val newKey = SabCrypto.aesKeyFromExchangeResponse(response, pair.private)
            store.saveKey(address, newKey)
            key = newKey
            note("🔑 Got and saved the bike's key")
            AppState.fact("security.keyExchange", "performed: RSA-1024 request answered with a valid AES key")
        }
        val aesKey = key ?: throw GattError("no key")
        write(control, SabCrypto.validationCommand(aesKey))
        val answer = read(source)
        try {
            val increment = SabCrypto.checkValidationResponse(answer, aesKey)
            note("🔓 Key validated (increment $increment)")
            AppState.fact("security.validation", "ok (increment $increment)")
        } catch (e: SabException) {
            note("Validation answer: ${answer.hex()}", true)
            AppState.fact("security.validation", "FAILED: ${e.message}; answer ${answer.hex()}")
            throw e
        }
    }

    private suspend fun assign() {
        val control = characteristics[Sab.Assignment.control] ?: return
        setNotify(control)
        var failures = 0
        val registrations = Assignments.all(AppState.settings.value.registerColours)
        for (bytes in registrations) {
            drain()
            write(control, bytes)
            val result = withTimeoutOrNull(3_000) { assignmentResults.receive() }
                ?: throw GattError("no answer to assignment ${bytes.hex()}")
            val failed = Assignments.isFailure(result)
            if (failed) failures++
            note("Assign ${bytes.hex()} → ${Assignments.describeResult(result)}", failed)
        }
        drain()
        write(control, Sab.Assignment.END)
        val end = withTimeoutOrNull(3_000) { assignmentResults.receive() }
        note(if (end != null) "Assignments end: ${end.hex()}" else "No end notification (continuing)")
        if (failures > 0) note("$failures assignment(s) failed; buttons may still work", true)
        AppState.fact("assignments", "${registrations.size - failures} accepted, $failures refused of ${registrations.size}" +
            (if (end != null) "; end answered ${end.hex()}" else "; end not answered"))
    }

    private fun drain() { while (assignmentResults.tryReceive().isSuccess) { /* discard stale results */ } }

    private suspend fun subscribe() {
        val explore = AppState.settings.value.explore
        val wanted = mutableListOf(Sab.Data.buttons, Sab.Data.controlPoint, Sab.BATTERY_LEVEL)
        if (explore) {
            for ((uuid, c) in characteristics) {
                val service = c.service?.uuid
                if (service == Sab.DFU_SERVICE || service == Sab.Security.service || uuid == Sab.Assignment.control) continue
                if (uuid !in wanted && c.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) {
                    wanted += uuid
                }
            }
        }
        for (uuid in wanted) {
            val c = characteristics[uuid] ?: continue
            if (c.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) == 0) continue
            try {
                setNotify(c)
                note("Listening to ${Sab.name(uuid)}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                note("Could not listen to ${Sab.name(uuid)}: ${e.message}", uuid == Sab.Data.buttons)
                if (uuid == Sab.Data.buttons) throw e
            }
        }
    }

    // MARK: Async GATT helpers (one operation at a time)

    private suspend fun <T> await(what: String, timeoutMs: Long, d: Deferred<T>): T =
        withTimeoutOrNull(timeoutMs) { d.await() } ?: throw GattError("timed out: $what")

    private suspend fun read(c: BluetoothGattCharacteristic): ByteArray = opLock.withLock {
        val g = gatt ?: throw GattError("not connected")
        val waiter = CompletableDeferred<ByteArray>()
        readWaiter = waiter
        if (!g.readCharacteristic(c)) throw GattError("read ${Sab.name(c.uuid)} did not start")
        await("read ${Sab.name(c.uuid)}", 20_000, waiter)
    }

    private suspend fun write(c: BluetoothGattCharacteristic, data: ByteArray): Unit = opLock.withLock {
        val g = gatt ?: throw GattError("not connected")
        val props = c.properties
        val noResponse = props and BluetoothGattCharacteristic.PROPERTY_WRITE == 0 &&
            props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
        val type = if (noResponse) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        val waiter = CompletableDeferred<Unit>()
        writeWaiter = waiter
        val rc = g.writeCharacteristic(c, data, type)
        if (rc != BluetoothStatusCodes.SUCCESS) throw GattError("write ${Sab.name(c.uuid)} did not start (code $rc)")
        if (noResponse) {
            // Some stacks never call back for write-without-response: don't stall the flow on it.
            withTimeoutOrNull(2_000) { waiter.await() } ?: note("no write callback for ${Sab.name(c.uuid)} (continuing)")
        } else {
            await("write ${Sab.name(c.uuid)}", 20_000, waiter)
        }
    }

    private suspend fun setNotify(c: BluetoothGattCharacteristic): Unit = opLock.withLock {
        val g = gatt ?: throw GattError("not connected")
        if (!g.setCharacteristicNotification(c, true)) throw GattError("cannot enable notifications on ${Sab.name(c.uuid)}")
        val cccd = c.getDescriptor(Sab.CCCD) ?: throw GattError("no CCCD on ${Sab.name(c.uuid)}")
        val value = if (c.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0)
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        val waiter = CompletableDeferred<Unit>()
        descriptorWaiter = waiter
        val rc = g.writeDescriptor(cccd, value)
        if (rc != BluetoothStatusCodes.SUCCESS) throw GattError("subscribe ${Sab.name(c.uuid)} did not start (code $rc)")
        await("subscribe ${Sab.name(c.uuid)}", 20_000, waiter)
    }

    private fun failAllWaiters(reason: String) {
        val e = GattError(reason)
        discoveryWaiter?.completeExceptionally(e)
        mtuWaiter?.completeExceptionally(e)
        readWaiter?.completeExceptionally(e)
        writeWaiter?.completeExceptionally(e)
        descriptorWaiter?.completeExceptionally(e)
        bondWaiter?.complete(false)
    }

    // MARK: GATT callbacks

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> scope.launch { onConnected(g) }
                BluetoothProfile.STATE_DISCONNECTED -> scope.launch { onDisconnected(g, status) }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            discoveryWaiter?.settle(status, "service discovery", Unit)
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            mtuWaiter?.complete(mtu)
        }

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            readWaiter?.settle(status, "read ${Sab.name(c.uuid)}", value)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            writeWaiter?.settle(status, "write ${Sab.name(c.uuid)}", Unit)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            descriptorWaiter?.settle(status, "subscribe ${Sab.name(d.characteristic.uuid)}", Unit)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            scope.launch { onNotification(c.uuid, value) }
        }
    }

    private fun <T> CompletableDeferred<T>.settle(status: Int, what: String, value: T) {
        if (status == BluetoothGatt.GATT_SUCCESS) complete(value)
        else completeExceptionally(GattError("$what failed: ${statusName(status)}"))
    }

    private fun onConnected(g: BluetoothGatt) {
        note("Connected")
        flow?.cancel()
        flow = scope.launch { runFlow(g) }
    }

    private suspend fun onDisconnected(g: BluetoothGatt, status: Int) {
        flow?.cancel()
        failAllWaiters("disconnected")
        characteristics = emptyMap()
        AppState.battery.value = null
        if (phase != Phase.FAILED || userDisconnected) phase = Phase.IDLE
        note("Disconnected (${statusName(status)})", status != BluetoothGatt.GATT_SUCCESS && status != 19)
        if (userDisconnected) {
            g.close()
            if (gatt === g) gatt = null
            return
        }
        // Ignition off: keep a pending connect so the bike is picked up again next ride.
        val dev = device ?: return
        if (status == 133) {
            g.close()
            delay(1_500)
            if (!userDisconnected) gatt = dev.connectGatt(context, true, callback, BluetoothDevice.TRANSPORT_LE)
        } else {
            delay(500)
            if (!userDisconnected) g.connect()
        }
        if (!userDisconnected) {
            phase = Phase.WAITING
            note("Will reconnect when the bike is back")
        }
    }

    private fun onNotification(uuid: UUID, value: ByteArray) {
        when (uuid) {
            Sab.Data.buttons -> {
                val code = value.firstOrNull()?.toInt()?.and(0xFF) ?: return
                note("🔘 BUTTON ${Function.fromCode(code)?.label ?: "unknown"} (${value.hex()})")
                onButtonByte(code)
            }
            Sab.Assignment.control -> assignmentResults.trySend(value)
            Sab.BATTERY_LEVEL -> AppState.battery.value = value.firstOrNull()?.toInt()?.and(0xFF)
            Sab.Data.controlPoint -> note("⇠ Data.ControlPoint: ${value.hex()} (${describeReceipt(value)})")
            else -> note("⇠ ${Sab.name(uuid)}: ${value.hex()}")
        }
    }

    private fun note(text: String, error: Boolean = false) = AppState.note(text, error)

    private fun statusName(status: Int): String = when (status) {
        0 -> "ok"
        5 -> "insufficient authentication (5)"
        8 -> "connection timeout (8)"
        15 -> "insufficient encryption (15)"
        19 -> "bike disconnected (19)"
        133 -> "GATT error (133)"
        137 -> "authentication failed (137)"
        else -> "status $status"
    }

    private fun props(p: Int): String = buildList {
        if (p and BluetoothGattCharacteristic.PROPERTY_READ != 0) add("read")
        if (p and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) add("write")
        if (p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) add("write-nr")
        if (p and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) add("notify")
        if (p and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) add("indicate")
    }.joinToString(",")
}
