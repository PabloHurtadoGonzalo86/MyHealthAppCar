package com.myhealthappcar.telemetry

import com.myhealthappcar.obd.ObdTimeoutException
import com.myhealthappcar.obd.ObdTransport
import java.io.IOException

/** Anota todo lo que se pide al adaptador y todo lo que contesta, sin cambiar nada de la conversacion. */
class RecordingTransport(
    private val delegate: ObdTransport,
    private val record: (kind: String, data: Map<String, Any?>) -> Unit,
) : ObdTransport {
    private var lastSent: String? = null

    override suspend fun open() = delegate.open()

    override suspend fun send(command: String) {
        lastSent = command
        delegate.send(command)
    }

    override suspend fun readResponse(timeoutMs: Long): String {
        val sent = lastSent
        lastSent = null
        val answer = try {
            delegate.readResponse(timeoutMs)
        } catch (e: ObdTimeoutException) {
            record(KIND, mapOf("tx" to sent, "rx" to null, "error" to "timeout"))
            throw e
        } catch (e: IOException) {
            record(KIND, mapOf("tx" to sent, "rx" to null, "error" to "link"))
            throw e
        }
        record(KIND, mapOf("tx" to sent, "rx" to answer.trim()))
        return answer
    }

    override suspend fun close() = delegate.close()

    private companion object {
        const val KIND = "raw"
    }
}
