package com.myhealthappcar.ui

import com.myhealthappcar.diag.CodesGap
import com.myhealthappcar.diag.HealthModel
import com.myhealthappcar.diag.UiMapper
import com.myhealthappcar.obd.Dtc
import com.myhealthappcar.ui.model.EcuStatus
import com.myhealthappcar.ui.model.HealthLevel

/**
 * Informe de texto plano del ultimo diagnostico, para compartirlo (p. ej. con un taller). Solo contiene lo leido:
 * lo no verificado se indica como tal y, en modo demo, el informe lo dice en la primera linea.
 */
fun AppCore.reportText(nowMillis: Long): String = buildString {
    appendLine("MyHealthAppCar · informe de diagnóstico")
    if (demoMode) appendLine("¡DATOS SIMULADOS (modo demo)! No describen ningún coche real.")
    appendLine(UiMapper.lastScanText(lastScanAtMillis, lastReadAtMillis, nowMillis))
    snapshot.vin?.let { appendLine("VIN: $it") }
    val score = HealthModel.score(snapshot, scanEntries)
    appendLine("Salud orientativa: ${score.score?.let { "$it / 100" } ?: "—"} (${score.label})")
    appendLine()
    appendLine("Sistemas:")
    HealthModel.systems(snapshot).forEach { appendLine("- ${it.title}: ${it.value} [${levelWord(it.level)}]") }
    appendLine()
    appendCodes("Códigos almacenados", snapshot.stored)
    appendCodes("Códigos pendientes", snapshot.pending)
    appendCodes("Códigos permanentes", snapshot.permanent)
    // El informe lleva el ultimo auto-escaneo completado, aunque un intento posterior haya fallado.
    val scan = UiMapper.escaneo(scanEntries, running = false, progressPercent = 100)
    if (scan.rows.isNotEmpty()) {
        appendLine()
        val scannedAt = lastScanAtMillis?.let { " (escaneo de ${UiMapper.whenText(it, nowMillis)})" }.orEmpty()
        appendLine("Centralitas$scannedAt:")
        scan.notice?.let { appendLine(it) }
        scan.rows.forEach { row ->
            val state = when (row.status) {
                EcuStatus.RESPONDIO -> row.faultCount?.let { "respondió, ${codeCount(it)}" }
                    ?: when (row.codesGap) {
                        CodesGap.SIN_LEER -> "respondió, códigos sin leer"
                        CodesGap.NO_LOS_DA -> "respondió, pero no da sus códigos"
                        CodesGap.SIN_CODIGOS_OBD -> "respondió, sin códigos OBD (su lista completa no la da)"
                        null -> "respondió"
                    }
                EcuStatus.SIN_RESPUESTA -> "sin respuesta"
                EcuStatus.NO_VERIFICADO -> "no verificado (fuera del alcance de OBD estándar)"
            }
            val reference = row.reference?.let { ", ref. $it" }.orEmpty()
            appendLine("- ${row.name} (${row.address}$reference): $state")
        }
        scan.footnote?.let { appendLine(it) }
    }
    appendLine()
    appendLine("Generado por MyHealthAppCar. La puntuación es orientativa y no sustituye a un taller.")
}

private fun codeCount(count: Int): String = if (count == 1) "1 código" else "$count códigos"

private fun levelWord(level: HealthLevel): String = when (level) {
    HealthLevel.OK -> "correcto"
    HealthLevel.ATENCION -> "atención"
    HealthLevel.FALLO -> "fallo"
    HealthLevel.SIN_DATOS -> "sin datos"
}

private fun StringBuilder.appendCodes(title: String, list: List<Dtc>?) {
    when {
        list == null -> appendLine("$title: sin respuesta del coche")
        list.isEmpty() -> appendLine("$title: ninguno")
        else -> appendLine("$title: ${list.joinToString(", ") { it.code }}")
    }
}
