package com.rns.app

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import com.chaquo.python.PyException
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.util.*
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity(), RNSCallback {
    private val RNODE_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private var pythonModule: com.chaquo.python.PyObject? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(com.google.android.material.R.layout.abc_action_menu_item_layout)

        // Request Permissions for Android 12+ (Bluetooth Connect/Scan)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ActivityCompat.requestPermissions(this, 
                arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.ACCESS_FINE_LOCATION), 1)
        }

        try {
            if (!Python.isStarted()) {
                Python.start(AndroidPlatform(this))
            }
            val py = Python.getInstance()
            pythonModule = py.getModule("rns_backend")

            val storagePath = filesDir.absolutePath
            val myHash = pythonModule?.callAttr("start_rns", storagePath, this, "AndroidNode")
            Log.d("RNS", "Node Started. Hash: $myHash")

            // Start Bluetooth Bridge in background
            thread { startBluetoothBridge("RNode") }

        } catch (e: PyException) {
            Log.e("RNS_ERROR", "Python Logic Error: " + e.message)
        } catch (e: Exception) {
            Log.e("RNS_ERROR", "Initialization Error: " + e.message)
        }
    }

    private fun startBluetoothBridge(deviceName: String) {
        try {
            val adapter = BluetoothAdapter.getDefaultAdapter()
            if (adapter == null) return

            // Permission Check
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && 
                ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                Log.e("RNS", "Bluetooth Permission Denied")
                return
            }

            val device = adapter.bondedDevices.find { it.name == deviceName }
            if (device == null) {
                Log.e("RNS", "Device '$deviceName' not found. Pair it first!")
                return
            }

            val btSocket = device.createRfcommSocketToServiceRecord(RNODE_UUID)
            btSocket.connect()
            Log.d("RNS", "BT Connected to RNode")
            
            val serverSocket = ServerSocket(7633)
            
            // Connect RNS to the local bridge
            pythonModule?.callAttr("inject_rnode", 868000000, 125000, 20, 7, 5)

            while (true) {
                val tcpSocket = serverSocket.accept()
                thread { bridge(btSocket.inputStream, tcpSocket.getOutputStream()) }
                thread { bridge(tcpSocket.getInputStream(), btSocket.outputStream) }
            }
        } catch (e: Exception) {
            Log.e("RNS_ERROR", "Bridge Failure: ${e.message}")
        }
    }

    private fun bridge(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(2048)
        try {
            while (true) {
                val bytes = input.read(buffer)
                if (bytes <= 0) break
                output.write(buffer, 0, bytes)
                output.flush()
            }
        } catch (e: Exception) {}
    }

    // Callbacks required by RNSCallback interface
    override fun onNewMessage(sender: String, data: String, time: Long, isImg: Boolean, isSent: Boolean, msgHash: String) {
        Log.i("RNS", "New Message from $sender")
    }
    override fun onMessageDelivered(msgHash: String) {}
    override fun onAnnounceReceived(destHash: String) {
        Log.i("RNS", "Announce from $destHash")
    }
}