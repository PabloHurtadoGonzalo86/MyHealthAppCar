package com.myhealthappcar.ui

import com.myhealthappcar.diag.HealthModel
import com.myhealthappcar.diag.UiMapper
import com.myhealthappcar.obd.Dtc
import com.myhealthappcar.ui.model.EcuStatus

/**
 * Informe de texto plano del ultimo diagnostico, para compartirlo (p. ej. con un taller). Solo contiene lo leido:
 * lo no verificado se indica como tal y, en modo demo, el informe lo dice en la primera linea.
 */
fun AppCore.reportText(nowMillis: Long): String = buildString {
    appendLine("MyHealthAppCar · informe de diagnóstico")
    if (demoMode) appendLine("¡DATOS SIMULADOS (modo demo)! No describen ningún coche real.")
    appendLine(UiMapper.lastScanText(lastScanAtMillis, nowMillis))
    snapshot.vin?.let { appendLine("VIN: $it") }
    val score = HealthModel.score(snapshot)
    appendLine("Salud orientativa: ${score.score?.let { "$it / 100" } ?: "—"} (${score.label})")
    appendLine()
    appendLine("Sistemas:")
    HealthModel.systems(snapshot).forEach { appendLine("- ${it.title}: ${it.value} [${it.level.name}]") }
    appendLine()
    appendCodes("Códigos almacenados", snapshot.stored)
    appendCodes("Códigos pendientes", snapshot.pending)
    appendCodes("Códigos permanentes", snapshot.permanent)
    val entries = UiMapper.escaneo(scanEntries, running = false, progressPercent = 100).rows
    if (entries.isNotEmpty()) {
        appendLine()
        appendLine("Centralitas:")
        entries.forEach { row ->
            val state = when (row.status) {
                EcuStatus.RESPONDIO -> row.faultCount?.let { "respondió, $it códigos" } ?: "respondió"
                EcuStatus.SIN_RESPUESTA -> "sin respuesta"
                EcuStatus.NO_VERIFICADO -> "no verificado (fuera del alcance de OBD estándar)"
            }
            appendLine("- ${row.name} (${row.address}): $state")
        }
    }
    appendLine()
    appendLine("Generado por MyHealthAppCar. La puntuación es orientativa y no sustituye a un taller.")
}

private fun StringBuilder.appendCodes(title: String, list: List<Dtc>?) {
    when {
        list == null -> appendLine("$title: sin respuesta del coche")
        list.isEmpty() -> appendLine("$title: ninguno")
        else -> appendLine("$title: ${list.joinToString(", ") { it.code }}")
    }
}
