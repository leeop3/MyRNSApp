package com.rns.app

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothSocket
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.*
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {
    private val RNODE_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // 1. Connect to Bluetooth RNode (Replace with your RNode's Name)
        thread { startBluetoothBridge("RNode") }
    }

    private fun startBluetoothBridge(deviceName: String) {
        val adapter = BluetoothAdapter.getDefaultAdapter()
        val device = adapter.bondedDevices.find { it.name == deviceName }
        
        device?.let {
            val btSocket = it.createRfcommSocketToServiceRecord(RNODE_UUID)
            btSocket.connect()
            
            // 2. Start Local TCP Server on 7633 for Python
            val serverSocket = ServerSocket(7633)
            while (true) {
                val tcpSocket = serverSocket.accept()
                
                // 3. Bridge the data streams
                thread { bridgeStreams(btSocket.inputStream, tcpSocket.getOutputStream()) }
                thread { bridgeStreams(tcpSocket.getInputStream(), btSocket.outputStream) }
            }
        }
    }

    private fun bridgeStreams(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(1024)
        while (true) {
            val bytes = input.read(buffer)
            if (bytes == -1) break
            output.write(buffer, 0, bytes)
            output.flush()
        }
    }
}