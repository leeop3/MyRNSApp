package com.rns.app

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothSocket
import android.os.Bundle
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.util.*
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity(), RNSCallback {
    private val RNODE_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private lateinit var pythonModule: com.chaquo.python.PyObject

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(com.google.android.material.R.layout.abc_action_menu_item_layout)

        // 1. Initialize Python
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(this))
        }
        val py = Python.getInstance()
        pythonModule = py.getModule("rns_backend")

        // 2. Start RNS Engine (using your rns_backend.py function)
        val storagePath = filesDir.absolutePath
        val myHash = pythonModule.callAttr("start_rns", storagePath, this, "AndroidNode")
        Log.d("RNS", "Local Hash: $myHash")

        // 3. Start Bluetooth Bridge to RNode (Replace "RNode" with your device name)
        thread { startBluetoothBridge("RNode") }
    }

    private fun startBluetoothBridge(deviceName: String) {
        try {
            val adapter = BluetoothAdapter.getDefaultAdapter()
            val device = adapter.bondedDevices.find { it.name == deviceName } ?: return
            val btSocket = device.createRfcommSocketToServiceRecord(RNODE_UUID)
            btSocket.connect()
            Log.d("RNS", "Bluetooth Connected to RNode")

            // Python expects the interface at 127.0.0.1:7633
            val serverSocket = ServerSocket(7633)
            
            // Once bridge is ready, tell Python to connect the RNode interface
            // Freq: 868Mhz, BW: 125khz, TX: 20dbm, SF: 7, CR: 5
            pythonModule.callAttr("inject_rnode", 868000000, 125000, 20, 7, 5)

            while (true) {
                val tcpSocket = serverSocket.accept()
                thread { bridge(btSocket.inputStream, tcpSocket.getOutputStream()) }
                thread { bridge(tcpSocket.getInputStream(), btSocket.outputStream) }
            }
        } catch (e: Exception) {
            Log.e("RNS", "Bridge Error: ${e.message}")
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

    // Python Callbacks
    override fun onNewMessage(sender: String, data: String, time: Long, isImg: Boolean, isSent: Boolean, msgHash: String) {
        Log.i("RNS", "Message from $sender: $data")
    }
    override fun onMessageDelivered(msgHash: String) {
        Log.i("RNS", "Delivered: $msgHash")
    }
    override fun onAnnounceReceived(destHash: String) {
        Log.i("RNS", "Discovered: $destHash")
    }
}