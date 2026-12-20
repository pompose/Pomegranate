package com.chow.pomegranate.service.electricity

import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

internal fun tlsMailConnection(host: String, port: Int): MeterMailConnection {
    val raw = Socket()
    try {
        raw.connect(InetSocketAddress(host, port), 8_000)
        raw.soTimeout = 8_000
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val socket = factory.createSocket(raw, host, port, true) as SSLSocket
        socket.sslParameters = socket.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
        socket.startHandshake()
        val input = socket.inputStream.bufferedReader(Charsets.US_ASCII)
        val output = socket.outputStream.bufferedWriter(Charsets.US_ASCII)
        return object : MeterMailConnection {
            override fun readLine(): String? = input.readLine()
            override fun writeLine(line: String): Boolean {
                output.write(line + "\r\n")
                output.flush()
                return true
            }
            override fun close() = socket.close()
        }
    } catch (e: Exception) {
        raw.close()
        throw e
    }
}
